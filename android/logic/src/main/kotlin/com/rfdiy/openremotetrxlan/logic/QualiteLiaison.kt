// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/**
 * Qualité de la liaison avec le poste (demande de l'utilisateur du 2026-12-01) : l'opérateur voit d'un coup d'œil
 * si le réseau explique ce qu'il entend (son haché, retard) ou ce que ses correspondants lui disent (coupures).
 * Calculée sur une fenêtre glissante à partir de compteurs cumulés relevés environ une fois par seconde.
 */
enum class NiveauLiaison { BONNE, MOYENNE, MAUVAISE, INCONNUE }

/** Compteurs cumulés relevés à l'instant [t] (ms). */
data class MesureLiaison(
    val t: Long,
    /** Aller-retour moyen des pings du flux de contrôle (ms), -1 si inconnu. */
    val rttMs: Double,
    val paquetsSonRecus: Long,
    val paquetsSonPerdus: Long,
    val renvoisDemandes: Long,
    /** Trous du tampon de son reçu (le haut-parleur a manqué de son). */
    val trousSon: Long,
    /** Silence du poste (ms) au moment du relevé. */
    val silenceMs: Long,
)

data class VueLiaison(
    val niveau: NiveauLiaison,
    val rttMs: Int?,
    val pertesPct: Double,
    val coupuresParMinute: Double,
    val renvoisParMinute: Double,
)

class QualiteLiaison(private val fenetreMs: Long = 10_000) {
    private val mesures = ArrayDeque<MesureLiaison>()

    fun ajouter(m: MesureLiaison) {
        mesures.addLast(m)
        while (mesures.size > 2 && m.t - mesures.first().t > fenetreMs) mesures.removeFirst()
    }

    fun vider() = mesures.clear()

    fun vue(): VueLiaison {
        val fin = mesures.lastOrNull() ?: return VueLiaison(NiveauLiaison.INCONNUE, null, 0.0, 0.0, 0.0)
        val debut = mesures.first()
        val dureeMin = ((fin.t - debut.t).coerceAtLeast(1)) / 60_000.0
        val recus = fin.paquetsSonRecus - debut.paquetsSonRecus
        val perdus = fin.paquetsSonPerdus - debut.paquetsSonPerdus
        val pertes = if (recus + perdus > 0) 100.0 * perdus / (recus + perdus) else 0.0
        val coupures = (fin.trousSon - debut.trousSon) / dureeMin
        val renvois = (fin.renvoisDemandes - debut.renvoisDemandes) / dureeMin
        val rtt = fin.rttMs.takeIf { it >= 0 }
        val assez = fin.t - debut.t >= 3_000
        val niveau = when {
            fin.silenceMs > SILENCE_MAUVAIS_MS -> NiveauLiaison.MAUVAISE
            !assez -> NiveauLiaison.INCONNUE
            (rtt ?: 0.0) > RTT_MAUVAIS_MS || pertes > PERTES_MAUVAISES_PCT || coupures >= COUPURES_MAUVAISES -> NiveauLiaison.MAUVAISE
            (rtt ?: 0.0) < RTT_BON_MS && pertes < PERTES_BONNES_PCT && coupures == 0.0 -> NiveauLiaison.BONNE
            else -> NiveauLiaison.MOYENNE
        }
        return VueLiaison(niveau, rtt?.let { Math.round(it).toInt() }, pertes, coupures, renvois)
    }

    companion object {
        const val RTT_BON_MS = 150.0
        const val RTT_MAUVAIS_MS = 400.0
        const val PERTES_BONNES_PCT = 1.0
        const val PERTES_MAUVAISES_PCT = 5.0
        /** Coupures du son reçu par minute. */
        const val COUPURES_MAUVAISES = 3.0
        const val SILENCE_MAUVAIS_MS = 1000L
    }
}
