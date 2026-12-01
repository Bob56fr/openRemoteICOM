// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

import com.rfdiy.openremotetrxlan.logic.CbDivisions
import com.rfdiy.openremotetrxlan.logic.Spot
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Carnet des spots reçus : filtres des réglages, doublons, durée de vie, taille bornée.
 *
 * - Filtres (bandes, modes, continent du spotteur) appliqués à l'AFFICHAGE : un réglage changé vaut aussitôt,
 *   dans les deux sens, sans couper les serveurs.
 * - Même indicatif à ±1 kHz = même spot : heure remise à jour, spotteurs comptés.
 * - Durée de vie : celle des réglages (15 min par défaut), 10 min pour le RBN ; la plus longue l'emporte.
 * - Le numérique (FT8, FT4, RTTY, autres) est TOUJOURS écarté ; au-delà de 74,8 MHz (hors du poste) aussi.
 * - Cibistes : indicatifs hors cty.dat, pays d'après le numéro de division, pas de filtre de continent.
 * - L'âge se compte à la RÉCEPTION (l'heure « HHMMZ » est à la minute et parfois fausse) ; seule la page des
 *   cibistes donne l'âge exact de spots déjà anciens.
 *
 * Horloge murale en ms (âge affiché par les écrans). Appelé d'un seul fil à la fois (le moteur le protège).
 */
class CarnetCluster(private var reglages: ReglagesCluster, private var cty: Cty = Cty.VIDE, private val max: Int = 1000) {
    private class Entree(
        val id: Long, var khz: Double, val dx: String, val de: String, val continentDe: String?, val cb: Boolean, var mode: String, var devine: Boolean,
        var commentaire: String, var heure: String, val sortes: MutableSet<String>, val pays: Pays?,
        var vuMs: Long, var finMs: Long, val spotteurs: MutableList<String>,
    )

    private val spots = LinkedHashMap<Long, Entree>()
    private var suivant = 1L
    var recus = 0; private set
    var ecartes = 0; private set

    fun regler(r: ReglagesCluster) { reglages = r }
    fun table(c: Cty) { cty = c }
    fun taille() = spots.size
    fun vider() = spots.clear()

    private fun dureeMs(sorte: String): Long = if (sorte == "rbn") 10 * 60_000L else reglages.dureeMin * 60_000L

    /** Ajoute un spot lu ; vrai s'il change ce qui est affiché. `sorte` : « cluster », « cb » ou « rbn ». */
    fun ajouter(b: SpotBrut, sorte: String, maintenantMs: Long, ageS: Double = 0.0): Boolean {
        recus++
        val duree = dureeMs(sorte)
        val ageMs = (maxOf(0.0, ageS) * 1000).roundToLong()
        if (ageMs >= duree || b.khz > PlanCluster.KHZ_MAX) return ecarter()
        val vu = maintenantMs - ageMs
        val bande = PlanCluster.bande(b.khz)
        var mode = b.mode
        var devine = false
        if (mode == null) { mode = PlanCluster.modeProbable(b.khz); devine = true }
        if (mode in PlanCluster.NUMERIQUES) return ecarter()
        if (mode == null) mode = "SSB"                                 // hors plan de bande, mode non dit : phonie supposée
        val cb = sorte == "cb" || bande == "11m"
        val ancien = spots.values.firstOrNull { it.dx == b.dx && abs(it.khz - b.khz) <= 1.0 }
        if (ancien != null) {
            if (b.de !in ancien.spotteurs && ancien.spotteurs.size < 50) ancien.spotteurs += b.de
            ancien.sortes += sorte
            if (vu < ancien.vuMs) return true                          // plus ancien que celui connu : spotteur compté
            ancien.khz = b.khz; ancien.vuMs = vu; ancien.heure = b.heure
            ancien.finMs = maxOf(ancien.finMs, vu + duree)
            if (b.mode != null || ancien.devine) { ancien.mode = mode; ancien.devine = devine }
            if (sorte != "rbn" || ancien.commentaire.isEmpty()) ancien.commentaire = b.commentaire
            spots.remove(ancien.id); spots[ancien.id] = ancien         // le plus récent à la fin
            return true
        }
        val continentDe = if (cb) null else cty.chercher(b.de)?.continent
        val pays = if (cb) CbDivisions.country(b.dx).takeIf { it.isNotEmpty() }?.let { Pays(it, "") } else cty.chercher(b.dx)
        val e = Entree(suivant++, b.khz, b.dx, b.de, continentDe, cb, mode, devine, b.commentaire, b.heure, mutableSetOf(sorte), pays, vu, vu + duree, mutableListOf(b.de))
        spots[e.id] = e
        while (spots.size > max) spots.remove(spots.keys.first())
        return true
    }

    private fun ecarter(): Boolean { ecartes++; return false }

    /** Retire les spots arrivés en fin de vie ; vrai si quelque chose est parti. */
    fun expirer(maintenantMs: Long): Boolean {
        val partis = spots.values.filter { it.finMs <= maintenantMs }.map { it.id }
        partis.forEach { spots.remove(it) }
        return partis.isNotEmpty()
    }

    /** Le spot passe-t-il les filtres des réglages ? Sans cty.dat, le filtre de continent est inopérant. */
    private fun visible(e: Entree): Boolean {
        val r = reglages
        if (!r.cbAffiche && e.cb) return false
        if (r.bandes.isNotEmpty() && PlanCluster.bande(e.khz) !in r.bandes) return false
        if (r.modes.isNotEmpty() && e.mode !in r.modes) return false
        if (r.continents.isNotEmpty() && !e.cb && cty.entites > 0 && e.continentDe !in r.continents) return false
        return true
    }

    /** Spots affichés (filtres des réglages), triés par fréquence. */
    fun tous(): List<Spot> = spots.values.filter(::visible).map { e ->
        val sorte = listOf("cluster", "cb", "rbn").first { it in e.sortes }
        Spot(
            id = e.id, khz = e.khz, hz = (e.khz * 1000).roundToLong(), dx = e.dx, de = e.de, mode = e.mode,
            modeGuessed = e.devine, kind = sorte, time = e.heure, count = e.spotteurs.size, comment = e.commentaire,
            country = e.pays?.nom.orEmpty(), continent = e.pays?.continent.orEmpty(),
            qsyMode = PlanCluster.modeQsy(e.mode, e.khz).orEmpty(), age0 = 0.0, receivedMs = e.vuMs,
        )
    }.sortedBy { it.hz }

    /** Nombre de spots par bande, clé « 20m » (pastilles des boutons de bande). */
    fun parBande(): Map<String, Int> =
        spots.values.filter(::visible).mapNotNull { PlanCluster.bande(it.khz) }.groupingBy { it }.eachCount()
}
