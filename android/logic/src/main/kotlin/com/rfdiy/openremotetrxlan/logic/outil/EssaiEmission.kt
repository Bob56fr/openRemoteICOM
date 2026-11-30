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
import com.rfdiy.openremotetrxlan.logic.ModeCiv
import com.rfdiy.openremotetrxlan.logic.ModelePoste
import com.rfdiy.openremotetrxlan.logic.PilotePoste
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Essai d'émission du lot L2 sur le vrai poste, SUR CHARGE FICTIVE, avec le code de sécurité de
 * l'application : correction des réglages, plafond de puissance, bascule, chien de garde du son,
 * remise des réglages. Garde-fous : 45 s au plus, STOP et PTT à 0 en sortie quoi qu'il arrive.
 * Compte et mot de passe lus sur l'entrée standard.
 */
fun main(args: Array<String>) {
    val hote = args.getOrNull(0) ?: error("usage : essai <adresse du poste>")
    val entree = System.`in`.bufferedReader()
    val compte = entree.readLine()?.trim().orEmpty()
    val motDePasse = entree.readLine()?.trim().orEmpty()
    val debut = System.currentTimeMillis()
    fun log(m: String) = println("[%5.1f s] %s".format((System.currentTimeMillis() - debut) / 1000.0, m))

    val modele = ModelePoste.charger("IC-7300MK2")
    var pilote: PilotePoste? = null
    var micro = true
    var dernierSon = 0L
    var finMicro = 0L
    var emissionVueFin = -1L

    val ecouteur = object : EcouteurClient {
        override fun surEtat(etat: EtatClient, detail: String) = log("liaison : $etat ($detail)")
        override fun surCiv(trame: ByteArray) { pilote?.surCiv(trame, lienT()) }
    }
    val lien = LienUdp(hote, ConfigClient(compte, motDePasse, "rfdiy-essai-l2", ParametresSon(emission = true)), ecouteur)
    lienCourant = lien
    val p = PilotePoste(modele, ConfigSecurite(Bande.FRANCE_HF_50), MemoireEnRam(), { lien.client.envoyerCiv(it, lien.maintenant()) },
        { lien.client.capacites?.emissionPermise == true })
    pilote = p
    p.securite.surBip = { log("BIP (10 s avant le TOT de l'application)") }
    var etaitPret = false
    lien.apresTic = { c, t ->
        val pret = c.etat == EtatClient.PRET
        if (pret && !etaitPret) p.surFluxOuverts(t)
        if (!pret && etaitPret) p.surLiaisonPerdue()
        etaitPret = pret
        p.tic(t, c.silenceMs(t))
        if (micro && p.securite.doitEnvoyerSon && t - dernierSon >= 20) {
            c.envoyerSon(ByteArray(160 * 2), t) // 20 ms de silence à 8 kHz, 16 bits
            p.securite.surSonEmis(t)
            dernierSon = t
        }
        if (finMicro > 0 && emissionVueFin < 0 && p.etat.emission?.let { !it.valeur && it.t > finMicro } == true) emissionVueFin = t
    }

    fun <T> surLeFil(action: () -> T): T {
        val f = CompletableFuture<T>()
        lien.executer { _, _ -> f.complete(action()) }
        return f.get(2, TimeUnit.SECONDS)
    }

    fun bilan(titre: String) = surLeFil {
        val e = p.etat
        val t = lien.maintenant()
        val puissance = e.puissance?.valeur
        "%s : phase %s, émission relue %s, %s %s, %.4f MHz, puissance %s (%s W), retour %s, refus %s".format(
            titre, p.securite.phase, e.emission?.valeur, e.mode?.valeur?.let { ModeCiv.nom(it) },
            if (e.modeData?.valeur == true) "DATA" else "", (e.frequence?.valeur ?: 0) / 1e6,
            puissance, puissance?.let { "%.0f".format(modele.watts(it)) }, p.securite.dernierRetour,
            p.securite.verifier(t, p.contexte, lien.client.etat == EtatClient.PRET),
        )
    }

    val garde = Thread {
        Thread.sleep(45_000)
        log("GARDE-FOU : 45 s dépassées, STOP")
        lien.executer { _, t -> p.stop(t); p.commandeur.pttZero() }
        Thread.sleep(1500)
        Runtime.getRuntime().halt(3)
    }.apply { isDaemon = true; start() }

    try {
        lien.demarrer()
        Thread.sleep(4000)
        if (lien.client.etat != EtatClient.PRET) { log("pas connecté : ${lien.client.etat}"); return }
        log(bilan("connecté"))
        val ecarts = surLeFil { p.reglages.ecarts() }
        log("écarts de réglages : $ecarts")
        if (!ecarts.isNullOrEmpty()) {
            surLeFil { p.reglages.corriger(ecarts) }
            Thread.sleep(3000)
            log("après correction : ${surLeFil { p.reglages.ecarts() }}")
        }

        log("1. APPUI PTT")
        log("   refus : ${surLeFil { p.appuiPtt(lien.maintenant()) }}")
        Thread.sleep(2000)
        log(bilan("   2 s après"))
        Thread.sleep(2000)
        log("2. SECOND APPUI (bascule)")
        surLeFil { p.appuiPtt(lien.maintenant()) }
        Thread.sleep(1500)
        log(bilan("   1,5 s après"))

        Thread.sleep(1000)
        log("3. APPUI PTT, puis micro coupé après 2 s")
        log("   refus : ${surLeFil { p.appuiPtt(lien.maintenant()) }}")
        Thread.sleep(2000)
        log(bilan("   en émission"))
        surLeFil { micro = false; finMicro = lien.maintenant() }
        Thread.sleep(2000)
        val delai = surLeFil { if (emissionVueFin > 0) emissionVueFin - finMicro else -1 }
        log(bilan("   2 s après la coupure du micro"))
        log("   retour en réception relu %d ms après la coupure du micro".format(delai))
    } finally {
        log("4. FIN : STOP, remise des réglages, déconnexion")
        runCatching {
            surLeFil { p.stop(lien.maintenant()) }
            Thread.sleep(1000)
            log("   à remettre : ${surLeFil { p.reglages.aRemettre() }}")
            surLeFil { p.reglages.remettre() }
            Thread.sleep(3500)
            log(bilan("   fin"))
            log("   DATA OFF MOD relu : ${surLeFil { p.etat.sourcePhonie?.valeur }}")
        }
        lien.fermer()
        log("fermé : ${lien.client.etat}")
    }
}

private var lienCourant: LienUdp? = null
private fun lienT() = lienCourant?.maintenant() ?: 0L
