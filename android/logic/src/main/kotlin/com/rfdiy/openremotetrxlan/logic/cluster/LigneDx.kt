// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

/** Spot tel que lu (ligne « DX de » d'un serveur, ou rangée de la page des cibistes). */
data class SpotBrut(
    val khz: Double,
    val dx: String,
    /** Indicatif du spotteur, sans SSID ni « -# ». */
    val de: String,
    /** Mode nommé dans le commentaire (PlanCluster.MODES ou NUMERIQUES), null s'il n'est pas dit. */
    val mode: String?,
    val commentaire: String,
    /** Heure UTC « HHMM ». */
    val heure: String,
    /** Spotteur automatique (RBN, « -# »). */
    val automatique: Boolean,
)

/**
 * Lignes « DX de » des serveurs (DXSpider, AR-Cluster, CC Cluster, RBN). Les colonnes varient d'un logiciel à
 * l'autre : on lit les champs dans l'ordre, sans se fier aux positions. Exemple :
 * `DX de F5XYZ:     14195.0  K1ABC        59 tnx                         1847Z JN18`
 */
object LigneDx {
    const val COMMENTAIRE_MAX = 60

    private val LIGNE = Regex(
        "DX de\\s+([A-Za-z0-9/#\\-]{3,20}):\\s*(\\d{2,8}(?:\\.\\d{1,3})?)\\s+([A-Za-z0-9/]{3,20})" +
            "(?:\\s+(.*?))?\\s+(\\d{2})(\\d{2})Z(?:\\s+[A-Za-z0-9/<>\\-]{1,14})?\\s*",
    )
    private val MOT = Regex("[A-Za-z0-9]+")

    /** Mot du commentaire -> mode suivi, ou numérique (toujours écarté ensuite). */
    private val MOTS_MODE = mapOf(
        "CW" to "CW", "SSB" to "SSB", "USB" to "SSB", "LSB" to "SSB", "PH" to "SSB", "PHONE" to "SSB",
        "FM" to "FM", "AM" to "AM", "FREEDV" to "FREEDV", "FDV" to "FREEDV",
        "RTTY" to "RTTY", "FT8" to "FT8", "FT4" to "FT4",
    ) + listOf("PSK", "PSK31", "PSK63", "BPSK", "BPSK31", "JT65", "JT9", "MSK144", "Q65", "JS8", "OLIVIA", "SSTV",
        "HELL", "MFSK", "DIGI", "DATA", "FSK441", "WSPR", "VARAC").associateWith { "DIGI" }

    fun estLigneDx(ligne: String) = ligne.trimStart().startsWith("DX de ")

    /** Premier mot du commentaire qui nomme un mode. */
    fun modeDans(commentaire: String): String? =
        MOT.findAll(commentaire.uppercase()).firstNotNullOfOrNull { MOTS_MODE[it.value] }

    /** Spot lisible, ou null (ligne mal formée : le flux continue). */
    fun lire(ligne: String): SpotBrut? {
        val m = LIGNE.matchEntire(ligne.trim()) ?: return null
        val (spotteur, freq, dxLu, comm, hh, mm) = m.destructured
        if (hh.toInt() > 23 || mm.toInt() > 59) return null
        val khz = freq.toDoubleOrNull() ?: return null
        if (khz !in 100.0..300_000_000.0) return null
        val dx = dxLu.uppercase()
        val brut = spotteur.uppercase()
        val de = TexteCluster.base(brut)
        if (!TexteCluster.estIndicatif(dx) || !TexteCluster.estIndicatif(de)) return null
        val commentaire = comm.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").take(COMMENTAIRE_MAX)
        return SpotBrut(khz, dx, de, modeDans(commentaire), commentaire, hh + mm, brut.endsWith("-#"))
    }
}
