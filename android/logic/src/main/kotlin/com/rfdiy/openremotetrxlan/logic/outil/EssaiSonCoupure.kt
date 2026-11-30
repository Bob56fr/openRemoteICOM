// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.outil

import com.rfdiy.openremotetrxlan.icomlan.ConfigClient
import com.rfdiy.openremotetrxlan.icomlan.EcouteurClient
import com.rfdiy.openremotetrxlan.icomlan.EtatClient
import com.rfdiy.openremotetrxlan.icomlan.ParametresSon
import com.rfdiy.openremotetrxlan.icomlan.reseau.LienUdp
import com.rfdiy.openremotetrxlan.logic.Bande
import com.rfdiy.openremotetrxlan.logic.ConfigSecurite
import com.rfdiy.openremotetrxlan.logic.MemoireEnRam
import com.rfdiy.openremotetrxlan.logic.Mesures
import com.rfdiy.openremotetrxlan.logic.ModeCiv
import com.rfdiy.openremotetrxlan.logic.ModelePoste
import com.rfdiy.openremotetrxlan.logic.Phase
import com.rfdiy.openremotetrxlan.logic.PilotePoste
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin

/**
 * Essai du 2026-12-01, SUR CHARGE FICTIVE, en USB : le son d'émission passe-t-il après une reprise de zéro
 * (coupure réseau simulée de 70 s) ? Trois émissions de 3 s d'un son de 1 kHz, Po relu sur le CI-V :
 * connexion neuve ; après reprise ; après reprise en continuant la numérotation du son.
 * Garde-fous : sécurité d'émission de l'application, STOP en sortie, 8 min au plus.
 */
fun main(args: Array<String>) {
    val hote = args.getOrNull(0) ?: error("usage : essai-son-coupure <adresse du poste>")
    val entree = System.`in`.bufferedReader()
    val compte = entree.readLine().trim()
    val mdp = entree.readLine().trim()
    val debut = System.currentTimeMillis()
    fun log(m: String) = println("[%6.1f s] %s".format((System.currentTimeMillis() - debut) / 1000.0, m))

    val modele = ModelePoste.charger("IC-7300MK2")
    lateinit var lien: LienUdp
    lateinit var p: PilotePoste
    var etaitPret = false
    var son = false
    var dernierSon = 0L
    var phase = 0.0
    var poMax = 0
    var enMesure = false

    val ecouteur = object : EcouteurClient {
        override fun surEtat(etat: EtatClient, detail: String) = log("  liaison : $etat ($detail)")
        override fun surCiv(trame: ByteArray) = p.surCiv(trame, lien.maintenant())
    }
    lien = LienUdp(hote, ConfigClient(compte, mdp, "rfdiy-essai-son", ParametresSon(emission = true)), ecouteur)
    p = PilotePoste(modele, ConfigSecurite(Bande.FRANCE_HF_50), MemoireEnRam(), { lien.client.envoyerCiv(it, lien.maintenant()) },
        { lien.client.capacites?.emissionPermise == true })
    lien.apresTic = { c, t ->
        val pret = c.etat == EtatClient.PRET
        if (pret && !etaitPret) p.surFluxOuverts(t)
        if (!pret && etaitPret) p.surLiaisonPerdue()
        etaitPret = pret
        p.tic(t, c.silenceMs(t))
        if (son && p.securite.doitEnvoyerSon && t - dernierSon >= 20) {
            val tranche = ByteArray(320)
            for (i in 0 until 160) {
                val v = (9000 * sin(phase)).toInt()
                phase += 2 * PI * 1000 / 8000
                tranche[2 * i] = v.toByte(); tranche[2 * i + 1] = (v shr 8).toByte()
            }
            if (c.envoyerSon(tranche, t)) p.securite.surSonEmis(t)
            dernierSon = t
        }
        if (enMesure && p.securite.phase == Phase.EMISSION) p.etat.po?.let { if (it.valeur > poMax) poMax = it.valeur }
    }

    fun <T> surLeFil(a: () -> T): T {
        val f = CompletableFuture<T>()
        lien.executer { _, _ -> f.complete(a()) }
        return f.get(3, TimeUnit.SECONDS)
    }

    fun attendrePret(maxS: Int): Boolean {
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < maxS * 1000L) {
            if (lien.client.etat == EtatClient.PRET) { Thread.sleep(3000); return true }
            Thread.sleep(500)
        }
        return false
    }

    fun emission(titre: String) {
        poMax = 0
        son = true
        enMesure = true
        log("$titre : PTT, son 1 kHz 3 s ; refus ${surLeFil { p.appuiPtt(lien.maintenant()) }}")
        Thread.sleep(3500)
        enMesure = false
        surLeFil { p.appuiPtt(lien.maintenant()) }
        Thread.sleep(1500)
        son = false
        log("$titre : Po max relu %d (≈ %.0f W), phase %s, mode %s".format(
            poMax, Mesures.po(poMax) * modele.puissanceMaxW, surLeFil { p.securite.phase },
            surLeFil { p.etat.mode?.valeur?.let { ModeCiv.nom(it) } }))
    }

    fun coupure() {
        log("coupure réseau simulée de 70 s")
        lien.coupureSimulee = true
        Thread.sleep(70_000)
        lien.coupureSimulee = false
        log("réseau revenu ; attente de la reprise (2 min 30 au plus)")
        log(if (attendrePret(150)) "  repris" else "  PAS repris")
    }

    Thread {
        Thread.sleep(8 * 60_000L)
        log("GARDE-FOU : 8 min, STOP")
        lien.executer { _, t -> p.stop(t); p.commandeur.pttZero() }
        Thread.sleep(1500)
        Runtime.getRuntime().halt(3)
    }.apply { isDaemon = true; start() }

    try {
        lien.demarrer()
        if (!attendrePret(20)) { log("pas connecté"); return }
        surLeFil { p.reglages.ecarts() }?.takeIf { it.isNotEmpty() }?.let { e ->
            surLeFil { p.reglages.corriger(e) }; Thread.sleep(3000); log("réglages corrigés : $e")
        }
        emission("1. connexion neuve")
        coupure()
        emission("2. après reprise (numérotation CI-V et son continuée)")
        coupure()
        emission("3. après une seconde reprise")
        emission("3 bis. seconde émission")
    } finally {
        log("fin : STOP, réglages remis, fermeture")
        runCatching {
            surLeFil { p.stop(lien.maintenant()) }
            Thread.sleep(1000)
            surLeFil { p.reglages.remettre() }
            Thread.sleep(2000)
        }
        lien.fermer()
    }
}
