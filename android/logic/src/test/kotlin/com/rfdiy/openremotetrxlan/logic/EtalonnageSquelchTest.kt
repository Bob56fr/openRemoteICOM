// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EtalonnageSquelchTest {
    @Test
    fun dix_points_croissants_donnent_la_table() {
        val e = EtalonnageSquelch()
        assertEquals("1", e.cible)
        val valeurs = listOf(0.10, 0.18, 0.25, 0.31, 0.38, 0.44, 0.50, 0.55, 0.60, 0.72)
        valeurs.forEachIndexed { i, v ->
            if (i == 9) assertEquals("9+10", e.cible)
            assertTrue(e.capter(v))
        }
        assertTrue(e.termine)
        val t = assertNotNull(e.resultat())
        assertEquals(valeurs, t)
        // Les écrans repris l'utilisent : 0,38 (5e point) = S5 = -24 dB par rapport à S9
        assertEquals(-24.0, Radio.squelchCalDb(0.38, t))
    }

    @Test
    fun un_point_qui_ne_monte_pas_est_refuse() {
        val e = EtalonnageSquelch()
        assertTrue(e.capter(0.2))
        assertFalse(e.capter(0.2), "égal au précédent")
        assertFalse(e.capter(0.1), "plus bas")
        assertFalse(e.capter(0.0))
        assertFalse(e.capter(null))
        assertEquals(1, e.etape)
        e.annulerDernier()
        assertEquals(0, e.etape)
        assertNull(e.resultat())
    }
}
