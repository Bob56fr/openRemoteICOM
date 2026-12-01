// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlanBandesTest {
    private fun permis(p: PlanBandes, hz: Long) = p.bandes.any { hz in it }

    @Test
    fun plan_du_pays() {
        assertEquals(PlanBandes.IARU_R1, PlanBandes.duPays("FR"))
        assertEquals(PlanBandes.IARU_R1, PlanBandes.duPays("de"))
        assertEquals(PlanBandes.IARU_R1, PlanBandes.duPays("za"))
        assertEquals(PlanBandes.IARU_R2, PlanBandes.duPays("us"))
        assertEquals(PlanBandes.IARU_R2, PlanBandes.duPays("BR"))
        assertEquals(PlanBandes.IARU_R3, PlanBandes.duPays("jp"))
        assertEquals(PlanBandes.IARU_R3, PlanBandes.duPays("au"))
        assertEquals(PlanBandes.IARU_R1, PlanBandes.duPays(null), "inconnu : Région 1")
    }

    @Test
    fun differences_entre_regions() {
        // 40 m jusqu'à 7,3 MHz hors Région 1
        assertFalse(permis(PlanBandes.IARU_R1, 7_250_000))
        assertTrue(permis(PlanBandes.IARU_R2, 7_250_000))
        assertTrue(permis(PlanBandes.IARU_R3, 7_250_000))
        // 80 m : 3,8 MHz (R1), 4,0 (R2), 3,9 (R3)
        assertFalse(permis(PlanBandes.IARU_R1, 3_850_000))
        assertTrue(permis(PlanBandes.IARU_R2, 3_950_000))
        assertFalse(permis(PlanBandes.IARU_R3, 3_950_000))
        // 6 m jusqu'à 54 MHz hors Région 1
        assertFalse(permis(PlanBandes.IARU_R1, 53_000_000))
        assertTrue(permis(PlanBandes.IARU_R2, 53_000_000))
        // CB : jamais dans un plan radioamateur
        PlanBandes.entries.forEach { assertFalse(permis(it, 27_405_000)) }
        assertEquals(PlanBandes.IARU_R2, PlanBandes.deCle("r2"))
    }
}
