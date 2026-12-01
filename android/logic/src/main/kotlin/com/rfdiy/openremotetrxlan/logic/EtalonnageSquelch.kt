// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/**
 * Assistant d'étalonnage du squelch (lot L5 bis), même principe qu'openRemoteTRX (menu 2.10 de sa console) :
 * l'opérateur met le squelch du poste sur 1, 2… 9 puis 9+10 (lu sur l'afficheur du poste) ; à chaque fois on garde
 * le réglage SQL relu (0 à 1). Lecture seule : rien n'est écrit au poste, aucune émission.
 * Résultat : 10 points strictement croissants, ceux qu'attendent les écrans ([Radio.squelchCal]).
 */
class EtalonnageSquelch {
    private val points = mutableListOf<Double>()

    /** Étape en cours, de 0 (S1) à 9 (S9+10) ; 10 = terminé. */
    val etape get() = points.size
    val termine get() = points.size == Radio.SQUELCH_LEVELS_DB.size

    /** Ce que l'afficheur du poste doit montrer à cette étape : « 1 » … « 9 », « 9+10 ». */
    val cible: String get() = if (etape >= 9) "9+10" else "${etape + 1}"   // i18n-ok

    val captures: List<Double> get() = points.toList()

    /** Le point proposé serait-il accepté ? (strictement au-dessus du précédent, au-dessus de 0). */
    fun acceptable(sql: Double?): Boolean =
        sql != null && !termine && sql > 0 && sql <= 1 && sql > (points.lastOrNull() ?: 0.0)

    /** Garde le réglage SQL relu pour l'étape en cours ; faux s'il est refusé. */
    fun capter(sql: Double?): Boolean {
        if (!acceptable(sql)) return false
        points += sql!!
        return true
    }

    fun annulerDernier() {
        points.removeLastOrNull()
    }

    fun recommencer() = points.clear()

    /** Table finale validée, ou null tant que l'assistant n'est pas terminé. */
    fun resultat(): List<Double>? = if (termine) Radio.squelchCal(points) else null
}
