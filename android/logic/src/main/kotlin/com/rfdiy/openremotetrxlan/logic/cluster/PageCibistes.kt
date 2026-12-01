// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Spot de la page des cibistes : numéro (croissant), spot lu, âge exact (s). */
data class SpotWeb(val id: Long, val brut: SpotBrut, val ageS: Double)

/** La page ne ressemble plus au tableau attendu : la source passe en échec, jamais un faux spot. */
class FormatPageException(message: String) : Exception(message)

/**
 * Cluster DX des cibistes (https://clusterdx.org), bande des 11 m. Pas de telnet ni d'API : la page publique
 * `spots.php` est un tableau HTML des 100 derniers spots (numéro, heure de PARIS, spotteur, fréquence en kHz,
 * indicatif, commentaire), sans mode ni pays. Relevé le 2026-12-01, inchangé depuis le 2026-10-27.
 *
 * Bonne conduite : une requête par minute au plus (la page se rafraîchit elle-même toutes les 60 s), réponse
 * bornée, agent identifié, lecture seule : aucun indicatif ni compte envoyé.
 */
object PageCibistes {
    const val URL = "https://clusterdx.org/spots.php"
    const val RELEVE_MS = 60_000L
    const val OCTETS_MAX = 1_000_000
    const val AGENT = "openRemoteTRXlan (cluster DX, lecture seule, 1 requete/min)"

    private val PARIS = ZoneId.of("Europe/Paris")
    private val HEURE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val TABLEAU = Regex("<table[^>]*class=\"[^\"]*\\bspots\\b[^\"]*\"", RegexOption.IGNORE_CASE)
    private val RANGEE = Regex("<tr[^>]*data-id=\"(\\d{1,12})\"[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val CASE = Regex("<td[^>]*class=\"([a-z]+)\"[^>]*>(.*?)</td>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BALISE = Regex("<[^>]*>")

    /** (spots, rangées illisibles) ; FormatPageException si le tableau a disparu. `maintenantMs` : heure UTC du serveur. */
    fun lire(html: String, maintenantMs: Long): Pair<List<SpotWeb>, Int> {
        if (!TABLEAU.containsMatchIn(html)) throw FormatPageException("tableau des spots introuvable : la page a changé")
        val rangees = RANGEE.findAll(html).toList()
        val spots = mutableListOf<SpotWeb>()
        var mauvaises = 0
        for (r in rangees) {
            val s = runCatching { rangee(r.groupValues[1].toLong(), r.groupValues[2], maintenantMs) }.getOrNull()
            if (s != null) spots += s else mauvaises++
        }
        if (rangees.isNotEmpty() && spots.isEmpty()) throw FormatPageException("aucune rangée lisible : la page a changé")
        return spots to mauvaises
    }

    private fun texte(html: String): String =
        TexteCluster.garder(TexteCluster.entites(html.replace(BALISE, ""))).split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    private fun rangee(id: Long, html: String, maintenantMs: Long): SpotWeb? {
        val cases = CASE.findAll(html).associate { it.groupValues[1].lowercase() to texte(it.groupValues[2]) }
        val quand = LocalDateTime.parse(cases["timestamp"] ?: return null, HEURE).atZone(PARIS).toInstant().toEpochMilli()
        val ageS = (maintenantMs - quand) / 1000.0
        if (ageS < -300) return null                                   // dans le futur : horloge du site ou page fausse
        val khz = cases["freq"]?.toDoubleOrNull() ?: return null
        if (khz !in 100.0..300_000_000.0) return null
        val dx = (cases["dxcall"] ?: return null).uppercase()
        val de = TexteCluster.base(cases["spotter"] ?: return null)
        if (!TexteCluster.estIndicatif(dx) || !TexteCluster.estIndicatif(de)) return null
        val commentaire = cases["comment"].orEmpty().take(LigneDx.COMMENTAIRE_MAX)
        val utc = java.time.Instant.ofEpochMilli(quand).atZone(ZoneId.of("UTC"))
        val heure = "%02d%02d".format(utc.hour, utc.minute)
        return SpotWeb(id, SpotBrut(khz, dx, de, LigneDx.modeDans(commentaire), commentaire, heure, false), maxOf(0.0, ageS))
    }
}
