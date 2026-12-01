// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

import java.net.ServerSocket
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class ClusterTest {
    // ------------------------------------------------------------------ lignes « DX de »

    @Test
    fun lignes_des_differents_logiciels() {
        val a = assertNotNull(LigneDx.lire("DX de F5XYZ:     14195.0  K1ABC        59 tnx SSB                     1847Z JN18"))
        assertEquals(14195.0, a.khz); assertEquals("K1ABC", a.dx); assertEquals("F5XYZ", a.de)
        assertEquals("SSB", a.mode); assertEquals("1847", a.heure); assertFalse(a.automatique)
        val b = assertNotNull(LigneDx.lire("DX de DL1ABC-12:14025.0  K1ABC        up 2                           1847Z"))
        assertEquals("DL1ABC", b.de); assertNull(b.mode); assertEquals("up 2", b.commentaire)
        val c = assertNotNull(LigneDx.lire("DX de DK8NE-#:   14025.10 OH2BH        CW    18 dB  25 WPM  CQ        1847Z"))
        assertTrue(c.automatique); assertEquals("CW", c.mode)
        assertEquals("FT8", LigneDx.lire("DX de KM3T-#:    14074.0  JA1XXX       FT8   -12 dB  CQ               1847Z")?.mode)
        assertNull(LigneDx.lire("DX de F5XYZ:     14195.0  K1ABC        59                             2561Z"), "heure fausse")
        assertNull(LigneDx.lire("DX de F5XYZ: beaucoup de texte sans fréquence"))
        assertNull(LigneDx.lire("WWV de W0MU <18>:   SFI=72, A=5, K=1"))
    }

    @Test
    fun plan_de_bande() {
        assertEquals("FT8", PlanCluster.modeProbable(14075.0))
        assertEquals("CW", PlanCluster.modeProbable(14025.0))
        assertEquals("SSB", PlanCluster.modeProbable(14200.0))
        assertEquals("SSB", PlanCluster.modeProbable(27555.0))
        assertEquals("FM", PlanCluster.modeProbable(29600.0))
        assertNull(PlanCluster.modeProbable(9500.0))
        assertEquals("LSB", PlanCluster.modeQsy("SSB", 7100.0))
        assertEquals("USB", PlanCluster.modeQsy("SSB", 27555.0))
        assertEquals("USB", PlanCluster.modeQsy("FREEDV", 14236.0))
        assertNull(PlanCluster.modeQsy("FT8", 14074.0))
    }

    // ------------------------------------------------------------------ pays

    private val ctyEssai = """
        France:                   14:  27:  EU:   46.00:    -2.00:    -1.0:  F:
            F,HW,HX,TM,=F6DXB/YL;
        Canary Islands:           33:  36:  AF:   28.32:    15.85:     0.0:  EA8:
            AM8,AN8,EA8,EB8,EC8,ED8,EE8,EF8,EG8,EH8;
        United States:            05:  08:  NA:   37.53:    91.67:     5.0:  K:
            AA,K,N,W,=KH6XYZ(31)[61]{OC};
    """.trimIndent()

    @Test
    fun pays_d_apres_cty() {
        val cty = Cty.lire(ctyEssai)
        assertEquals(3, cty.entites)
        assertEquals(Pays("France", "EU"), cty.chercher("F4ABC"))
        assertEquals("Canary Islands", cty.chercher("EA8/F4ABC")?.nom)
        assertEquals("Canary Islands", cty.chercher("F4ABC/EA8")?.nom)
        assertEquals("France", cty.chercher("F4ABC/P")?.nom)
        assertEquals("OC", cty.chercher("KH6XYZ")?.continent, "correction d'un indicatif exact")
        assertNull(cty.chercher("F4ABC/MM"), "maritime mobile")
        assertNull(cty.chercher("9Z9ZZ"))
        assertFailsWith<IllegalArgumentException> { Cty.verifier(ctyEssai.toByteArray()) }   // trop peu d'entités
        assertFailsWith<IllegalArgumentException> { Cty.lire("France: 14: 27: EU: 46: -2: -1: F:\n    F,HW") }
    }

    // ------------------------------------------------------------------ page des cibistes

    private fun page(vararg rangees: String) =
        "<html><table class=\"spots\" border=\"1\"><thead><tr><th>ID</th></tr></thead><tbody>" + rangees.joinToString("") + "</tbody></table></html>"

    private fun rangee(id: Long, heure: String, de: String, khz: String, dx: String, c: String) =
        "<tr data-id=\"$id\"><td>$id</td><td class=\"timestamp\">$heure</td><td class=\"spotter\">$de</td>" +
            "<td class=\"freq\">$khz</td><td class=\"dxcall\">$dx</td><td class=\"comment\">$c</td></tr>"

    @Test
    fun page_des_cibistes() {
        // 12:44:51 à Paris le 1er décembre = 11:44:51 UTC ; le serveur dit 11:46:09 UTC
        val maintenant = ZonedDateTime.of(2026, 12, 1, 11, 46, 9, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        val (spots, mauvaises) = PageCibistes.lire(page(
            rangee(3978245, "2026-12-01 12:44:51", "108AT109", "27625", "108AT/S03", "Thanks 73&#039;s &amp; good luck"),
            rangee(3978244, "2026-12-01 12:44:47", "163LR101", "27580", "43TI105", ""),
            rangee(3978243, "pas une date", "3SKD008", "27520", "3AT/SC03", ""),
        ), maintenant)
        assertEquals(2, spots.size); assertEquals(1, mauvaises)
        val s = spots[0]
        assertEquals(3978245, s.id); assertEquals(27625.0, s.brut.khz); assertEquals("108AT/S03", s.brut.dx)
        assertEquals("Thanks 73's & good luck", s.brut.commentaire)
        assertEquals("1144", s.brut.heure, "heure UTC")
        assertEquals(78.0, s.ageS, 0.5)
        // Été : Paris = UTC+2
        val ete = ZonedDateTime.of(2026, 7, 1, 10, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals(60.0, PageCibistes.lire(page(rangee(1, "2026-07-01 11:59:00", "14AT705", "27555", "60AT101", "")), ete).first[0].ageS, 0.5)
        assertFailsWith<FormatPageException> { PageCibistes.lire("<html>Maintenance</html>", maintenant) }
        assertFailsWith<FormatPageException> { PageCibistes.lire(page("<tr data-id=\"9\"><td>?</td></tr>"), maintenant) }
    }

    // ------------------------------------------------------------------ carnet

    private fun brut(khz: Double, dx: String, de: String = "F5XYZ", mode: String? = null) = SpotBrut(khz, dx, de, mode, "", "1200", false)

    @Test
    fun carnet_doublons_numerique_duree_et_filtres() {
        val c = CarnetCluster(ReglagesCluster(modes = emptySet()), Cty.lire(ctyEssai))
        assertFalse(c.ajouter(brut(14075.0, "JA1XX"), "cluster", 0), "FT8 deviné : écarté")
        assertFalse(c.ajouter(brut(14200.0, "JA1XX", mode = "RTTY"), "cluster", 0), "RTTY dit : écarté")
        assertFalse(c.ajouter(brut(144300.0, "G4ABC"), "cluster", 0), "hors du poste")
        assertTrue(c.ajouter(brut(14200.0, "K1ABC", de = "W1AW"), "cluster", 0))
        assertTrue(c.ajouter(brut(14200.5, "K1ABC", de = "DL1AA"), "cluster", 60_000))
        assertEquals(1, c.tous().size, "même indicatif à ±1 kHz : un seul spot")
        val k = c.tous()[0]
        assertEquals(2, k.count); assertEquals(14_200_500L, k.hz); assertEquals(60_000L, k.receivedMs)
        assertEquals("United States", k.country); assertEquals("SSB", k.mode); assertTrue(k.modeGuessed); assertEquals("USB", k.qsyMode)
        assertTrue(c.ajouter(brut(27555.0, "14AT705"), "cb", 0))
        val cb = c.tous().first { it.dx == "14AT705" }
        assertEquals("cb", cb.kind); assertEquals("France", cb.country, "pays d'après la division CB")
        assertEquals(mapOf("20m" to 1, "11m" to 1), c.parBande())
        // Filtres à l'affichage : réversibles
        c.regler(ReglagesCluster(bandes = setOf("11m")))
        assertEquals(listOf("14AT705"), c.tous().map { it.dx })
        c.regler(ReglagesCluster(continents = setOf("EU"), modes = emptySet()))
        assertEquals(listOf("14AT705"), c.tous().map { it.dx }, "K1ABC signalé d'Amérique du Nord ; la CB n'est pas filtrée")
        c.regler(ReglagesCluster(modes = emptySet()))
        assertEquals(2, c.tous().size)
        // Fin de vie : 15 min après la dernière réception
        assertFalse(c.expirer(15 * 60_000L - 1))
        assertTrue(c.expirer(15 * 60_000L + 60_000L))
        assertTrue(c.tous().isEmpty())
        // Page des cibistes : un spot plus vieux que sa durée de vie n'entre pas
        assertFalse(c.ajouter(brut(27555.0, "1AT014"), "cb", 0, ageS = 16 * 60.0))
    }

    // ------------------------------------------------------------------ réglages

    @Test
    fun reglages_par_defaut_et_relus() {
        val d = ReglagesCluster()
        assertTrue(d.serveurs.all { it.actif }, "tous les serveurs actifs par défaut")
        assertEquals(listOf("on0dxk", "dxspider-uk"), d.serveurs.take(2).map { it.id }, "ordre de priorité")
        assertTrue(d.serveurs.any { it.type == TypeServeur.WEB && it.famille == Famille.CB })
        assertFalse(d.rbnUtile, "CW masquée par défaut : RBN inutile")
        val perso = ServeurCluster("perso-1", "Club", TypeServeur.TELNET, Famille.CB, "dxc.exemple.org", 7300, perso = true)
        val r = d.copy(indicatifOm = "F4ABC", indicatifCb = "14AT123", serveurs = d.serveurs.map { if (it.id == "w3lpl") it.copy(actif = false) else it } + perso,
            modes = setOf("SSB", "CW"), bandes = setOf("20m"), continents = setOf("EU"), dureeMin = 30)
        assertEquals(r, ReglagesCluster.deJson(r.versJson()))
        assertEquals(ReglagesCluster(), ReglagesCluster.deJson("pas du json"))
        assertEquals("long", TexteCluster.problemeIndicatif("A".repeat(21)))
        assertEquals("caractere", TexteCluster.problemeIndicatif("F4ABC\r\nSH/DX"), "pas de commande glissée")
        assertNull(TexteCluster.problemeIndicatif("F-80123"))
        assertEquals("adresse", ReglagesCluster.problemeServeur("dxc exemple", 23))
        assertEquals("port", ReglagesCluster.problemeServeur("dxc.exemple.org", 0))
    }

    // ------------------------------------------------------------------ telnet

    @Test
    fun negociations_telnet_retirees_et_lignes_bornees() {
        val d = DecoupeLignes(max = 20)
        val iac = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x01, 0xFF.toByte(), 0xFA.toByte(), 0x18, 0x01, 0xFF.toByte(), 0xF0.toByte())
        assertEquals(listOf("abc"), d.nourrir(iac + "abc\r\n".toByteArray()))
        assertEquals(emptyList(), d.nourrir(("x".repeat(30) + "\n").toByteArray()), "ligne trop longue jetée")
        assertEquals(emptyList(), d.nourrir("login: ".toByteArray()))
        assertEquals("login:", d.enCours())
    }

    /** Faux serveur de cluster : invite, lit l'indicatif, puis répond selon [script]. */
    private class FauxCluster(val script: (indicatif: String, envoyer: (String) -> Unit) -> Unit) : AutoCloseable {
        val serveur = ServerSocket(0)
        val indicatifs = CopyOnWriteArrayList<String>()
        /** Connexions fermées par le client (lecture terminée). */
        val fermees = java.util.concurrent.atomic.AtomicInteger()
        val port get() = serveur.localPort
        private val fil = thread(isDaemon = true) {
            while (!serveur.isClosed) {
                val s = runCatching { serveur.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    s.use {
                        val out = it.getOutputStream()
                        fun envoyer(t: String) { out.write(t.toByteArray()); out.flush() }
                        envoyer("Welcome to the test node, DXSpider\r\nlogin: ")
                        val lecteur = it.getInputStream().bufferedReader()
                        val ligne = lecteur.readLine() ?: return@thread
                        indicatifs += ligne
                        runCatching { script(ligne, ::envoyer) }
                        if (runCatching { lecteur.readLine() }.getOrNull() == null) fermees.incrementAndGet()
                    }
                }
            }
        }
        override fun close() = serveur.close()
    }

    private class ReseauLocal(val page: () -> Pair<String, Long?> = { error("pas de page") }) : ReseauCluster {
        override fun ouvrir(hote: String, port: Int, delaiMs: Int): Connexion = ReseauCluster.Reel.ouvrir("127.0.0.1", port, delaiMs)
        override fun telecharger(url: String) = page()
    }

    private fun attendre(ms: Long = 8000, cond: () -> Boolean): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) { if (cond()) return true; Thread.sleep(50) }
        return cond()
    }

    private fun sources(v: VueCluster) = (v.etat?.get("sources") as JsonArray).map { it as JsonObject }
    private fun JsonObject.txt(k: String) = (this[k] as JsonPrimitive).contentOrNull

    @Test
    fun session_telnet_lecture_seule_et_bascule_sur_le_serveur_suivant() {
        // Premier serveur : refuse l'indicatif ; second : envoie des spots puis reste ouvert.
        FauxCluster { _, envoyer -> envoyer("Sorry, invalid callsign\r\n") }.use { refus ->
            FauxCluster { _, envoyer ->
                envoyer("Hello F4ABC, this is TEST-2\r\n")
                envoyer("DX de F5XYZ:     14195.0  K1ABC        59 tnx                         1847Z JN18\r\n")
                envoyer("DX de KM3T-#:    14074.0  JA1XXX       FT8   -12 dB  CQ               1847Z\r\n")
                Thread.sleep(5000)
            }.use { bon ->
                val vues = CopyOnWriteArrayList<VueCluster>()
                val r = ReglagesCluster(indicatifOm = "F4ABC", serveurs = listOf(
                    ServeurCluster("a", "A", TypeServeur.TELNET, Famille.OM, "127.0.0.1", refus.port),
                    ServeurCluster("b", "B", TypeServeur.TELNET, Famille.OM, "127.0.0.1", bon.port),
                ))
                val m = MoteurCluster(r, ReseauLocal(), delais = listOf(50), surVue = { vues += it })
                m.demarrer()
                try {
                    assertTrue(attendre { m.vue().spots.any { it.dx == "K1ABC" } }, "spot reçu du second serveur")
                    val v = m.vue()
                    assertEquals(listOf("K1ABC"), v.spots.map { it.dx }, "FT8 écarté")
                    assertEquals("green", v.sante)
                    val lignes = sources(v)
                    assertEquals("echec", lignes[0].txt("verdict"), "indicatif refusé : plus réessayé")
                    assertEquals("ok", lignes[1].txt("verdict"))
                    assertEquals(listOf("F4ABC"), refus.indicatifs.toList(), "un seul essai sur le serveur qui refuse")
                    assertEquals(listOf("F4ABC"), bon.indicatifs.toList(), "seul envoi : l'indicatif")
                    assertEquals(1, ((v.etat?.get("bands") as JsonObject)["20m"] as JsonPrimitive).contentOrNull?.toInt())
                    assertTrue(attendre(3000) { vues.isNotEmpty() }, "vue publiée")
                } finally {
                    m.arreter()
                }
            }
        }
    }

    @Test
    fun sans_indicatif_aucune_connexion_et_page_cb_lue_sans_indicatif() {
        FauxCluster { _, _ -> Thread.sleep(2000) }.use { serveur ->
            val maintenant = System.currentTimeMillis()
            val heureParis = java.time.Instant.ofEpochMilli(maintenant - 30_000).atZone(ZoneId.of("Europe/Paris"))
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            val html = page(rangee(10, heureParis, "14AT705", "27555", "60AT101", "tnx"))
            val r = ReglagesCluster(serveurs = listOf(
                ServeurCluster("a", "A", TypeServeur.TELNET, Famille.OM, "127.0.0.1", serveur.port),
                ServeurCluster("web", "CB", TypeServeur.WEB, Famille.CB, url = "https://exemple"),
            ))
            val m = MoteurCluster(r, ReseauLocal { html to maintenant }, delais = listOf(50), surVue = {})
            m.demarrer()
            try {
                assertTrue(attendre { m.vue().spots.any { it.dx == "60AT101" } }, "spot CB de la page")
                Thread.sleep(500)
                assertTrue(serveur.indicatifs.isEmpty(), "aucun indicatif radioamateur : aucune connexion")
                val v = m.vue()
                assertEquals("cb", v.spots.single().kind)
                assertEquals(30.0, (System.currentTimeMillis() - v.spots.single().receivedMs) / 1000.0, 2.0)
                val lignes = sources(v)
                assertEquals("echec", lignes[0].txt("verdict"))
                assertEquals("ok", lignes[1].txt("verdict"))
                assertEquals("orange", v.sante)
                // Réglages : filtre CB seul, aussitôt ; puis cluster désactivé = plus rien
                m.regler(r.copy(bandes = setOf("20m")))
                assertTrue(m.vue().spots.isEmpty())
                m.regler(r.copy(actif = false))
                assertNull(m.vue().sante)
            } finally {
                m.arreter()
            }
        }
    }

    @Test
    fun arret_ferme_les_connexions() {
        FauxCluster { _, envoyer -> envoyer("Hello\r\n") }.use { serveur ->
            val m = MoteurCluster(ReglagesCluster(indicatifOm = "F4ABC", serveurs = listOf(
                ServeurCluster("a", "A", TypeServeur.TELNET, Famille.OM, "127.0.0.1", serveur.port))), ReseauLocal(), surVue = {})
            m.demarrer()
            assertTrue(attendre { serveur.indicatifs.isNotEmpty() })
            m.arreter()
            assertTrue(attendre(3000) { serveur.fermees.get() == 1 }, "connexion fermée par l'arrêt")
            Thread.sleep(1500)
            assertEquals(1, serveur.indicatifs.size, "plus aucune connexion après l'arrêt")
        }
    }

    @Test
    fun verification_des_serveurs_de_secours() {
        FauxCluster { _, envoyer ->
            envoyer("DX de F5XYZ:     14195.0  K1ABC        59 tnx                         1847Z JN18\r\n")
            envoyer("DX de KM3T-#:    14074.0  JA1XXX       FT8   -12 dB  CQ               1847Z\r\n")
            Thread.sleep(3000)
        }.use { bon ->
            FauxCluster { _, envoyer -> envoyer("Sorry, invalid callsign\r\n") }.use { refus ->
                FauxCluster { _, _ -> Thread.sleep(3000) }.use { calme ->
                    val ferme = ServerSocket(0).let { val p = it.localPort; it.close(); p }
                    val maintenant = System.currentTimeMillis()
                    val heure = java.time.Instant.ofEpochMilli(maintenant - 60_000).atZone(ZoneId.of("Europe/Paris"))
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                    val serveurs = listOf(
                        ServeurCluster("bon", "Bon", TypeServeur.TELNET, Famille.OM, "127.0.0.1", bon.port),
                        ServeurCluster("refus", "Refus", TypeServeur.TELNET, Famille.OM, "127.0.0.1", refus.port),
                        ServeurCluster("calme", "Calme", TypeServeur.TELNET, Famille.OM, "127.0.0.1", calme.port),
                        ServeurCluster("ferme", "Fermé", TypeServeur.TELNET, Famille.OM, "127.0.0.1", ferme),
                        ServeurCluster("cbtel", "CB telnet", TypeServeur.TELNET, Famille.CB, "127.0.0.1", bon.port),
                        ServeurCluster("web", "Page", TypeServeur.WEB, Famille.CB, url = "https://exemple"),
                    )
                    val finis = CopyOnWriteArrayList<String>()
                    val debut = System.currentTimeMillis()
                    val res = VerificationCluster(ReseauLocal { page(rangee(1, heure, "14AT705", "27555", "60AT101", "")) to maintenant }, dureeMs = 6000)
                        .verifier(ReglagesCluster(indicatifOm = "F4ABC"), serveurs) { id, _ -> finis += id }
                    assertTrue(System.currentTimeMillis() - debut < 15_000, "tests en parallèle")
                    assertEquals(serveurs.map { it.id }.toSet(), finis.toSet(), "avancement : chaque serveur signalé")
                    assertEquals("green", res["bon"]?.pastille)
                    assertTrue(res.getValue("bon").texte.contains("2") && res.getValue("bon").texte.contains("1"), res.getValue("bon").texte)
                    assertEquals("red", res["refus"]?.pastille)
                    assertEquals("orange", res["calme"]?.pastille, res["calme"]?.texte)
                    assertEquals("red", res["ferme"]?.pastille)
                    assertEquals("red", res["cbtel"]?.pastille, "pas d'indicatif cibiste : pas de connexion")
                    assertEquals("green", res["web"]?.pastille)
                    assertEquals(listOf("F4ABC"), bon.indicatifs.toList(), "le serveur CB n'a reçu aucun indicatif radioamateur")
                }
            }
        }
    }

    @Test
    fun etat_par_serveur_en_service_et_secours() {
        FauxCluster { _, envoyer ->
            envoyer("DX de F5XYZ:     14195.0  K1ABC        59 tnx                         1847Z JN18\r\n")
            Thread.sleep(4000)
        }.use { bon ->
            val r = ReglagesCluster(indicatifOm = "F4ABC", serveurs = listOf(
                ServeurCluster("a", "A", TypeServeur.TELNET, Famille.OM, "127.0.0.1", bon.port),
                ServeurCluster("b", "B", TypeServeur.TELNET, Famille.OM, "127.0.0.1", bon.port),
            ))
            val m = MoteurCluster(r, ReseauLocal(), surVue = {})
            m.demarrer()
            try {
                assertTrue(attendre { m.vue().serveurs["a"]?.pastille == "green" })
                val v = m.vue().serveurs
                assertTrue(v.getValue("a").enService)
                assertFalse(v.getValue("b").enService, "secours")
                assertEquals("grey", v.getValue("b").pastille)
            } finally {
                m.arreter()
            }
        }
    }
}
