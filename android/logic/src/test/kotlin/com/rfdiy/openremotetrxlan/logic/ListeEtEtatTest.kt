// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

class ModeleTest {
    @Test
    fun ic7300mk2_charge() {
        val m = ModelePoste.charger("IC-7300MK2")
        assertEquals(0xB6, m.adresseCiv)
        assertEquals(0x84, m.menuDataOffMod)
        assertEquals(5, m.sourceLan)
        assertEquals(180, m.totValeurs[1])
        assertEquals(0, m.totValeurs[0])
        // 25 W sur 100 W, échelle 255 : 63 (arrondi vers le bas, jamais au-dessus du plafond)
        assertEquals(63, m.valeurPuissance(25))
    }
}

class ListeFermeeTest {
    private val m = ModelePoste.charger("IC-7300MK2")
    private val l = ListeFermee(m)

    @Test
    fun lectures_et_reglages_permis() {
        assertTrue(l.permise(b(0x03)))
        assertTrue(l.permise(b(0x1C, 0x00)))
        assertTrue(l.permise(b(0x1C, 0x00, 0x00)))
        assertTrue(l.permise(b(0x1A, 0x05, 0x00, 0x84, 0x05)))
        assertTrue(l.permise(b(0x1A, 0x05, 0x00, 0x32, 0x01)))
        assertTrue(l.permise(b(0x16, 0x46, 0x00)))
        assertTrue(l.permise(b(0x14, 0x0A, 0x00, 0x63)))
        assertTrue(l.permise(b(0x05) + Civ.frequenceBcd(7_100_000)))
        assertTrue(l.permise(b(0x06, 0x00, 0x01)))
        assertTrue(l.permise(b(0x1A, 0x06, 0x00, 0x00)))
    }

    @Test
    fun ptt_a_un_seulement_par_la_securite() {
        assertFalse(l.permise(b(0x1C, 0x00, 0x01)))
        assertTrue(l.permise(b(0x1C, 0x00, 0x01), pttPermis = true))
    }

    @Test
    fun tout_le_reste_est_refuse() {
        assertFalse(l.permise(b(0x18, 0x00)), "extinction")
        assertFalse(l.permise(b(0x1C, 0x01, 0x02)), "accord de la boîte d'accord = émission")
        assertFalse(l.permise(b(0x17, 0x41)), "message CW")
        assertFalse(l.permise(b(0x1A, 0x05, 0x00, 0x84, 0x06)), "source hors plage")
        assertFalse(l.permise(b(0x1A, 0x05, 0x00, 0x32, 0x09)), "TOT inconnu")
        assertFalse(l.permise(b(0x1A, 0x05, 0x00, 0x99, 0x01)), "autre menu")
        assertFalse(l.permise(b(0x1A, 0x06, 0x01, 0x01)), "entrer en mode DATA")
        assertFalse(l.permise(b(0x06, 0x03, 0x01)), "CW pas encore proposée")
        assertFalse(l.permise(b(0x14, 0x0A, 0x02, 0x56)), "puissance hors échelle")
        assertFalse(l.permise(b(0x0F, 0x01)), "mettre le split")
    }

    @Test
    fun le_commandeur_ne_laisse_rien_passer_d_autre() {
        val parti = mutableListOf<ByteArray>()
        val c = Commandeur(m) { parti += it; true }
        assertFalse(c.ecrire(0x18, 0x00))
        assertEquals(1, c.refusees)
        assertTrue(parti.isEmpty())
        assertTrue(c.pttZero())
        assertEquals("fe fe b6 e0 1c 00 00 fd", parti.single().joinToString(" ") { "%02x".format(it) })
    }
}

class EtatPosteTest {
    private val m = ModelePoste.charger("IC-7300MK2")

    private fun reponse(vararg corps: Int) = Civ.trame(0xE0, *corps, source = 0xB6)

    @Test
    fun lit_les_reponses_et_ignore_les_echos() {
        val e = EtatPoste(m)
        assertFalse(e.appliquer(Civ.trame(0xB6, 0x1C, 0x00, 0x01), 0), "écho de notre propre commande")
        assertNull(e.emission)
        e.appliquer(reponse(0x1C, 0x00, 0x01), 10)
        assertEquals(true, e.emission!!.valeur)
        e.appliquer(reponse(0x03, 0x80, 0x95, 0x42, 0x28, 0x00), 10)
        assertEquals(28_429_580L, e.frequence!!.valeur)
        e.appliquer(reponse(0x1A, 0x05, 0x00, 0x83, 0x02, 0x55), 10)
        assertEquals(255, e.menu(0x83)!!.valeur)
        e.appliquer(reponse(0x1A, 0x05, 0x00, 0x32, 0x01), 10)
        assertEquals(180, e.totSecondes())
    }

    @Test
    fun frequence_d_emission_avec_split_et_duplex() {
        val e = EtatPoste(m)
        e.appliquer(reponse(0x03, 0x00, 0x00, 0x10, 0x07, 0x00), 0)
        e.appliquer(reponse(0x25, 0x01, 0x00, 0x00, 0x15, 0x07, 0x00), 0)
        assertNull(e.frequenceEmission(0, 1000), "split inconnu : illisible")
        e.appliquer(reponse(0x0F, 0x00), 0)
        assertEquals(7_100_000L, e.frequenceEmission(0, 1000))
        e.appliquer(reponse(0x0F, 0x01), 0)
        assertEquals(7_150_000L, e.frequenceEmission(0, 1000), "en split, c'est l'autre VFO qui émet")
        e.appliquer(reponse(0x0F, 0x12), 0)
        assertNull(e.frequenceEmission(0, 1000), "duplex : décalage non géré en v1")
        assertNull(EtatPoste(m).also { it.appliquer(reponse(0x0F, 0x00), 0) }.frequenceEmission(5000, 1000), "trop ancien")
    }
}
