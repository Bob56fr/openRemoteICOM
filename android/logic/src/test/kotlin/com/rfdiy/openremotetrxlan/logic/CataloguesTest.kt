// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Catalogues de textes (`logic/src/main/resources/i18n/<domaine>.<langue>.json`) : chaque langue a exactement les
 * clés du français et les mêmes champs `{nom}` ; aucune clé n'est oubliée dans les sources (ménage 0.8.2, avant
 * l'ajout du portugais et du japonais : pas de texte traduit pour rien).
 */
class CataloguesTest {
    private val domains = listOf("client", "shared", "app", "lan")
    private val i18n = File("src/main/resources/i18n")
    private val field = Regex("""\{([a-z_]+)\}""")

    private fun read(domain: String, lang: String): Map<String, String> {
        val obj = Json.parseToJsonElement(File(i18n, "$domain.$lang.json").readText()) as JsonObject
        return obj.mapValues { (it.value as JsonPrimitive).content }
    }

    @Test
    fun `chaque langue a les cles et les champs du francais`() {
        for (domain in domains) {
            val fr = read(domain, "fr")
            for (lang in Tr.LANGS - "fr") {
                val other = read(domain, lang)
                assertEquals(fr.keys.sorted(), other.keys.sorted(), "$domain.$lang.json : clés différentes du français")
                for ((key, text) in fr) {
                    val want = field.findAll(text).map { it.value }.toSortedSet()
                    val got = field.findAll(other.getValue(key)).map { it.value }.toSortedSet()
                    assertEquals(want, got, "$domain.$lang.json, $key : champs différents du français")
                }
            }
        }
    }

    @Test
    fun `langues proposees - catalogues presents et liste d'Android identique`() {
        for (lang in Tr.OFFERED) for (domain in domains) assertTrue(File(i18n, "$domain.$lang.json").isFile, "$domain.$lang.json manque")
        // Réglages > Applications > Langue d'Android 13+ (app/src/main/res/xml/locales_config.xml)
        val xml = File("../app/src/main/res/xml/locales_config.xml").readText()
        val android = Regex("""android:name="([a-zA-Z-]+)"""").findAll(xml).map { it.groupValues[1].substringBefore('-') }.toList()
        assertEquals(Tr.OFFERED, android, "locales_config.xml différent de Tr.OFFERED")
    }

    @Test
    fun `aucune cle inutilisee`() {
        // Sources de tous les modules (logic, core, app…), hors compilations
        val src = File("..").listFiles().orEmpty()
            .map { File(it, "src/main") }.filter { it.isDirectory }
            .flatMap { dir -> dir.walk().filter { it.isFile && it.extension == "kt" }.toList() }
            .joinToString("\n") { it.readText() }
        assertTrue(src.contains("object Tr"), "sources introuvables")
        val literals = Regex(""""([a-z0-9_]+(?:\.[a-z0-9_]+)+)"""").findAll(src).map { it.groupValues[1] }.toSet()
        // Clés construites par morceaux : "lan.refus." + raison, "power.step_$it", Tr.section("refus")
        val prefixes = Regex(""""([a-z0-9_]+\.[a-z0-9_.]*)"\s*\+""").findAll(src).map { it.groupValues[1] }.toSet() +
            Regex(""""([a-z0-9_]+\.[a-z0-9_.]*?)\$""").findAll(src).map { it.groupValues[1] }.toSet() +
            Regex("""Tr\.section\("([a-z0-9_.]+)"\)""").findAll(src).map { it.groupValues[1] + "." }.toSet()
        fun used(key: String) = key in literals || key.replace(Regex("_(one|other)$"), "") in literals ||
            prefixes.any { key.startsWith(it) }
        val unused = domains.flatMap { d -> read(d, "fr").keys.filterNot(::used).map { "$d : $it" } }
        assertTrue(unused.isEmpty(), "clés inutilisées (à retirer de toutes les langues) :\n" + unused.joinToString("\n"))
    }
}
