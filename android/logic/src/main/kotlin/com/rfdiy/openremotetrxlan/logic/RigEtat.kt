// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.protocol.Hello
import com.rfdiy.openremotetrxlan.protocol.Memory
import com.rfdiy.openremotetrxlan.protocol.State
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

enum class LinkStatus { DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING }

/** Sons de liaison (mêmes notes que la page) : perdue, rétablie, perdue pour de bon. */
enum class LinkAlert { LOST, RESTORED, FAILED,
    /** TOS élevé pendant MON émission (rig_notice swr_high) : bip triple ; la station ne coupe pas. */
    SWR_HIGH }

enum class LogLevel { INFO, WARN, BAD }

data class LogLine(val atMs: Long, val text: String, val level: LogLevel)

/** Ce que l'écran, la notification et (plus tard) la voiture affichent. Une seule source : RigSession. */
data class RigState(
    val status: LinkStatus = LinkStatus.DISCONNECTED,
    val hello: Hello? = null,
    val state: State? = null,
    val ptt: PttView? = null,
    val armed: Boolean = false,
    val rttMs: Int? = null,
    val log: List<LogLine> = emptyList(),
    /** Mémoires partagées de la station, favorites d'abord. */
    val memories: List<Memory> = emptyList(),
    /** Dernière fréquence et dernier mode par bande (gardés sur le téléphone). */
    val bandSpots: Map<String, BandSpot> = emptyMap(),
    /** Spots du Cluster DX reçus (vue du spectre ouverte), triés par fréquence. */
    val spots: List<Spot> = emptyList(),
    /** Santé des sources du Cluster DX (« green », « orange », « red », « off »), null = module muet. */
    val clusterHealth: String? = null,
    /** Dernier état des flux du Cluster DX (`cluster_status`) et son heure de réception (ms, horloge murale). */
    val clusterStatus: JsonObject? = null,
    val clusterStatusAtMs: Long = 0,
    /** 30 derniers spots toutes bandes (message « recent » du cluster, vue du spectre ou liste ouverte), le plus récent en tête. */
    val recentSpots: List<Spot> = emptyList(),
    /** État de chaque serveur coché du Cluster DX (Réglages > Cluster DX), par identifiant. */
    val clusterServeurs: Map<String, com.rfdiy.openremotetrxlan.logic.cluster.EtatServeurCluster> = emptyMap(),
    /** Dernier avis de la station sur le poste (VOX coupé, coupleur, TOS élevé) : bandeau fermé d'un toucher ; vide sinon. */
    val rigNotice: String = "",
    /** L'avis est grave (VOX impossible à couper ou illisible, TOS élevé) : bandeau rouge, sinon orange. */
    val rigNoticeBad: Boolean = false,
    /** Réglages du poste à corriger (CAHIER-DES-CHARGES.md § 7) ; vide = conformes, ou fenêtre fermée. */
    val reglages: List<Ecart> = emptyList(),
    /** Qualité de la liaison avec le poste (pastille de l'en-tête) ; null hors connexion. */
    val liaison: VueLiaison? = null,
    /** Niveau de modulation LAN relu sur le poste (0 à 255) et AF SQL du son LAN (lot L5 ter) ; null = pas lu. */
    val niveauLan: Int? = null,
    val afSqlLan: Boolean? = null,
    /** Alerte TOS (2026-12-01) : null = rien ; sinon le niveau et le TOS le plus haut vu. */
    val alerteTos: AlerteTos? = null,
    /** Coupleur désactivé pendant la dernière émission : grand message à valider (null = rien). */
    val alerteTuner: Boolean = false,
    /** Rediffusion du son reçu (onglet Audio). */
    val rediffusion: VueRediffusion = VueRediffusion(),
    /** Raisons pour lesquelles une émission serait refusée maintenant (affichage). */
    val refus: List<Refus> = emptyList(),
) {
    /** Station connectée qui connaît `set_lang` (0.243.0+) : un changement de langue lui est annoncé aussitôt. */
    val stationSetsLang: Boolean get() = status == LinkStatus.CONNECTED && hello?.offers("set_lang") == true
}
