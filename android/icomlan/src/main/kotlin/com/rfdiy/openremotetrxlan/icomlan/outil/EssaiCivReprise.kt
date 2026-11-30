// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan.outil

import com.rfdiy.openremotetrxlan.icomlan.ConfigClient
import com.rfdiy.openremotetrxlan.icomlan.EcouteurClient
import com.rfdiy.openremotetrxlan.icomlan.EtatClient
import com.rfdiy.openremotetrxlan.icomlan.ParametresSon
import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.icomlan.hexa
import com.rfdiy.openremotetrxlan.icomlan.reseau.LienUdp

/**
 * Essai du 2026-12-01, réception seule : après une reprise de zéro (coupure simulée de 70 s), au bout de combien
 * de temps le CI-V du poste répond-il ? Lecture de fréquence toutes les 250 ms, horodatée, à comparer à la capture.
 */
fun main(args: Array<String>) {
    val hote = args.getOrNull(0) ?: error("usage : essai-civ-reprise <adresse du poste>")
    val e = System.`in`.bufferedReader()
    val config = ConfigClient(e.readLine().trim(), e.readLine().trim(), "rfdiy-civ-reprise", ParametresSon(emission = true))
    val debut = System.currentTimeMillis()
    fun log(m: String) = println("[%6.2f s] %s".format((System.currentTimeMillis() - debut) / 1000.0, m))
    var reponses = 0
    var autres = 0
    lateinit var lien: LienUdp
    lien = LienUdp(hote, config, object : EcouteurClient {
        override fun surEtat(etat: EtatClient, detail: String) = log("liaison : $etat ($detail)")
        override fun surCiv(trame: ByteArray) {
            val t = Civ.lire(trame) ?: return
            if (t.estEcho()) return
            if (t.commencePar(0x03)) reponses++ else { autres++; if (autres <= 20) log("CI-V reçu : ${trame.hexa()}") }
        }
    })
    lien.demarrer()
    Thread.sleep(3000)
    fun sonder(s: Int, titre: String) {
        val avant = reponses
        var premier = -1.0
        val t0 = System.currentTimeMillis()
        repeat(s * 4) {
            lien.executer { c, t -> c.envoyerCiv(Civ.trame(0xB6, 0x03), t) }
            Thread.sleep(250)
            if (premier < 0 && reponses > avant) premier = (System.currentTimeMillis() - t0) / 1000.0
        }
        log("$titre : ${reponses - avant} réponses sur ${s * 4} lectures ; première après %.2f s".format(premier))
        log("  flux CI-V : reçus ${lien.client.civ.paquetsRecus}, perdus ${lien.client.civ.paquetsPerdus}, " +
            "renvois demandés ${lien.client.civ.renvoisDemandes}, renvois faits ${lien.client.civ.renvoisFaits}")
    }
    sonder(3, "avant la coupure")
    for (duree in listOf(40, 70)) {
        log("=== coupure simulée de $duree s, puis réseau revenu (signalé comme le fait Android)")
        lien.coupureSimulee = true
        Thread.sleep(duree * 1000L)
        lien.coupureSimulee = false
        lien.executer { c, t -> c.reseauRevenu(t) }
        val t0 = System.currentTimeMillis()
        val avant = reponses
        while (System.currentTimeMillis() - t0 < 150_000) {
            lien.executer { c, t -> c.envoyerCiv(Civ.trame(0xB6, 0x03), t) }
            Thread.sleep(250)
            if (reponses > avant) break
        }
        log("  => CI-V de nouveau %.1f s après le retour du réseau (état ${lien.client.etat})".format((System.currentTimeMillis() - t0) / 1000.0))
        Thread.sleep(3000)
    }
    lien.fermer()
    log("fin")
}
