// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

import com.rfdiy.openremotetrxlan.logic.Tr

/** Résultat du test d'un serveur : pastille (« green », « orange », « red »), texte, heure murale du test (ms). */
data class TestServeur(val pastille: String, val texte: String, val aMs: Long)

/**
 * Vérification des serveurs de secours (Réglages > Cluster DX, demande de l'utilisateur du 2026-12-01) : chaque
 * serveur coché et pas en service est testé EN PARALLÈLE, [dureeMs] au plus : connexion, indicatif, réception des
 * spots, puis déconnexion. Vert = des spots reçus (le texte dit combien passent les filtres) ; orange = connecté,
 * aucun spot ; rouge = injoignable, indicatif refusé ou manquant. La page des cibistes est relue une fois.
 */
class VerificationCluster(
    private val reseau: ReseauCluster = ReseauCluster.Reel,
    private val horloge: () -> Long = { System.nanoTime() / 1_000_000 },
    private val murale: () -> Long = System::currentTimeMillis,
    private val dureeMs: Long = 20_000,
) {
    /** Teste [serveurs] avec [reglages] (indicatifs, filtres) ; [surFini] à chaque serveur terminé. Bloquant. */
    fun verifier(
        reglages: ReglagesCluster, serveurs: List<ServeurCluster>, cty: Cty = Cty.VIDE,
        surFini: (id: String, TestServeur) -> Unit = { _, _ -> },
    ): Map<String, TestServeur> {
        val resultats = java.util.concurrent.ConcurrentHashMap<String, TestServeur>()
        val fils = serveurs.map { s ->
            Thread({
                val r = runCatching { tester(reglages, s, cty) }.getOrElse { TestServeur("red", Tr.t("lan.cluster.fin_injoignable"), murale()) }
                resultats[s.id] = r
                surFini(s.id, r)
            }, "cluster-test-${s.id}").apply { isDaemon = true; start() }
        }
        fils.forEach { it.join(dureeMs + 20_000) }
        return serveurs.mapNotNull { s -> resultats[s.id]?.let { s.id to it } }.toMap()
    }

    private fun fini(couleur: String, texte: String) = TestServeur(couleur, texte, murale())

    private fun bilan(recus: Int, carnet: CarnetCluster): String {
        val sec = dureeMs / 1000
        val affichables = carnet.tous().size
        return Tr.t("lan.cluster.test_spots", "n" to recus, "s" to sec, "a" to affichables)
    }

    private fun tester(r: ReglagesCluster, s: ServeurCluster, cty: Cty): TestServeur {
        val carnet = CarnetCluster(r, cty)
        if (s.type == TypeServeur.WEB) {
            val (html, date) = try { reseau.telecharger(s.url) } catch (e: Exception) { return fini("red", Tr.t("lan.cluster.fin_injoignable")) }
            val (spots, _) = try { PageCibistes.lire(html, date ?: murale()) } catch (e: FormatPageException) { return fini("red", Tr.t("lan.cluster.fin_format")) }
            val t = murale()
            spots.forEach { carnet.ajouter(it.brut, "cb", t, it.ageS) }
            val frais = carnet.tous().size
            return if (frais > 0) fini("green", Tr.t("lan.cluster.test_page", "a" to frais))
            else fini("orange", Tr.t("lan.cluster.test_page_vide"))
        }
        val indicatif = r.indicatif(if (s.type == TypeServeur.RBN) Famille.OM else s.famille)
        if (TexteCluster.problemeIndicatif(indicatif) != null) return fini("red", Tr.t("lan.cluster.fin_sans_indicatif"))
        val c = try {
            reseau.ouvrir(s.hote, s.port, 10_000)
        } catch (e: Exception) {
            return fini("red", Tr.t("lan.cluster.fin_injoignable"))
        }
        val debut = horloge()
        var recus = 0
        val res = try {
            SessionTelnet(indicatif, horloge).executer(c.entree, c.sortie, { horloge() - debut >= dureeMs },
                surLigne = { l -> LigneDx.lire(l)?.let { recus++; carnet.ajouter(it, if (s.type == TypeServeur.RBN || it.automatique) "rbn" else "cluster", murale()) } },
                surIdentifie = {})
        } finally {
            c.fermer()
        }
        return when {
            res.fin.fatale -> fini("red", Tr.t("lan.cluster.fin_" + res.fin.name.lowercase()))
            recus > 0 -> fini("green", bilan(recus, carnet))
            res.identifie -> fini("orange", Tr.t("lan.cluster.test_calme", "s" to dureeMs / 1000))
            res.fin == FinSession.INJOIGNABLE -> fini("red", Tr.t("lan.cluster.fin_injoignable"))
            else -> fini("orange", Tr.t("lan.cluster.test_calme", "s" to dureeMs / 1000))
        }
    }
}
