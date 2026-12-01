// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlin.test.Test
import kotlin.test.assertEquals

class QualiteLiaisonTest {
    /** 10 s de relevés, une par seconde : 50 paquets de son par seconde, avec les pertes et trous donnés. */
    private fun serie(rtt: Double, perdusParS: Int = 0, trousToutesLesS: Int = 0, silence: Long = 20): QualiteLiaison {
        val q = QualiteLiaison()
        var recus = 0L; var perdus = 0L; var trous = 0L
        for (s in 0..10) {
            q.ajouter(MesureLiaison(s * 1000L, rtt, recus, perdus, perdus, trous, silence))
            recus += 50 - perdusParS; perdus += perdusParS
            if (trousToutesLesS > 0 && s % trousToutesLesS == 0) trous++
        }
        return q
    }

    @Test
    fun niveaux() {
        assertEquals(NiveauLiaison.BONNE, serie(30.0).vue().niveau)
        assertEquals(NiveauLiaison.MOYENNE, serie(200.0).vue().niveau, "retard notable")
        assertEquals(NiveauLiaison.MAUVAISE, serie(500.0).vue().niveau, "gros retard")
        assertEquals(NiveauLiaison.MAUVAISE, serie(30.0, perdusParS = 5).vue().niveau, "10 % de pertes")
        assertEquals(NiveauLiaison.MOYENNE, serie(30.0, perdusParS = 1).vue().niveau, "2 % de pertes")
        assertEquals(NiveauLiaison.MAUVAISE, serie(30.0, trousToutesLesS = 2).vue().niveau, "son haché")
        assertEquals(NiveauLiaison.MAUVAISE, serie(30.0, silence = 2000).vue().niveau, "poste muet")
        assertEquals(NiveauLiaison.INCONNUE, QualiteLiaison().vue().niveau)
        val v = serie(42.4, perdusParS = 1).vue()
        assertEquals(42, v.rttMs)
        assertEquals(2.0, v.pertesPct, 0.01)
    }
}
