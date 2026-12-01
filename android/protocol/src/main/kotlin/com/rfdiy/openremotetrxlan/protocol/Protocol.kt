// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.protocol

/**
 * Constantes du protocole client <-> station (docs/protocole.md). Les valeurs de sécurité (battements, délais)
 * sont celles de la page web (client.js) : la station coupe d'elle-même si le client ne suit pas.
 */
object Protocol {
    /** Version comprise par cette application ; une station qui en annonce une autre est refusée (réception seule). */
    const val VERSION = 1

    /** États du PTT à afficher comme une émission. */
    val ACTIVE_STATES = setOf("KEYING", "TX", "UNKEYING")

    /** Fonctions toujours offertes (hello.features), puis celles qu'une station peut ne pas offrir. */
    val BASE_FEATURES = listOf("ptt", "frequency", "mode", "squelch", "functions", "levels", "local_release", "i18n",
        "set_lang")
}
