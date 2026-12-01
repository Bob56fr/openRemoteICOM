// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpectreIcomTest {
    private fun trame(mode: Int, a: Long, b: Long, horsPlage: Int = 0, n: Int = 475) =
        byteArrayOf(0x27, 0x00, 0x00, 0x01, 0x01, mode.toByte()) + Civ.frequenceBcd(a) + Civ.frequenceBcd(b) +
            byteArrayOf(horsPlage.toByte()) + ByteArray(n) { (it % 161).toByte() }

    @Test
    fun mode_centre_centre_et_demi_largeur() {
        val f = SpectreIcom.lire(trame(0, 14_200_000, 25_000), 1)!!
        assertEquals(14_175_000L, f.lowHz)
        assertEquals(14_225_000L, f.highHz)
        assertEquals(475, f.size)
        assertEquals(0, f.mode)
    }

    @Test
    fun mode_fixe_bords() {
        val f = SpectreIcom.lire(trame(1, 7_000_000, 7_200_000), 2)!!
        assertEquals(7_000_000L, f.lowHz)
        assertEquals(7_200_000L, f.highHz)
    }

    @Test
    fun hors_plage_sans_points() {
        val f = SpectreIcom.lire(trame(1, 7_000_000, 7_200_000, horsPlage = 1, n = 0), 3)!!
        assertTrue(f.outOfRange)
        assertEquals(0, f.size)
    }

    @Test
    fun morceaux_usb_ignores() {
        val t = trame(0, 14_200_000, 25_000).also { it[3] = 0x02; it[4] = 0x11 }
        assertNull(SpectreIcom.lire(t, 4))
    }

    @Test
    fun reglages_vers_civ() {
        assertContentEquals(byteArrayOf(0x27, 0x14, 0x00, 0x01), SpectreIcom.commandeMode("fixed"))
        assertContentEquals(byteArrayOf(0x27, 0x15, 0x00, 0x00, 0x50, 0x02, 0x00, 0x00), SpectreIcom.commandeSpan(25_000))
        assertNull(SpectreIcom.commandeSpan(30_000), "largeur hors de la liste du poste")
        assertContentEquals(byteArrayOf(0x27, 0x1A, 0x00, 0x02), SpectreIcom.commandeVitesse("slow"))
        // -7,5 dB : 07 50 01 ; +10,5 dB : 10 50 00
        assertContentEquals(byteArrayOf(0x27, 0x19, 0x00, 0x07, 0x50, 0x01), SpectreIcom.commandeRef(-7.5))
        assertContentEquals(byteArrayOf(0x27, 0x19, 0x00, 0x10, 0x50, 0x00), SpectreIcom.commandeRef(10.5))
        assertNull(SpectreIcom.commandeRef(25.0))
        assertEquals(-7.5, SpectreIcom.lireRef(SpectreIcom.commandeRef(-7.5)!!))
    }

    @Test
    fun la_liste_fermee_accepte_ces_reglages_et_rien_d_autre() {
        val l = ListeFermee(ModelePoste.charger("IC-7300MK2"))
        listOf(
            SpectreIcom.commandeMode("center")!!, SpectreIcom.commandeSpan(500_000)!!, SpectreIcom.commandeVitesse("mid")!!,
            SpectreIcom.commandeRef(-20.0)!!, byteArrayOf(0x27, 0x10, 0x01), byteArrayOf(0x27, 0x11, 0x00),
        ).forEach { assertTrue(l.permise(it), it.joinToString(" ") { b -> "%02x".format(b) }) }
        assertTrue(!l.permise(byteArrayOf(0x27, 0x1E, 0x01, 0x01)), "bords fixes : non")
    }
}
