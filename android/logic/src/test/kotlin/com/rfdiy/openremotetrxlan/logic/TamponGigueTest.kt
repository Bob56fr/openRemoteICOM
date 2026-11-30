// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TamponGigueTest {
    private fun tranche(n: Int) = byteArrayOf(n.toByte())

    @Test
    fun amorce_puis_lecture_dans_l_ordre() {
        val t = TamponGigue(amorceTranches = 3)
        t.ajouter(tranche(1))
        t.ajouter(tranche(2))
        assertNull(t.prendre(), "amorce : on attend 3 tranches")
        t.ajouter(tranche(3))
        assertEquals(1, t.prendre()!![0].toInt())
        assertEquals(2, t.prendre()!![0].toInt())
        assertEquals(3, t.prendre()!![0].toInt())
    }

    @Test
    fun un_trou_relance_l_amorce() {
        val t = TamponGigue(amorceTranches = 2)
        t.ajouter(tranche(1)); t.ajouter(tranche(2))
        t.prendre(); t.prendre()
        assertNull(t.prendre())
        assertEquals(1, t.trous)
        t.ajouter(tranche(3))
        assertNull(t.prendre(), "après un trou, nouvelle amorce")
        t.ajouter(tranche(4))
        assertEquals(3, t.prendre()!![0].toInt())
    }

    @Test
    fun la_latence_ne_grimpe_pas() {
        val t = TamponGigue(amorceTranches = 2, maxTranches = 5)
        repeat(20) { t.ajouter(tranche(it)) }
        assertEquals(5, t.enAttente)
        assertEquals(15, t.jetees)
        assertEquals(15, t.prendre()!![0].toInt(), "les plus anciennes sont jetées")
    }
}
