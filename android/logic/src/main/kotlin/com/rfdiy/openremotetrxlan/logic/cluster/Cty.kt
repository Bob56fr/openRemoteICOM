// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

/** Pays et continent d'un indicatif. */
data class Pays(val nom: String, val continent: String)

/**
 * Table des pays d'après cty.dat (AD1C, country-files.com). Une entité :
 * ```
 * France:                   14:  27:  EU:   46.00:    -2.00:    -1.0:  F:
 *     F,HW,HX,=F6DXB/YL,TM0(14)[27];
 * ```
 * Préfixes séparés par des virgules, fin par « ; » ; « =INDICATIF » = indicatif exact ; corrections entre
 * (zone CQ) [zone UIT] <lat/lon> {continent} ~fuseau~. Fichier absent ou illisible : table vide, pays inconnus.
 */
class Cty private constructor(
    private val prefixes: Map<String, Pays>,
    private val exacts: Map<String, Pays>,
    val entites: Int,
) {
    private val longueurMax = prefixes.keys.maxOfOrNull { it.length } ?: 0

    fun chercher(indicatif: String): Pays? {
        val c = indicatif.uppercase().trim()
        if (c.isEmpty()) return null
        exacts[c]?.let { return it }
        var parties = c.split('/').filter { it.isNotEmpty() }
        if (parties.lastOrNull() == "MM") return null                    // maritime mobile : aucun pays
        parties = parties.filter { it !in SUFFIXES && !it.all(Char::isDigit) }
        if (parties.isEmpty()) return null
        if (parties.size == 1) return exacts[parties[0]] ?: plusLong(parties[0])
        // « EA8/F4ABC » ou « F4ABC/EA8 » : la partie la plus courte est le préfixe d'emprunt
        return plusLong(parties.minBy { it.length })
    }

    private fun plusLong(t: String): Pays? {
        for (n in minOf(t.length, longueurMax) downTo 1) prefixes[t.substring(0, n)]?.let { return it }
        return null
    }

    companion object {
        const val URL = "https://www.country-files.com/cty/cty.dat"      // vérifiée le 2026-12-01
        const val OCTETS_MAX = 2_000_000
        /** En dessous : fichier incomplet, refusé. */
        const val ENTITES_MIN = 300
        val VIDE = Cty(emptyMap(), emptyMap(), 0)

        private val SUFFIXES = setOf("P", "M", "MM", "AM", "QRP", "A", "B", "LH", "LGT", "J", "R")
        // « ] » et « } » échappés : le moteur d'Android (ICU) les refuse seuls, contrairement à Java.
        private val CORRECTION = Regex("\\((\\d+)\\)|\\[(\\d+)\\]|<[^>]*>|\\{([A-Z]{2})\\}|~[^~]*~")

        /** Lit le fichier ; IllegalArgumentException s'il est mal formé ou incomplet. */
        fun lire(texte: String): Cty {
            val prefixes = HashMap<String, Pays>()
            val exacts = HashMap<String, Pays>()
            var entites = 0
            var entete: List<String>? = null
            val corps = StringBuilder()
            for (ligne in texte.lineSequence()) {
                if (ligne.isBlank()) continue
                if (!ligne[0].isWhitespace()) {
                    require(entete == null) { "entité sans « ; » final : ${entete?.get(0)}" }
                    val champs = ligne.split(':').map { it.trim() }
                    require(champs.size >= 9 && champs[3] in PlanCluster.CONTINENTS) { "en-tête illisible : ${ligne.take(60)}" }
                    entete = champs
                    corps.clear()
                    continue
                }
                val e = requireNotNull(entete) { "préfixes sans en-tête" }
                corps.append(ligne.trim())
                if (ligne.trimEnd().endsWith(";")) {
                    entites++
                    val pays = Pays(e[0].take(40), e[3])
                    for (item in corps.toString().trimEnd(';').split(',')) {
                        val brut = item.trim()
                        if (brut.isEmpty()) continue
                        var continent = pays.continent
                        CORRECTION.findAll(brut).forEach { m -> m.groups[3]?.let { continent = it.value } }
                        val cle = brut.replace(CORRECTION, "").uppercase()
                        val p = if (continent == pays.continent) pays else pays.copy(continent = continent)
                        if (cle.startsWith("=")) exacts[cle.substring(1)] = p
                        else if (cle.isNotEmpty()) prefixes.putIfAbsent(cle, p)
                    }
                    entete = null
                }
            }
            require(entete == null) { "entité sans « ; » final : ${entete?.get(0)}" }
            return Cty(prefixes, exacts, entites)
        }

        /** Fichier téléchargé : vérifié (taille, nombre d'entités) AVANT de remplacer l'ancien. */
        fun verifier(octets: ByteArray): Cty {
            require(octets.size <= OCTETS_MAX) { "cty.dat trop gros" }
            val cty = lire(String(octets, Charsets.ISO_8859_1))
            require(cty.entites >= ENTITES_MIN) { "seulement ${cty.entites} entités : cty.dat incomplet" }
            return cty
        }
    }
}
