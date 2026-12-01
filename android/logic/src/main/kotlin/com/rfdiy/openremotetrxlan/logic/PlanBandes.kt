// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/**
 * Plans de bandes d'émission par région IARU (demande de l'utilisateur du 2026-12-01 : ne pas bloquer un opérateur
 * en règle dans son pays). Plan par défaut déduit du pays du téléphone, modifiable dans les Réglages. Les règles
 * NATIONALES à l'intérieur d'une région (60 m, 160 m, puissances) restent sous la responsabilité de l'opérateur.
 * Bandes HF et 50 MHz que l'IC-7300MK2 peut émettre (règlement des radiocommunications de l'UIT, tableau des
 * attributions, et plans de l'IARU).
 */
enum class PlanBandes(val cle: String, val bandes: List<Bande>) {
    IARU_R1(
        "r1",
        listOf(
            Bande(1_810_000, 2_000_000), Bande(3_500_000, 3_800_000), Bande(5_351_500, 5_366_500),
            Bande(7_000_000, 7_200_000), Bande(10_100_000, 10_150_000), Bande(14_000_000, 14_350_000),
            Bande(18_068_000, 18_168_000), Bande(21_000_000, 21_450_000), Bande(24_890_000, 24_990_000),
            Bande(28_000_000, 29_700_000), Bande(50_000_000, 52_000_000),
        ),
    ),
    IARU_R2(
        "r2",
        listOf(
            Bande(1_800_000, 2_000_000), Bande(3_500_000, 4_000_000), Bande(5_330_500, 5_406_400),
            Bande(7_000_000, 7_300_000), Bande(10_100_000, 10_150_000), Bande(14_000_000, 14_350_000),
            Bande(18_068_000, 18_168_000), Bande(21_000_000, 21_450_000), Bande(24_890_000, 24_990_000),
            Bande(28_000_000, 29_700_000), Bande(50_000_000, 54_000_000),
        ),
    ),
    IARU_R3(
        "r3",
        listOf(
            Bande(1_800_000, 2_000_000), Bande(3_500_000, 3_900_000), Bande(5_351_500, 5_366_500),
            Bande(7_000_000, 7_300_000), Bande(10_100_000, 10_150_000), Bande(14_000_000, 14_350_000),
            Bande(18_068_000, 18_168_000), Bande(21_000_000, 21_450_000), Bande(24_890_000, 24_990_000),
            Bande(28_000_000, 29_700_000), Bande(50_000_000, 54_000_000),
        ),
    ),
    ;

    companion object {
        fun deCle(c: String?): PlanBandes? = entries.firstOrNull { it.cle == c }

        /** Région 2 : les Amériques et le Groenland. */
        private val R2 = setOf(
            "us", "ca", "mx", "gt", "bz", "sv", "hn", "ni", "cr", "pa", "cu", "jm", "ht", "do", "pr", "bs", "bb", "tt",
            "ag", "dm", "gd", "kn", "lc", "vc", "aw", "cw", "sx", "bq", "vi", "vg", "ky", "tc", "bm", "ai", "ms", "gp",
            "mq", "bl", "mf", "pm", "co", "ve", "gy", "sr", "gf", "ec", "pe", "bo", "br", "py", "uy", "ar", "cl", "fk", "gl",
        )

        /** Région 3 : Asie (hors Moyen-Orient et ex-URSS), Océanie, Iran. */
        private val R3 = setOf(
            "au", "nz", "jp", "cn", "tw", "hk", "mo", "kr", "kp", "mn", "in", "pk", "bd", "lk", "np", "bt", "mv", "af",
            "ir", "mm", "th", "la", "kh", "vn", "my", "sg", "bn", "id", "tl", "ph", "pg", "fj", "sb", "vu", "nc", "pf",
            "ws", "to", "ki", "tv", "nr", "fm", "mh", "pw", "gu", "mp", "as", "ck", "nu", "wf",
        )

        /** Plan déduit du pays (code ISO à deux lettres, celui du réseau ou de la carte SIM) ; Région 1 sinon. */
        fun duPays(iso: String?): PlanBandes = when (iso?.trim()?.lowercase()) {
            in R2 -> IARU_R2
            in R3 -> IARU_R3
            else -> IARU_R1
        }
    }
}
