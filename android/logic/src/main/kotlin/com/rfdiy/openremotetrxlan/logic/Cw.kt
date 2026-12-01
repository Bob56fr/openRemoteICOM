// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/*
 * Manipulation CW depuis l'écran tactile (étape 413, docs/exp-cw/cahier-des-charges.md).
 * Kotlin pur (compilé aussi par openRemoteTRX Lite) : le manipulateur, les paquets du canal « cw », le décodage de
 * SA propre manipulation et l'état montré. La station rejoue les fronts et ne garde la tonalité que tant que le bail
 * du client la couvre : l'application ne fait qu'aider, elle ne remplace jamais les coupures de la station.
 * Temps en millisecondes (Double) sur l'horloge monotone du téléphone.
 */
