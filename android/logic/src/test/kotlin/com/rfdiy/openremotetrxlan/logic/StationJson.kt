// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.protocol.Hello
import com.rfdiy.openremotetrxlan.protocol.State
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Données de départ des tests : objets `hello` et `state` écrits en JSON (format des types du protocole). */
object StationJson {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    fun decode(text: String): Any {
        val obj = json.parseToJsonElement(text).jsonObject
        return when ((obj["type"] as? JsonPrimitive)?.content) {
            "hello" -> json.decodeFromJsonElement(Hello.serializer(), obj)
            "state" -> json.decodeFromJsonElement(State.serializer(), obj)
            else -> error("type inconnu dans un test : $text")
        }
    }
}
