// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

import com.rfdiy.openremotetrxlan.logic.Spot
import com.rfdiy.openremotetrxlan.logic.Spots
import com.rfdiy.openremotetrxlan.logic.Tr
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * État d'un serveur pour Réglages > Cluster DX : pastille (« green », « orange », « red », « grey »), en service
 * (connecté, ou en cours de connexion) ou en secours, texte d'état.
 */
data class EtatServeurCluster(val pastille: String, val enService: Boolean, val texte: String)

/** Ce que les écrans montrent du Cluster DX (RigState : spots, clusterHealth, clusterStatus, recentSpots, clusterServeurs). */
data class VueCluster(
    val spots: List<Spot>, val sante: String?, val etat: JsonObject?, val etatMs: Long, val recents: List<Spot>,
    /** Par identifiant de serveur (ServeurCluster.id) : serveurs cochés seulement. */
    val serveurs: Map<String, EtatServeurCluster> = emptyMap(),
) {
    companion object { val VIDE = VueCluster(emptyList(), null, null, 0, emptyList()) }
}

/** Une connexion TCP ouverte ; [fermer] débloque une lecture en cours. */
class Connexion(val entree: InputStream, val sortie: OutputStream, val fermer: () -> Unit)

/** Accès au réseau du moteur (remplacé par des faux dans les essais). */
interface ReseauCluster {
    /** Connexion TCP ; lecture avec délai court (SocketTimeoutException au bout d'une seconde sans donnée). */
    fun ouvrir(hote: String, port: Int, delaiMs: Int): Connexion
    /** Page HTTPS (texte, heure du serveur en ms si connue) ; exception si échec ou réponse trop grosse. */
    fun telecharger(url: String): Pair<String, Long?>

    /** Réseau réel (java.net). */
    object Reel : ReseauCluster {
        override fun ouvrir(hote: String, port: Int, delaiMs: Int): Connexion {
            val s = Socket()
            try {
                s.connect(InetSocketAddress(hote, port), delaiMs)
                s.soTimeout = 1000
            } catch (e: Exception) {
                runCatching { s.close() }
                throw e
            }
            return Connexion(s.getInputStream(), s.getOutputStream()) { runCatching { s.close() } }
        }

        override fun telecharger(url: String): Pair<String, Long?> {
            require(url.startsWith("https://")) { "adresse non HTTPS" }
            val c = java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection
            try {
                c.connectTimeout = 15_000; c.readTimeout = 20_000
                c.setRequestProperty("User-Agent", PageCibistes.AGENT)
                if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
                val octets = c.inputStream.use { TexteCluster.lireBorne(it, PageCibistes.OCTETS_MAX) }
                if (octets.size > PageCibistes.OCTETS_MAX) throw FormatPageException("page trop grosse")
                return String(octets, Charsets.UTF_8) to c.getHeaderFieldDate("Date", 0L).takeIf { it > 0 }
            } finally {
                c.disconnect()
            }
        }
    }
}

/**
 * Moteur du Cluster DX, sans station : le TÉLÉPHONE se connecte aux serveurs, seulement pendant la liaison avec le
 * poste. Un fil par flux :
 * - serveurs telnet radioamateurs (un groupe), puis serveurs telnet cibistes (un autre groupe) : un seul connecté à
 *   la fois, dans l'ordre de la liste ; 3 échecs de suite = serveur suivant ;
 * - RBN à part, seulement si la télégraphie est affichée ;
 * - page des cibistes relevée toutes les 60 s.
 *
 * Délais de reconnexion : 10 s, 30 s, 1 min, 2 min, puis 5 min. Indicatif refusé : le serveur n'est plus réessayé
 * avant la prochaine connexion au poste. Une session est « bonne » si elle a reçu un spot ou tenu 60 s.
 *
 * [surVue] est appelé depuis le fil du moteur (au plus une fois par seconde, et au moins toutes les 5 s).
 */
class MoteurCluster(
    reglages: ReglagesCluster,
    private val reseau: ReseauCluster = ReseauCluster.Reel,
    private val horloge: () -> Long = { System.nanoTime() / 1_000_000 },
    private val murale: () -> Long = System::currentTimeMillis,
    private val delais: List<Long> = listOf(10_000, 30_000, 60_000, 120_000, 300_000),
    private val releveMs: Long = PageCibistes.RELEVE_MS,
    private val bonneSessionMs: Long = 60_000,
    private val sessionTelnet: (String) -> SessionTelnet = { SessionTelnet(it, horloge) },
    private val surVue: (VueCluster) -> Unit,
) {
    private enum class Etat { ATTENTE, CONNECTE, RESERVE, ECHEC }

    private class Source(val serveur: ServeurCluster) {
        @Volatile var etat = Etat.RESERVE
        @Volatile var reessaiA: Long? = null
        @Volatile var code = ""
        val recus = ArrayDeque<Long>()
        @Volatile var dernierSpot: Long? = null
    }

    private val verrou = java.lang.Object()
    @Volatile private var reglages = reglages
    private val carnet = CarnetCluster(reglages)
    private var sources = listOf<Source>()
    private var fils = listOf<Thread>()
    private val connexions = mutableSetOf<Connexion>()
    @Volatile private var generation = 0
    @Volatile private var arrete = true
    private var change = true
    private var dernierePublication = 0L
    private var cadence: Thread? = null

    fun demarrer() {
        synchronized(verrou) {
            if (!arrete) return
            arrete = false
            lancerFlux()
            cadence = Thread({ cadencer() }, "cluster-vue").apply { isDaemon = true; start() }
        }
    }

    /** Arrêt : connexions fermées, plus aucune vue publiée. */
    fun arreter() {
        synchronized(verrou) {
            arrete = true
            generation++
            couper()
            cadence?.interrupt()
            cadence = null
            verrou.notifyAll()
        }
    }

    /** Nouveaux réglages : filtres aussitôt ; serveurs ou indicatifs changés = connexions refaites. */
    fun regler(r: ReglagesCluster): Unit = synchronized(verrou) {
        val avant = reglages
        reglages = r
        carnet.regler(r)
        change = true
        if (!arrete && (avant.actif != r.actif || avant.indicatifOm != r.indicatifOm || avant.indicatifCb != r.indicatifCb ||
                avant.serveurs != r.serveurs || avant.rbnUtile != r.rbnUtile || avant.cbAffiche != r.cbAffiche)) {
            generation++
            couper()
            if (!r.actif) carnet.vider()
            lancerFlux()
        }
        verrou.notifyAll()
    }

    /** Table des pays (cty.dat) : pour les spots à venir. */
    fun table(cty: Cty) = synchronized(verrou) { carnet.table(cty) }

    private fun couper() {
        connexions.forEach { it.fermer() }
        connexions.clear()
        fils.forEach { it.interrupt() }
        fils = emptyList()
        sources = emptyList()
    }

    private fun lancerFlux() {
        val r = reglages
        if (!r.actif) return
        val gen = generation
        val actifs = r.serveurs.filter { r.utilisable(it) }
        sources = actifs.map { Source(it) }
        val parId = sources.associateBy { it.serveur.id }
        val nouveaux = mutableListOf<Thread>()
        fun fil(nom: String, bloc: () -> Unit) {
            nouveaux += Thread({ runCatching(bloc) }, "cluster-$nom").apply { isDaemon = true }
        }
        for (famille in Famille.entries) {
            val groupe = actifs.filter { it.type == TypeServeur.TELNET && it.famille == famille }.map { parId.getValue(it.id) }
            if (groupe.isEmpty()) continue
            if (TexteCluster.problemeIndicatif(r.indicatif(famille)) != null) {
                groupe.forEach { it.etat = Etat.ECHEC; it.code = Tr.t("lan.cluster.fin_sans_indicatif") }
                continue
            }
            fil(famille.name) { groupe(gen, groupe, r.indicatif(famille), if (famille == Famille.CB) "cb" else "cluster") }
        }
        for (s in actifs.filter { it.type == TypeServeur.RBN }.map { parId.getValue(it.id) }) {
            if (TexteCluster.problemeIndicatif(r.indicatif(Famille.OM)) != null) {
                s.etat = Etat.ECHEC; s.code = Tr.t("lan.cluster.fin_sans_indicatif"); continue
            }
            fil(s.serveur.id) { groupe(gen, listOf(s), r.indicatif(Famille.OM), "rbn") }
        }
        for (s in actifs.filter { it.type == TypeServeur.WEB }.map { parId.getValue(it.id) }) fil(s.serveur.id) { page(gen, s) }
        fils = nouveaux
        nouveaux.forEach { it.start() }
        change = true
    }

    private fun vivant(gen: Int) = !arrete && gen == generation

    /** Attend [ms] ou l'arrêt. */
    private fun attendre(gen: Int, ms: Long) {
        val fin = horloge() + ms
        synchronized(verrou) {
            while (vivant(gen)) {
                val reste = fin - horloge()
                if (reste <= 0) return
                try { verrou.wait(minOf(reste, 1000)) } catch (e: InterruptedException) { return }
            }
        }
    }

    private fun marquer(s: Source, e: Etat, reessaiA: Long? = null, code: String? = null) {
        synchronized(verrou) {
            s.etat = e; s.reessaiA = reessaiA
            if (code != null) s.code = code
            change = true
        }
    }

    private fun spot(s: Source, b: SpotBrut, sorte: String, ageS: Double = 0.0) {
        synchronized(verrou) {
            val t = horloge()
            val arrive = t - (ageS * 1000).toLong()
            s.recus.addLast(arrive)
            while (s.recus.size > 2000) s.recus.removeFirst()
            s.dernierSpot = maxOf(s.dernierSpot ?: arrive, arrive)
            if (carnet.ajouter(b, if (b.automatique) "rbn" else sorte, murale(), ageS)) change = true
        }
    }

    private fun groupe(gen: Int, membres: List<Source>, indicatif: String, sorte: String) {
        val vivants = membres.toMutableList()
        var idx = 0; var echecs = 0; var pas = 0
        while (vivant(gen) && vivants.isNotEmpty()) {
            val s = vivants[idx % vivants.size]
            marquer(s, Etat.ATTENTE)
            val res = session(gen, s, indicatif, sorte)
            if (!vivant(gen)) break
            if (res.fin.fatale) {
                marquer(s, Etat.ECHEC, code = Tr.t("lan.cluster.fin_" + res.fin.name.lowercase()))
                vivants.remove(s)
                echecs = 0; pas = 0
                continue
            }
            if (res.identifie && (res.spots > 0 || res.dureeMs >= bonneSessionMs)) { echecs = 0; pas = 0 } else echecs++
            if (echecs >= 3 && vivants.size > 1) {
                marquer(s, Etat.RESERVE, code = Tr.t("lan.cluster.fin_" + res.fin.name.lowercase()))
                idx = (idx + 1) % vivants.size; echecs = 0; pas = 0
            }
            val delai = delais[minOf(pas, delais.size - 1)]
            pas++
            val suivant = vivants[idx % vivants.size]
            if (suivant !== s && s.etat != Etat.RESERVE) marquer(s, Etat.RESERVE)
            marquer(suivant, Etat.ATTENTE, reessaiA = horloge() + delai,
                code = if (suivant === s) Tr.t("lan.cluster.fin_" + res.fin.name.lowercase()) else null)
            attendre(gen, delai)
        }
    }

    private fun session(gen: Int, s: Source, indicatif: String, sorte: String): ResultatSession {
        val debut = horloge()
        val c = try {
            reseau.ouvrir(s.serveur.hote, s.serveur.port, 15_000)
        } catch (e: Exception) {
            return ResultatSession(FinSession.INJOIGNABLE, false, 0, horloge() - debut, e.javaClass.simpleName)
        }
        synchronized(verrou) {
            if (!vivant(gen)) { c.fermer(); return ResultatSession(FinSession.ARRET, false, 0, 0) }
            connexions += c
        }
        try {
            return sessionTelnet(indicatif).executer(c.entree, c.sortie, { !vivant(gen) },
                surLigne = { l -> LigneDx.lire(l)?.let { spot(s, it, sorte) } },
                surIdentifie = { marquer(s, Etat.CONNECTE, code = "") })
        } finally {
            c.fermer()
            synchronized(verrou) { connexions -= c }
        }
    }

    private fun page(gen: Int, s: Source) {
        var dernierId = -1L
        var pas = 0
        marquer(s, Etat.ATTENTE)
        while (vivant(gen)) {
            val lu = try {
                val (html, date) = reseau.telecharger(s.serveur.url)
                PageCibistes.lire(html, date ?: murale())
            } catch (e: Exception) {
                val delai = delais[minOf(pas, delais.size - 1)]
                pas++
                val code = if (e is FormatPageException) Tr.t("lan.cluster.fin_format") else Tr.t("lan.cluster.fin_injoignable")
                marquer(s, Etat.ATTENTE, reessaiA = horloge() + delai, code = code)
                attendre(gen, delai)
                continue
            }
            if (!vivant(gen)) return
            pas = 0
            marquer(s, Etat.CONNECTE, code = "")
            val nouveaux = lu.first.filter { it.id > dernierId }.sortedBy { it.id }
            lu.first.maxOfOrNull { it.id }?.let { dernierId = maxOf(dernierId, it) }
            for (w in nouveaux) spot(s, w.brut, "cb", w.ageS)
            attendre(gen, releveMs)
        }
    }

    // ------------------------------------------------------------------ vue

    private fun cadencer() {
        while (!arrete) {
            val v = synchronized(verrou) {
                val t = horloge()
                if (carnet.expirer(murale())) change = true
                if (change || t - dernierePublication >= 5000) { change = false; dernierePublication = t; vue(t) } else null
            }
            if (v != null && !arrete) surVue(v)
            try { Thread.sleep(1000) } catch (e: InterruptedException) { return }
        }
    }

    /** Vue à l'instant (sous le verrou). Publique pour les essais. */
    fun vue(): VueCluster = synchronized(verrou) { vue(horloge()) }

    private fun vue(t: Long): VueCluster {
        val r = reglages
        if (!r.actif) return VueCluster.VIDE
        val tous = carnet.tous()
        val parServeur = LinkedHashMap<String, EtatServeurCluster>()
        val lignes = sources.map { s ->
            while (s.recus.isNotEmpty() && s.recus.first() < t - 600_000) s.recus.removeFirst()
            val verdict = when (s.etat) {
                Etat.CONNECTE -> if (s.recus.isNotEmpty()) "ok" else "calme"
                Etat.RESERVE -> "reserve"
                Etat.ECHEC -> "echec"
                Etat.ATTENTE -> "attente"
            }
            parServeur[s.serveur.id] = etatServeur(s, verdict, t)
            JsonObject(mapOf(
                "name" to JsonPrimitive(s.serveur.nom),
                "type" to JsonPrimitive(s.serveur.type.name.lowercase()),
                "verdict" to JsonPrimitive(verdict),
                "last_10min" to JsonPrimitive(s.recus.size),
                "last_spot_age_s" to (s.dernierSpot?.let { JsonPrimitive((t - it) / 1000.0) } ?: JsonNull),
                "retry_in_s" to (s.reessaiA?.let { JsonPrimitive(maxOf(0L, it - t) / 1000.0) } ?: JsonNull),
                "code" to JsonPrimitive(s.code),
            ))
        }
        // Santé : par flux (groupe radioamateur, groupe cibiste, RBN, page), vert si tous reçoivent, rouge si aucun.
        val flux = sources.groupBy { if (it.serveur.type == TypeServeur.TELNET) "telnet-" + it.serveur.famille else it.serveur.id }
        val bons = flux.values.count { g -> g.any { it.etat == Etat.CONNECTE } }
        val sante = when {
            flux.isEmpty() -> "off"
            bons == flux.size -> "green"
            bons == 0 -> "red"
            else -> "orange"
        }
        val etat = JsonObject(mapOf(
            "health" to JsonPrimitive(sante),
            "sources" to JsonArray(lignes),
            "bands" to JsonObject(carnet.parBande().mapValues { JsonPrimitive(it.value) }),
        ))
        return VueCluster(tous, sante, etat, murale(), Spots.recent(tous), parServeur)
    }

    private fun etatServeur(s: Source, verdict: String, t: Long): EtatServeurCluster {
        val parties = mutableListOf(Tr.t("clusterstatus.verdict_$verdict"))
        when (verdict) {
            "ok", "calme" -> {
                val n = s.recus.size
                parties += if (n >= 10) Tr.t("clusterstatus.rate_per_min", "n" to Math.round(n / 10.0)) else Tr.plural("clusterstatus.rate_10min", n)
                parties += s.dernierSpot?.let { Tr.t("clusterstatus.last_ago", "age" to ClusterStatusAge.court((t - it) / 1000.0)) }
                    ?: Tr.t("clusterstatus.no_spot")
            }
            "attente" -> {
                s.reessaiA?.let { if (it > t) parties += Tr.t("clusterstatus.retry_in", "age" to ClusterStatusAge.court((it - t) / 1000.0)) }
                if (s.code.isNotEmpty()) parties += s.code
            }
            else -> if (s.code.isNotEmpty()) parties += s.code
        }
        val pastille = when (verdict) { "ok" -> "green"; "calme", "attente" -> "orange"; "echec" -> "red"; else -> "grey" }
        return EtatServeurCluster(pastille, verdict != "reserve" && verdict != "echec", parties.joinToString(" · "))
    }
}
