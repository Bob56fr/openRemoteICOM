// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RogerBipTest {
    private fun crete(t: ByteArray): Int {
        var m = 0
        for (i in 0 until t.size / 2) m = maxOf(m, Math.abs(((t[2 * i].toInt() and 0xFF) or (t[2 * i + 1].toInt() shl 8)).toShort().toInt()))
        return m
    }

    @Test
    fun durees_et_contenu() {
        assertEquals(0, TypeRoger.AUCUN.dureeMs)
        assertEquals(170, TypeRoger.COURT.dureeMs)
        assertEquals(220, TypeRoger.DEUX_TONS.dureeMs)
        val g = GenerateurRoger(TypeRoger.DEUX_TONS)
        val tranches = List(12) { g.tranche() }
        assertEquals(320, tranches[0].size, "20 ms à 8 kHz, 16 bits")
        assertEquals(0, crete(tranches[0]), "20 ms de silence en tête")
        assertTrue(crete(tranches[3]) > 10_000, "le bip, à 35 % de la pleine échelle")
        assertTrue(crete(tranches[3]) < 12_000)
        assertTrue(g.termine)
        assertEquals(0, crete(tranches[11]), "silence après le bip")
        assertFalse(GenerateurRoger(TypeRoger.COURT).termine)
        assertEquals(TypeRoger.COURT, TypeRoger.deCle("court"))
        assertEquals(TypeRoger.AUCUN, TypeRoger.deCle(null))
    }
}
