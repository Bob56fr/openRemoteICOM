// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.core

import android.content.Context
import com.rfdiy.openremotetrxlan.logic.MemoireReglages
import com.rfdiy.openremotetrxlan.logic.Reglage
import com.rfdiy.openremotetrxlan.protocol.Memory
import kotlinx.serialization.json.Json

/** Mémoires du poste, gardées dans le téléphone (CAHIER-DES-CHARGES.md § 9), par compte. */
class MemoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("memoires", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(compte: String): List<Memory> =
        try { json.decodeFromString<List<Memory>>(prefs.getString(compte, "[]") ?: "[]") } catch (e: Exception) { emptyList() }

    fun save(compte: String, memoires: List<Memory>) {
        prefs.edit().putString(compte, json.encodeToString(memoires)).apply()
    }
}

/** Étalonnage du squelch (lot L5 bis), par compte : 10 valeurs SQL de 0 à 1 séparées par « ; ». */
class SquelchStore(context: Context) {
    private val prefs = context.getSharedPreferences("squelch", Context.MODE_PRIVATE)

    fun load(compte: String): List<Double>? =
        prefs.getString(compte, null)?.split(';')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 10 }

    fun save(compte: String, points: List<Double>?) {
        if (points == null) prefs.edit().remove(compte).apply()
        else prefs.edit().putString(compte, points.joinToString(";")).apply()
    }
}

/**
 * Valeurs d'origine des réglages du poste changés par l'application (§ 7), par compte : gardées même si
 * l'application est tuée, pour les remettre à la déconnexion suivante. Écrites tout de suite (commit).
 */
class MemoireReglagesPrefs(context: Context, private val compte: String) : MemoireReglages {
    private val prefs = context.getSharedPreferences("reglages_origine", Context.MODE_PRIVATE)

    override fun lire(): Map<Reglage, Int> = (prefs.getString(compte, "") ?: "").split(';').mapNotNull {
        val (k, v) = it.split('=', limit = 2).takeIf { p -> p.size == 2 } ?: return@mapNotNull null
        val r = runCatching { Reglage.valueOf(k) }.getOrNull() ?: return@mapNotNull null
        r to (v.toIntOrNull() ?: return@mapNotNull null)
    }.toMap()

    override fun ecrire(valeurs: Map<Reglage, Int>) {
        prefs.edit().putString(compte, valeurs.entries.joinToString(";") { "${it.key.name}=${it.value}" }).commit()
    }

    override fun effacer() {
        prefs.edit().remove(compte).commit()
    }
}
