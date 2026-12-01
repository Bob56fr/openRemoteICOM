// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/** Alerte TOS montrée à l'écran : [sonore] au-delà de 3, silencieuse au-delà de 2 ; [tosMax] le plus haut relevé. */
data class AlerteTos(val sonore: Boolean, val tosMax: Double)

/**
 * Surveillance du TOS pendant NOTRE émission (demande du 2026-12-01) : alerte rouge silencieuse au-delà de 2, sonore
 * au-delà de 3, après 500 ms au-dessus du seuil (pas sur une pointe au passage en émission). L'émission n'est pas
 * coupée. Les alertes se désactivent pour la session (nouvelle connexion = réactivées).
 */
class SurveillanceTos(private val dureeMs: Long = 500) {
    var actives = true
        private set
    var alerte: AlerteTos? = null
        private set
    private var niveauEnCours = 0
    private var depuis = 0L

    /** [tos] : TOS relu pendant notre émission, null hors émission ou non relu. Vrai s'il faut jouer le son. */
    fun relever(t: Long, tos: Double?): Boolean {
        val niveau = when {
            tos == null -> 0
            tos > 3.0 -> 2
            tos > 2.0 -> 1
            else -> 0
        }
        if (niveau != niveauEnCours) { niveauEnCours = niveau; depuis = t }
        if (tos != null) alerte?.let { alerte = it.copy(tosMax = maxOf(it.tosMax, tos)) }
        if (!actives || niveau == 0 || t - depuis < dureeMs) return false
        val avant = alerte
        val sonore = niveau == 2
        if (avant == null || (sonore && !avant.sonore)) {
            alerte = AlerteTos(sonore, maxOf(avant?.tosMax ?: 0.0, tos!!))
            return sonore
        }
        return false
    }

    /** Alerte fermée ; [desactiver] : plus aucune alerte TOS jusqu'à la prochaine connexion. */
    fun fermer(desactiver: Boolean) {
        alerte = null
        if (desactiver) actives = false
    }
}
