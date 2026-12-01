// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Façon de lire un serveur : telnet d'un cluster, telnet du RBN (télégraphie), page web des cibistes. */
enum class TypeServeur { TELNET, RBN, WEB }

/** Indicatif envoyé : celui de radioamateur ou celui de cibiste (certains opérateurs ont les deux). */
enum class Famille { OM, CB }

data class ServeurCluster(
    /** Identifiant stable (« on0dxk », « perso-1 »…). */
    val id: String,
    val nom: String,
    val type: TypeServeur,
    val famille: Famille,
    val hote: String = "",
    val port: Int = 0,
    val url: String = "",
    val actif: Boolean = true,
    /** Ajouté par l'utilisateur (supprimable). */
    val perso: Boolean = false,
) {
    val adresse: String get() = if (type == TypeServeur.WEB) url else "$hote:$port"
}

/**
 * Réglages du Cluster DX (Réglages > Cluster DX), gardés sur le téléphone. Tous les serveurs connus sont actifs par
 * défaut (décision de l'utilisateur, 2026-12-01) ; les serveurs telnet d'une même famille forment un groupe : un seul
 * connecté à la fois, dans l'ordre de la liste, le suivant prend le relais en cas de panne.
 */
data class ReglagesCluster(
    val actif: Boolean = true,
    val indicatifOm: String = "",
    val indicatifCb: String = "",
    val serveurs: List<ServeurCluster> = CONNUS,
    /** Modes affichés (PlanCluster.MODES) ; vide = tous ; le numérique est toujours écarté. */
    val modes: Set<String> = PlanCluster.MODES_DEFAUT,
    /** Bandes affichées (« 20m »…) ; vide = toutes. */
    val bandes: Set<String> = emptySet(),
    /** Continent du SPOTTEUR ; vide = tous. */
    val continents: Set<String> = emptySet(),
    /** Durée de vie d'un spot (min) ; RBN : 10 min. */
    val dureeMin: Int = 15,
    /**
     * Bandes CB affichées (Réglages > Bandes d'émission, gardé à part, pas dans [versJson]) : décoché = serveurs CB
     * arrêtés et spots du 11 m masqués.
     */
    val cbAffiche: Boolean = true,
) {
    fun indicatif(f: Famille): String = (if (f == Famille.OM) indicatifOm else indicatifCb).trim().uppercase()

    /** Le RBN ne donne que de la télégraphie : inutile (et gourmand) si la CW n'est pas affichée. */
    val rbnUtile: Boolean get() = modes.isEmpty() || "CW" in modes

    /** Serveur utilisable avec ces réglages (coché, RBN seulement avec la CW, CB seulement si les bandes CB sont affichées). */
    fun utilisable(s: ServeurCluster): Boolean =
        s.actif && (s.type != TypeServeur.RBN || rbnUtile) && (s.famille != Famille.CB || cbAffiche)

    fun versJson(): String = JsonObject(mapOf(
        "v" to JsonPrimitive(1),
        "actif" to JsonPrimitive(actif),
        "om" to JsonPrimitive(indicatifOm),
        "cb" to JsonPrimitive(indicatifCb),
        "modes" to JsonArray(modes.sorted().map(::JsonPrimitive)),
        "bandes" to JsonArray(bandes.sorted().map(::JsonPrimitive)),
        "continents" to JsonArray(continents.sorted().map(::JsonPrimitive)),
        "duree" to JsonPrimitive(dureeMin),
        // Serveurs connus : seulement l'état actif ; serveurs perso : tout.
        "serveurs" to JsonArray(serveurs.map { s ->
            JsonObject(buildMap {
                put("id", JsonPrimitive(s.id)); put("actif", JsonPrimitive(s.actif))
                if (s.perso) {
                    put("nom", JsonPrimitive(s.nom)); put("famille", JsonPrimitive(s.famille.name))
                    put("hote", JsonPrimitive(s.hote)); put("port", JsonPrimitive(s.port))
                }
            })
        }),
    )).toString()

    companion object {
        const val DUREE_MIN = 5
        const val DUREE_MAX = 60
        const val PERSO_MAX = 10
        const val NOM_MAX = 24

        /**
         * Serveurs connus, repris de la liste d’openRemoteTRX (données seulement, vérifiées le 2026-10-27 ; ve7cc retiré le 2026-12-01, nom qui ne se résout plus). Ordre =
         * priorité dans le groupe.
         */
        val CONNUS = listOf(
            ServeurCluster("on0dxk", "ON0DXK", TypeServeur.TELNET, Famille.OM, "on0dxk.dyndns.org", 8000),
            ServeurCluster("dxspider-uk", "DXSpider UK", TypeServeur.TELNET, Famille.OM, "dxspider.co.uk", 7300),
            ServeurCluster("db0sue", "DB0SUE", TypeServeur.TELNET, Famille.OM, "db0sue.de", 8000),
            ServeurCluster("hamserve", "HamServe", TypeServeur.TELNET, Famille.OM, "dxc.hamserve.uk", 7300),
            ServeurCluster("w3lpl", "W3LPL", TypeServeur.TELNET, Famille.OM, "dxc.w3lpl.net", 7373),
            ServeurCluster("nc7j", "NC7J", TypeServeur.TELNET, Famille.OM, "dxc.nc7j.com", 7373),
            ServeurCluster("rbn", "RBN (CW)", TypeServeur.RBN, Famille.OM, "telnet.reversebeacon.net", 7000),
            ServeurCluster("clusterdx", "clusterdx.org (CB)", TypeServeur.WEB, Famille.CB, url = PageCibistes.URL),
        )

        /** Réglages gardés -> réglages ; illisible = réglages par défaut. Un serveur connu ajouté plus tard est actif. */
        fun deJson(texte: String?): ReglagesCluster {
            if (texte.isNullOrBlank()) return ReglagesCluster()
            val o = runCatching { Json.parseToJsonElement(texte).jsonObject }.getOrNull() ?: return ReglagesCluster()
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            fun liste(k: String, permis: Collection<String>?) = runCatching {
                o[k]!!.jsonArray.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter { permis == null || it in permis }.toSet()
            }.getOrNull()
            val lus = runCatching { o["serveurs"]!!.jsonArray.mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())
            val etat = lus.mapNotNull { j -> (j["id"] as? JsonPrimitive)?.contentOrNull?.let { it to ((j["actif"] as? JsonPrimitive)?.booleanOrNull ?: true) } }.toMap()
            val connus = CONNUS.map { it.copy(actif = etat[it.id] ?: true) }
            val perso = lus.mapNotNull { j ->
                val id = (j["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                if (!id.startsWith("perso-")) return@mapNotNull null
                val hote = (j["hote"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val port = (j["port"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                if (problemeServeur(hote, port) != null) return@mapNotNull null
                ServeurCluster(
                    id, ((j["nom"] as? JsonPrimitive)?.contentOrNull ?: hote).take(NOM_MAX), TypeServeur.TELNET,
                    if ((j["famille"] as? JsonPrimitive)?.contentOrNull == "CB") Famille.CB else Famille.OM,
                    hote, port, actif = etat[id] ?: true, perso = true,
                )
            }.take(PERSO_MAX)
            return ReglagesCluster(
                actif = (o["actif"] as? JsonPrimitive)?.booleanOrNull ?: true,
                indicatifOm = s("om").orEmpty().take(TexteCluster.INDICATIF_PERSO_MAX),
                indicatifCb = s("cb").orEmpty().take(TexteCluster.INDICATIF_PERSO_MAX),
                serveurs = connus + perso,
                modes = liste("modes", PlanCluster.MODES) ?: PlanCluster.MODES_DEFAUT,
                bandes = liste("bandes", PlanCluster.BANDES.map { it.first }) ?: emptySet(),
                continents = liste("continents", PlanCluster.CONTINENTS) ?: emptySet(),
                dureeMin = ((o["duree"] as? JsonPrimitive)?.intOrNull ?: 15).coerceIn(DUREE_MIN, DUREE_MAX),
            )
        }

        private val HOTE = Regex("[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?")

        /** Problème d'un serveur ajouté (clé `lan.cluster.serveur_<problème>`), null s'il est acceptable. */
        fun problemeServeur(hote: String, port: Int): String? = when {
            !HOTE.matches(hote.trim()) -> "adresse"
            port !in 1..65535 -> "port"
            else -> null
        }
    }
}
