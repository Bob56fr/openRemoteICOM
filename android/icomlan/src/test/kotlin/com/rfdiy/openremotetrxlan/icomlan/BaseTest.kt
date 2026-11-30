// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan

import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MasquageTest {
    @Test
    fun seize_octets_completes_de_zeros() {
        val m = Masquage.masquer("ABCdef123")
        assertEquals(16, m.size)
        assertTrue(m.copyOfRange(9, 16).all { it == 0.toByte() })
    }

    @Test
    fun valeurs_de_reference() {
        // Calculées avec la sonde Python du lot L0, dont le masquage a été accepté par l'IC-7300MK2.
        assertContentEquals(
            byteArrayOf(0x5e, 0x3e, 0x2c, 0x55, 0x37, 0x77, 0x65, 0x49, 0x72),
            Masquage.masquer("ABCdef123").copyOf(9),
        )
    }

    @Test
    fun position_ajoutee_et_retour_a_32() {
        // « ~ » (126) en position 1 : 127 > 126, donc 32 + 127 % 127 = 32, premier élément de la table.
        assertEquals(0x47, Masquage.masquer("a~")[1].toInt())
    }

    @Test
    fun refuse_accents_et_longueur() {
        assertFailsWith<IllegalArgumentException> { Masquage.masquer("été") }
        assertFailsWith<IllegalArgumentException> { Masquage.masquer("x".repeat(17)) }
    }
}

class OctetsTest {
    @Test
    fun en_tete_commun() {
        val p = nouveauPaquet(0x10, TypePaquet.ES_TU_LA, 0, 0x12345678, 0)
        // Vu sur le poste : 10 00 00 00 03 00 00 00 12 34 56 78 00 00 00 00
        assertEquals("10 00 00 00 03 00 00 00 12 34 56 78 00 00 00 00", p.hexa())
    }

    @Test
    fun ecart_de_sequence_sur_16_bits() {
        assertEquals(1, ecartSeq(0xFFFF, 0))
        assertEquals(-1, ecartSeq(0, 0xFFFF))
        assertEquals(5, ecartSeq(10, 15))
    }
}

class CivTest {
    @Test
    fun frequence_bcd_vue_sur_le_poste() {
        // Réponse du poste : 80 95 42 28 00 = 28,429 580 MHz
        val b = byteArrayOf(0x80.toByte(), 0x95.toByte(), 0x42, 0x28, 0x00)
        assertEquals(28_429_580L, Civ.lireFrequence(b))
        assertContentEquals(b, Civ.frequenceBcd(28_429_580L))
    }

    @Test
    fun niveau_bcd() {
        assertContentEquals(byteArrayOf(0x02, 0x55), Civ.niveauBcd(255))
        assertEquals(255, Civ.lireNiveau(byteArrayOf(0x02, 0x55)))
    }

    @Test
    fun echo_et_reponse() {
        val echo = Civ.lire(Civ.trame(0xB6, 0x03))!!
        val reponse = Civ.lire(Civ.trame(0xE0, 0x03, 0x80, 0x95, 0x42, 0x28, 0x00, source = 0xB6))!!
        assertTrue(echo.estEcho())
        assertTrue(!reponse.estEcho())
        assertTrue(reponse.commencePar(0x03))
    }
}
