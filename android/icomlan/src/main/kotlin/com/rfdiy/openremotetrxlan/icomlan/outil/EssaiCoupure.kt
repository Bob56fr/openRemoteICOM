// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan.outil

import com.rfdiy.openremotetrxlan.icomlan.ConfigClient
import com.rfdiy.openremotetrxlan.icomlan.EcouteurClient
import com.rfdiy.openremotetrxlan.icomlan.EtatClient
import com.rfdiy.openremotetrxlan.icomlan.EvenementSession
import com.rfdiy.openremotetrxlan.icomlan.ParametresSon
import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.icomlan.reseau.LienUdp

/**
 * Mesures du lot L4 (2026-12-01), en RÉCEPTION SEULE : que fait le poste après une coupure réseau du client, et
 * quelle reprise lui permet de rendre le CI-V ? (Bug : après une coupure de plus de 10 s, plus de CI-V, donc plus
 * de « PTT à 0 ».) Compte et mot de passe sur l'entrée standard.
 *
 *     java -cp "lib/(tout)" com.rfdiy.openremotetrxlan.icomlan.outil.EssaiCoupureKt 192.168.1.84
 */
private val debut = System.currentTimeMillis()
private fun log(m: String) = println("[%6.1f s] %s".format((System.currentTimeMillis() - debut) / 1000.0, m))

private class Lien(hote: String, private val config: ConfigClient, val nom: String, perteMs: Long) {
    @Volatile var etat = EtatClient.ARRET
    @Volatile var reponsesCiv = 0
    @Volatile var refus = 0
    val lien = LienUdp(hote, config, object : EcouteurClient {
        override fun surEtat(etat: EtatClient, detail: String) {
            this@Lien.etat = etat
            log("  [$nom] $etat : $detail")
        }
        override fun surEvenement(e: EvenementSession) {
            if (e is EvenementSession.FluxRefuses) refus++
        }
        override fun surCiv(trame: ByteArray) {
            val t = Civ.lire(trame) ?: return
            if (!t.estEcho() && t.commencePar(0x03)) reponsesCiv++
        }
    }, perteLiaisonMs = perteMs)

    fun demarrer() = lien.demarrer()

    /** Lit la fréquence et rend vrai si le poste a répondu (le CI-V passe). */
    fun civRepond(): Boolean {
        val avant = reponsesCiv
        lien.executer { c, t -> c.envoyerCiv(Civ.trame(0xB6, 0x03), t) }
        Thread.sleep(400)
        return reponsesCiv > avant
    }

    fun attendrePret(maxS: Int): Double? {
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < maxS * 1000L) {
            if (etat == EtatClient.PRET && civRepond()) return (System.currentTimeMillis() - t0) / 1000.0
            Thread.sleep(500)
        }
        return null
    }
}

fun main(args: Array<String>) {
    val hote = args.getOrNull(0) ?: error("usage : essai-coupure <adresse du poste>")
    val entree = System.`in`.bufferedReader()
    val config = ConfigClient(entree.readLine().trim(), entree.readLine().trim(), "rfdiy-coupure", ParametresSon(emission = false))
    var n = 0
    fun nouveau(perteMs: Long) = Lien(hote, config, "lien${++n}", perteMs)

    /** Le poste accepte-t-il une connexion neuve ? Attend qu'il soit libre (10 min au plus) et mesure l'attente. */
    fun posteLibre(titre: String) {
        log("contrôle : poste libre après « $titre » ?")
        val l = nouveau(10_000)
        l.demarrer()
        val d = l.attendrePret(600)
        log(if (d != null) "  => poste libre, CI-V en %.1f s".format(d) else "  => poste toujours réservé après 10 min")
        l.lien.fermer()
        Thread.sleep(3000)
    }

    fun connecte(perteMs: Long): Lien {
        val l = nouveau(perteMs)
        l.demarrer()
        val d = l.attendrePret(30) ?: error("connexion initiale impossible")
        log("  connecté, CI-V en %.1f s".format(d))
        return l
    }

    // A : coupure de 12 s, session gardée (perte de liaison à 60 s) : le poste reprend-il la même session ?
    log("=== A : coupure 12 s, même session gardée")
    run {
        val l = connecte(60_000)
        l.lien.coupureSimulee = true
        Thread.sleep(12_000)
        l.lien.coupureSimulee = false
        val ok = (1..10).any { l.civRepond() }
        log("  après la coupure : CI-V ${if (ok) "REPOND (même session)" else "MUET"}, état ${l.etat}")
        l.lien.fermer()
        Thread.sleep(3000)
    }
    posteLibre("A")

    // A2 : coupure de 25 s (au-delà des ~15 s mesurées), session gardée
    log("=== A2 : coupure 25 s, même session gardée")
    run {
        val l = connecte(120_000)
        l.lien.coupureSimulee = true
        Thread.sleep(25_000)
        l.lien.coupureSimulee = false
        val ok = (1..10).any { l.civRepond() }
        log("  après la coupure : CI-V ${if (ok) "REPOND (même session)" else "MUET"}, état ${l.etat}")
        // D : l'ancienne session rend son jeton (fermeture propre), puis un client neuf se connecte
        log("=== D : ancienne session fermée proprement (jeton rendu), puis client neuf")
        l.lien.fermer()
        val l2 = nouveau(10_000)
        l2.demarrer()
        val d = l2.attendrePret(180)
        log("  client neuf : ${if (d != null) "CI-V en %.1f s".format(d) else "PAS de CI-V en 3 min"}, refus ${l2.refus}")
        l2.lien.fermer()
        Thread.sleep(3000)
    }
    posteLibre("D")

    // C : coupure 25 s, ancienne session abandonnée sans rien dire (application tuée), client neuf
    log("=== C : coupure 25 s, ancienne session abandonnée sans fermeture, client neuf")
    run {
        val l = connecte(120_000)
        l.lien.coupureSimulee = true
        Thread.sleep(25_000)
        l.lien.arreter()
        val l2 = nouveau(10_000)
        l2.demarrer()
        val d = l2.attendrePret(180)
        log("  client neuf : ${if (d != null) "CI-V en %.1f s".format(d) else "PAS de CI-V en 3 min"}, refus ${l2.refus}")
        l2.lien.fermer()
        Thread.sleep(3000)
    }
    posteLibre("C")

    // B : comportement actuel de l'application : coupure 25 s, reprise par le même client (mêmes ports, même
    // identifiant) après 10 s de silence
    log("=== B : coupure 25 s, reprise par le même client (comportement de la version installée)")
    run {
        val l = connecte(10_000)
        l.lien.coupureSimulee = true
        Thread.sleep(25_000)
        l.lien.coupureSimulee = false
        val d = l.attendrePret(180)
        log("  même client : ${if (d != null) "CI-V en %.1f s".format(d) else "PAS de CI-V en 3 min"}, refus ${l.refus}")
        l.lien.fermer()
        Thread.sleep(3000)
    }
    posteLibre("B")
    log("fin")
}
