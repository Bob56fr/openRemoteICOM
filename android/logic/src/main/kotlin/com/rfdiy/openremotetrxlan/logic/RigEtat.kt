// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.protocol.Beeps
import com.rfdiy.openremotetrxlan.protocol.BreizhEvent
import com.rfdiy.openremotetrxlan.protocol.RigNotice
import com.rfdiy.openremotetrxlan.protocol.FreedvEvent
import com.rfdiy.openremotetrxlan.protocol.Bye
import com.rfdiy.openremotetrxlan.protocol.Command
import com.rfdiy.openremotetrxlan.protocol.ErrorMessage
import com.rfdiy.openremotetrxlan.protocol.Hello
import com.rfdiy.openremotetrxlan.protocol.Memory
import com.rfdiy.openremotetrxlan.protocol.Memories
import com.rfdiy.openremotetrxlan.protocol.ModuleMessage
import com.rfdiy.openremotetrxlan.protocol.NetEvent
import com.rfdiy.openremotetrxlan.protocol.NetPing
import com.rfdiy.openremotetrxlan.protocol.NetPong
import com.rfdiy.openremotetrxlan.protocol.PowerProgress
import com.rfdiy.openremotetrxlan.protocol.Protocol
import com.rfdiy.openremotetrxlan.protocol.ProtocolException
import com.rfdiy.openremotetrxlan.protocol.Result
import com.rfdiy.openremotetrxlan.protocol.Selcall
import com.rfdiy.openremotetrxlan.protocol.ServerMessages
import com.rfdiy.openremotetrxlan.protocol.State
import com.rfdiy.openremotetrxlan.protocol.SwrMessage
import com.rfdiy.openremotetrxlan.protocol.WolDevice
import com.rfdiy.openremotetrxlan.protocol.WolDevices
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

enum class LinkStatus { DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING }

/** Sons de liaison (mêmes notes que la page) : perdue, rétablie, perdue pour de bon. */
enum class LinkAlert { LOST, RESTORED, FAILED, SELCALL_CALL,
    /** Breizh Audio Box perdu pendant MON émission : repli en direct (bip court du téléphone, jamais de la station). */
    BREIZH_FALLBACK,
    /** TOS élevé pendant MON émission (rig_notice swr_high) : bip triple ; la station ne coupe pas. */
    SWR_HIGH }

enum class LogLevel { INFO, WARN, BAD }

data class LogLine(val atMs: Long, val text: String, val level: LogLevel)

data class ReconnectInfo(val remainingS: Int, val attempts: Int, val windowS: Int, val lastError: String)

/** Ce que l'écran, la notification et (plus tard) la voiture affichent. Une seule source : RigSession. */
data class RigState(
    val status: LinkStatus = LinkStatus.DISCONNECTED,
    val hello: Hello? = null,
    val state: State? = null,
    val ptt: PttView? = null,
    val armed: Boolean = false,
    /** Faux si la station parle une autre version du protocole : réception et STOP seulement. */
    val protocolOk: Boolean = true,
    val reconnect: ReconnectInfo? = null,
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
    /** SELCALL de la station (null : station sans SELCALL). */
    val selcall: SelcallStatus? = null,
    /** Compte VISITEUR (hello.role) : réception seule, commandes inertes. */
    val listener: Boolean = false,
    /** Visiteurs connectés, attente de l'opérateur, surcharge (state.presence) ; null = rien de la station. */
    val presence: PresenceUi? = null,
    /** Bips de fin d'émission de la station (null : station sans bips). */
    val beeps: BeepSettings? = null,
    /** Santé de la machine de la station (state.host) : petit bargraph ; null = visiteur ou station plus ancienne. */
    val host: HostHealth? = null,
    /** Synthèse du matériel (host_info) : null = pas demandée ou en cours ; vide = indisponible. */
    val hostSections: List<HostSection>? = null,
    /** Profils d'égaliseur du compte rangés sur la station ; null = station sans cette fonction (ou visiteur). */
    val voiceProfiles: List<VoiceProfile>? = null,
    /** Mesure de TOS : progression de MA mesure (messages « swr »), plan de la station, derniers choix, dernière mesure. */
    val swr: SwrProgress? = null,
    val swrPlan: SwrPlanView? = null,
    val swrChoices: Pair<Double, Int>? = null,
    val swrLast: SwrResult? = null,
    /** Équipements à réveiller (Wake-on-LAN, étape 428) : null = station sans cette fonction ou visiteur. */
    val wol: List<WolDevice>? = null,
    /** Résultat du dernier réveil demandé à la station (`wolNoticeBad` = refus). */
    val wolNotice: String = "",
    val wolNoticeBad: Boolean = false,
    /** État de chaque équipement sondé par la station (`wol_probe`) : MAC -> on / off / unknown ; null = pas encore. */
    val wolStates: Map<String, String>? = null,
    /** Arrêt du PC de la station (étape 429) : annoncé à CE compte (administrateur), résultat de la demande. */
    val hostShutdownOffered: Boolean = false,
    val hostShutdownNotice: String = "",
    val hostShutdownBad: Boolean = false,
    /** Breizh Audio Box (state.breizh) : null = station sans Breizh, ou visiteur. */
    val breizh: BreizhView? = null,
    /** Journal de la liaison avec Breizh (relu à la connexion, complété par breizh_event), le plus ancien en tête. */
    val breizhEvents: List<BreizhEntry> = emptyList(),
    /** Sonde réseau : la liaison de CE téléphone (state.net) ; null = station sans sonde. */
    val net: NetUi.View? = null,
    /** Statistiques de la sonde (net_stats) ; null = pas demandées ; `netStatus` = texte d'état (lecture, refus, export). */
    val netStats: NetUi.Stats? = null,
    val netStatus: String = "",
    /** Présence de groupe « Amis » (fonction « friends », opérateurs) ; null = pas offerte par la station. */
    val friends: FriendsState? = null,
    /** Monitoring inter-stations (fonction « monitoring », opérateurs) ; null = pas offert par la station. */
    val monitoring: MonitoringState? = null,
    /** Diffusion en direct (fonction « diffusion », opérateurs) ; null = pas offerte par la station, ou visiteur. */
    val diffusion: DiffusionState? = null,
    /** FreeDV RADE V1 en réception (state.freedv, TOUS les comptes) ; null = station sans FreeDV. */
    val freedv: FreeDvView? = null,
    /** Dernier refus du mode FreeDV (montré dans sa fenêtre, là où l'on a cliqué) ; vide sinon. */
    val freedvNotice: String = "",
    /** Activité FreeDV par fréquence (module « freedv_activity », TOUS les comptes) ; null = aucun message reçu. */
    val freedvActivity: FreeDvActivityView? = null,
    /** Dernier refus d'un QSY de la liste d'activité (montré dans la fenêtre FreeDV) ; vide sinon. */
    val freedvActivityNotice: String = "",
    /** Dernier avis de la station sur le poste (VOX coupé, coupleur, TOS élevé) : bandeau fermé d'un toucher ; vide sinon. */
    val rigNotice: String = "",
    /** L'avis est grave (VOX impossible à couper ou illisible, TOS élevé) : bandeau rouge, sinon orange. */
    val rigNoticeBad: Boolean = false,
    /** TOT du poste lu sur OFF à la connexion (rig_notice « rig_tot_off », station 0.245.0+) : fenêtre « J'ai compris » /
     *  « Quitter » en attente ; jamais montrée en mode conduite (elle attend l'écran du téléphone). */
    val rigTotOff: Boolean = false,
    /** Allumage et extinction du poste (fonction « power », lot P3) : fenêtre « Allumage du TRX » (null = rien à
     *  montrer), bandeau « POSTE ÉTEINT » (null = poste allumé ou inconnu), choix de STOP maintenu 3 s, dernier refus
     *  de l'arrêt (montré dans sa fenêtre), titre d'Android Auto (null = titre habituel). */
    val powerDialog: PowerDialogView? = null,
    val powerBanner: PowerBanner? = null,
    val stopHold: StopHoldChoices = StopHoldChoices(false, ""),
    val powerOffNotice: String = "",
    val powerCarTitle: String? = null,
    /** Manipulation CW (étape 413) : état montré par l'onglet CW ; `offered` faux = onglet absent. */
    val cw: CwUi = CwUi(),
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
    /** Raisons pour lesquelles une émission serait refusée maintenant (affichage). */
    val refus: List<Refus> = emptyList(),
) {
    /** Station connectée qui connaît `set_lang` (0.243.0+) : un changement de langue lui est annoncé aussitôt. */
    val stationSetsLang: Boolean get() = status == LinkStatus.CONNECTED && hello?.offers("set_lang") == true
}

/**
 * Présence de groupe telle que reçue : `data` = vue de la station (action « view »), lue à `atWallMs` (heure du
 * téléphone) ; l'interface la met en forme avec [Friends.view]. `back` : un point de retour est retenu (« Retour »).
 */
data class FriendsState(
    val data: JsonObject? = null,
    val atWallMs: Long = 0,
    val back: Boolean = false,
    /** Statistiques de l'administrateur : (groupe, statistiques), après « stats ». */
    val stats: Pair<String, JsonObject>? = null,
    /** Invitation créée : (groupe, lien), à montrer ou partager une seule fois. */
    val invite: Pair<String, String>? = null,
    /** Dernier message pour l'opérateur (refus, adhésion envoyée…) ; vide = rien. */
    val notice: String = "",
)

/**
 * Monitoring inter-stations tel que reçu : `data` = vue du module (action « view ») ; `code` = code d'invitation à
 * dicter (après « invite ») ; `joined` = liaison demandée avec un code (empreinte à comparer) ; `events` = (station,
 * derniers événements reçus) ; `notice` = dernier refus ou message pour l'opérateur.
 */
data class MonitoringState(
    val data: JsonObject? = null,
    val code: String? = null,
    val joined: JsonObject? = null,
    val events: Pair<String, List<JsonObject>>? = null,
    val notice: String = "",
)

/** Profil d'égaliseur de l'opérateur, rangé sur la station (étape 102) ; `settings` revalidé à l'application. */
data class VoiceProfile(val name: String, val settings: JsonObject) {
    /** Réglages du profil, revalidés comme un fichier importé. */
    fun voiceSettings(): VoiceSettings = VoiceEq.validate(settings)
}

/**
 * Ce que la session demande à la couche Android (WebRTC). Appelé sur le fil de la session uniquement.
 * `close()` ferme la liaison SANS rappeler `onLinkClosed`.
 */
interface SessionLink {
    fun startAttempt()
    fun send(text: String): Boolean
    fun setMicOpen(open: Boolean)
    /** Paquet du canal « cw » (non ordonné, sans renvoi) ; faux si le canal n'est pas ouvert (Lite : jamais). */
    fun sendCw(text: String): Boolean = false
    fun close()
    fun alert(kind: LinkAlert)
}

