// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SurveillanceTosTest {
    @Test
    fun seuils_et_desactivation() {
        val s = SurveillanceTos()
        assertFalse(s.relever(0, 1.5))
        assertNull(s.alerte)
        assertFalse(s.relever(1000, 2.5))
        assertNull(s.alerte, "pointe courte : rien")
        assertFalse(s.relever(1600, 2.5), "TOS > 2 : alerte silencieuse")
        assertEquals(AlerteTos(false, 2.5), s.alerte)
        assertFalse(s.relever(2000, 3.4))
        assertTrue(s.relever(2600, 3.6), "TOS > 3 : alerte sonore")
        assertEquals(true, s.alerte?.sonore)
        assertEquals(3.6, s.alerte?.tosMax)
        assertFalse(s.relever(3000, 3.6), "le son ne se répète pas")
        s.fermer(desactiver = false)
        assertNull(s.alerte)
        s.relever(4000, null)
        s.relever(5000, 2.4); s.relever(5600, 2.4)
        assertEquals(false, s.alerte?.sonore, "émission suivante : nouvelle alerte")
        s.fermer(desactiver = true)
        s.relever(7000, 5.0); assertFalse(s.relever(8000, 5.0))
        assertNull(s.alerte, "alertes désactivées pour la session")
    }
}
