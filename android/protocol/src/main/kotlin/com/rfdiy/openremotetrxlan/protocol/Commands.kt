// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Commandes envoyées à la station (docs/protocole.md § 6). « cmd » est TOUJOURS écrit en premier : la station
 * reconnaît layout_save et bug_report à leur début, avant toute analyse JSON. `id` = numéro de la REQUÊTE
 * (repris dans result) ; l'identifiant d'une mémoire s'appelle memory_id.
 *
 * Le PTT n'existe qu'en toggle (aucune commande « émettre tant que »), et `Stop` coupe toujours.
 */
sealed class Command(val name: String) {
    protected open fun JsonObjectBuilder.params() {}

    fun toJson(id: Int? = null): JsonObject = buildJsonObject {
        put("cmd", name)
        if (id != null) put("id", id)
        params()
    }

    fun encode(id: Int? = null): String = toJson(id).toString()

    data object Stop : Command("stop")
    data class SetFrequency(val hz: Long) : Command("set_frequency") {
        override fun JsonObjectBuilder.params() { put("hz", hz) }
    }

    /** passband 0 = largeur par défaut du mode. */
    data class SetMode(val mode: String, val passband: Int = 0) : Command("set_mode") {
        override fun JsonObjectBuilder.params() { put("mode", mode); if (passband != 0) put("passband", passband) }
    }

    data class SetSquelch(val value: Double) : Command("set_squelch") {
        override fun JsonObjectBuilder.params() { put("value", value) }
    }

    data class SetFunction(val function: String, val on: Boolean) : Command("set_function") {
        override fun JsonObjectBuilder.params() { put("name", function); put("on", on) }
    }

    /** Décalage du clarifieur : `RIT` (réception) ou `XIT` (ΔTX, émission), en Hz. Refusé pendant l'émission. */
    data class SetOffset(val offset: String, val hz: Int) : Command("set_offset") {
        override fun JsonObjectBuilder.params() { put("name", offset); put("hz", hz) }
    }

    /** Entier pour AGC, PREAMP, ATT ; nombre pour RFPOWER, NR, NB : la station distingue les deux. */
    data class SetLevel(val level: String, val value: Number) : Command("set_level") {
        override fun JsonObjectBuilder.params() { put("name", level); put("value", JsonPrimitive(value)) }
    }

    data class SpectrumSet(val setting: String, val value: JsonElement) : Command("spectrum_set") {
        override fun JsonObjectBuilder.params() { put("name", setting); put("value", value) }
    }

}
