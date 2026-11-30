// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan

import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.icomlan.reseau.LienUdp
import com.rfdiy.openremotetrxlan.icomlan.simulateur.FauxPosteUdp
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Vrais sockets UDP sur 127.0.0.1 : couche [LienUdp] contre [FauxPosteUdp]. */
class UdpTest {
    @Test
    fun connexion_lecture_et_fermeture_par_udp() {
        val poste = FauxPosteUdp()
        val pret = CountDownLatch(1)
        val reponses = CopyOnWriteArrayList<ByteArray>()
        val ecouteur = object : EcouteurClient {
            override fun surEtat(etat: EtatClient, detail: String) { if (etat == EtatClient.PRET) pret.countDown() }
            override fun surCiv(trame: ByteArray) { reponses += trame }
        }
        val lien = LienUdp("127.0.0.1", ConfigClient("essai", "essai", "test-udp"), ecouteur, poste.portControle)
        try {
            lien.demarrer()
            assertTrue(pret.await(5, TimeUnit.SECONDS), "pas prêt : ${lien.client.etat}")
            lien.executer { c, t -> c.envoyerCiv(Civ.trame(0xB6, 0x03), t) }
            val fin = System.currentTimeMillis() + 2000
            while (System.currentTimeMillis() < fin && reponses.none { Civ.lire(it)?.let { r -> !r.estEcho() && r.commencePar(0x03) } == true }) {
                Thread.sleep(10)
            }
            val f = reponses.mapNotNull { Civ.lire(it) }.first { !it.estEcho() && it.commencePar(0x03) }
            assertEquals(28_429_580L, Civ.lireFrequence(f.corps, 1))
            lien.fermer()
            assertEquals(EtatClient.FERME, lien.client.etat)
            Thread.sleep(50)
            assertTrue(poste.lire { it.jetonRendu })
        } finally {
            poste.arreter()
        }
    }
}
