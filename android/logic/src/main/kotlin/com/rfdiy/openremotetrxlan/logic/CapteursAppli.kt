// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/**
 * Ce que la couche Android relève (lot L6), traduit en [ContexteAppli] pour la règle 6 du § 6.2 : retour en réception
 * en arrière-plan hors session média, écran verrouillé hors mode autorisé, appel.
 */
data class CapteursAppli(
    /** Écran de l'application visible (MainActivity entre onStart et onStop, rotation exclue). */
    val premierPlan: Boolean,
    /** Android Auto connecté (la voiture a ouvert le lecteur). */
    val voiture: Boolean,
    /** Session média prise pour le PTT par le bouton du casque ou du volant. */
    val boutonsPtt: Boolean,
    /** Mode conduite mis à la main dans les Réglages. */
    val conduiteManuelle: Boolean,
    /** Écran éteint ou verrouillé. */
    val ecranVerrouille: Boolean,
    /** Téléphone qui sonne ou appel en cours (mode audio d'Android). */
    val appelTelephone: Boolean,
    /** Son pris par une autre application pour un moment (appel par une messagerie, assistant vocal). */
    val sonPrisPourUnMoment: Boolean,
) {
    /**
     * Session média : la voiture ou le PTT par les boutons ; c'est elle qui permet l'émission application en
     * arrière-plan. Écran verrouillé permis : voiture, mode conduite ou PTT par les boutons (le téléphone n'est pas
     * tenu en main ; le PTT tactile, lui, n'est pas utilisable écran verrouillé).
     */
    fun contexte() = ContexteAppli(
        premierPlan = premierPlan,
        sessionMediaActive = voiture || boutonsPtt,
        ecranVerrouille = ecranVerrouille,
        ecranVerrouilleAutorise = voiture || conduiteManuelle || boutonsPtt,
        appelEnCours = appelTelephone || sonPrisPourUnMoment,
    )
}
