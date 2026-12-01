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
     * Seul Android Auto permet d'émettre application en arrière-plan ou écran verrouillé (décision du 2026-12-01,
     * après essai : le PTT par le bouton du casque n'est PAS une exception). Le mode conduite à la main garde
     * l'écran de l'application : verrouiller le téléphone le met en arrière-plan, donc retour en réception.
     */
    fun contexte() = ContexteAppli(
        premierPlan = premierPlan,
        sessionMediaActive = voiture,
        ecranVerrouille = ecranVerrouille,
        ecranVerrouilleAutorise = voiture || conduiteManuelle,
        appelEnCours = appelTelephone || sonPrisPourUnMoment,
    )
}
