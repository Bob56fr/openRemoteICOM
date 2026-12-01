// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

/**
 * Bandes d'un spot et mode probable (plan IARU Région 1 simplifié). Le mode n'est déduit de la fréquence que si le
 * spot ne le dit pas, et la déduction est marquée comme telle. FT8 et FT4 sont reconnus à 3 kHz au-dessus de leur
 * fréquence d'appel.
 */
object PlanCluster {
    /** Modes suivis ; le numérique est toujours écarté. */
    val MODES = listOf("SSB", "AM", "FM", "FREEDV", "CW")
    val MODES_DEFAUT = setOf("SSB", "AM", "FM", "FREEDV")
    val NUMERIQUES = setOf("FT8", "FT4", "RTTY", "DIGI")
    val CONTINENTS = listOf("EU", "AF", "AS", "NA", "SA", "OC", "AN")

    /** Nom, début et fin (kHz) ; seules les bandes reçues par le poste (≤ 74,8 MHz). */
    val BANDES = listOf(
        Triple("160m", 1810.0, 2000.0), Triple("80m", 3500.0, 3800.0), Triple("60m", 5351.5, 5366.5),
        Triple("40m", 7000.0, 7200.0), Triple("30m", 10100.0, 10150.0), Triple("20m", 14000.0, 14350.0),
        Triple("17m", 18068.0, 18168.0), Triple("15m", 21000.0, 21450.0), Triple("12m", 24890.0, 24990.0),
        Triple("11m", 25615.0, 27995.0), Triple("10m", 28000.0, 29700.0), Triple("6m", 50000.0, 52000.0),
        Triple("4m", 70000.0, 70500.0),
    )
    const val KHZ_MAX = 74_800.0

    private val FT8 = listOf(1840.0, 3573.0, 5357.0, 7074.0, 10136.0, 14074.0, 18100.0, 21074.0, 24915.0, 28074.0, 50313.0, 70154.0)
    private val FT4 = listOf(3575.5, 7047.5, 10140.0, 14080.0, 18104.0, 21140.0, 24919.0, 28180.0, 50318.0)

    /** Fin du segment CW, puis fin du segment numérique (au-delà : phonie). */
    private val SEGMENTS = mapOf(
        "160m" to (1838.0 to 1843.0), "80m" to (3570.0 to 3600.0), "60m" to (5354.0 to 5366.0),
        "40m" to (7040.0 to 7060.0), "30m" to (10130.0 to 10150.0), "20m" to (14070.0 to 14101.0),
        "17m" to (18095.0 to 18111.0), "15m" to (21070.0 to 21151.0), "12m" to (24915.0 to 24931.0),
        "10m" to (28070.0 to 28225.0), "6m" to (50100.0 to 50100.0), "4m" to (70100.0 to 70100.0),
    )

    fun bande(khz: Double): String? = BANDES.firstOrNull { khz >= it.second && khz <= it.third }?.first

    /** Mode probable d'après le plan de bande ; null hors bande. */
    fun modeProbable(khz: Double): String? {
        val b = bande(khz) ?: return null
        if (FT8.any { khz >= it && khz <= it + 3.0 }) return "FT8"
        if (FT4.any { khz >= it && khz <= it + 3.0 }) return "FT4"
        if (b == "11m") return "SSB"                                   // l'essentiel du DX 11 m est en BLU
        val (finCw, finNum) = SEGMENTS[b] ?: return null
        return when {
            khz < finCw -> "CW"
            khz < finNum -> "DIGI"
            b == "10m" && khz >= 29510.0 -> "FM"
            else -> "SSB"
        }
    }

    /** Mode du poste pour un QSY (jamais un mode DATA) ; null = on ne sait pas, le poste garde son mode. */
    fun modeQsy(mode: String, khz: Double): String? = when (mode) {
        "SSB" -> if (khz < 10_000.0) "LSB" else "USB"
        "FREEDV" -> "USB"                                              // FreeDV : écoute en BLU
        "CW", "AM", "FM" -> mode
        else -> null
    }
}
