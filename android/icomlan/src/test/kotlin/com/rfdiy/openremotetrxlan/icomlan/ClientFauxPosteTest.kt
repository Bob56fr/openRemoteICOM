// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan

import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.icomlan.civ.CommandesCiv
import com.rfdiy.openremotetrxlan.icomlan.simulateur.ComportementFauxPoste
import com.rfdiy.openremotetrxlan.icomlan.simulateur.ReseauSimule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Client contre le faux poste, en temps simulé. */
class ClientFauxPosteTest {
    private class Journal : EcouteurClient {
        val etats = mutableListOf<EtatClient>()
        val evenements = mutableListOf<EvenementSession>()
        val civ = mutableListOf<ByteArray>()
        var octetsSon = 0L
        var crete = 0
        override fun surEtat(etat: EtatClient, detail: String) { etats += etat }
        override fun surEvenement(e: EvenementSession) { evenements += e }
        override fun surCiv(trame: ByteArray) { civ += trame }
        override fun surSon(echantillons: ByteArray) {
            octetsSon += echantillons.size
            for (i in 0 until echantillons.size - 1 step 2) {
                val v = (echantillons[i].toInt() and 0xFF) or (echantillons[i + 1].toInt() shl 8)
                crete = maxOf(crete, kotlin.math.abs(v))
            }
        }
        fun reponses() = civ.mapNotNull { Civ.lire(it) }.filter { !it.estEcho() }
    }

    private val config = ConfigClient("essai", "essai", "test")

    private fun reseau(j: Journal, c: ComportementFauxPoste = ComportementFauxPoste()) = ReseauSimule(config, j, c)

    private fun connecte(r: ReseauSimule) {
        r.client.demarrer(r.t)
        assertTrue(r.avancerJusqua(3000) { r.client.etat == EtatClient.PRET }, "pas prêt : ${r.client.etat}")
    }

    private fun lire(r: ReseauSimule, cmd: IntArray) {
        assertTrue(r.client.envoyerCiv(Civ.trame(0xB6, *cmd), r.t))
        r.avancer(100)
    }

    @Test
    fun connexion_complete_puis_lectures() {
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        assertEquals(listOf(EtatClient.CONNEXION, EtatClient.ATTENTE_POSTE, EtatClient.PRET), j.etats)
        assertEquals("Faux 7300MK2", r.client.capacites!!.nom)
        assertEquals(0xB6, r.client.capacites!!.adresseCiv)
        lire(r, CommandesCiv.FREQUENCE)
        val f = j.reponses().first { it.commencePar(0x03) }
        assertEquals(28_429_580L, Civ.lireFrequence(f.corps, 1))
        lire(r, CommandesCiv.DATA_OFF_MOD)
        assertEquals(4, j.reponses().first { it.commencePar(0x1A, 0x05, 0x00, 0x84) }.corps[4].toInt())
    }

    @Test
    fun son_recu_sans_perte() {
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        r.avancer(1000)
        // 50 tranches de 640 octets par seconde ; tolérance pour le démarrage
        assertTrue(j.octetsSon in 30_000L..33_000L, "octets ${j.octetsSon}")
        assertTrue(j.crete in 7000..8100, "le sinus du faux poste doit arriver intact : crête ${j.crete}")
        assertEquals(0, r.client.son.paquetsPerdus)
    }

    @Test
    fun identifiants_refuses() {
        val j = Journal()
        val r = reseau(j, ComportementFauxPoste(motDePasse = "autre"))
        r.client.demarrer(r.t)
        r.avancer(2000)
        assertEquals(EtatClient.REFUSE, r.client.etat)
        assertTrue(EvenementSession.IdentifiantsRefuses in j.evenements)
    }

    @Test
    fun poste_occupe_par_un_autre_ordinateur() {
        val j = Journal()
        val c = ComportementFauxPoste(occupePar = "PC-SALON")
        val r = reseau(j, c)
        r.client.demarrer(r.t)
        r.avancer(2000)
        assertEquals(EtatClient.ATTENTE_POSTE, r.client.etat)
        assertTrue(j.evenements.any { it is EvenementSession.PosteOccupe && it.par == "PC-SALON" })
        // L'autre ordinateur part : le client obtient les flux au renouvellement suivant (60 s).
        c.occupePar = null
        assertTrue(r.avancerJusqua(65_000) { r.client.etat == EtatClient.PRET })
    }

    @Test
    fun flux_refuses_puis_accordes_au_renouvellement() {
        val j = Journal()
        val c = ComportementFauxPoste(refuserFlux = true)
        val r = reseau(j, c)
        r.client.demarrer(r.t)
        r.avancer(2000)
        assertTrue(j.evenements.any { it is EvenementSession.FluxRefuses })
        c.refuserFlux = false
        assertTrue(r.avancerJusqua(65_000) { r.client.etat == EtatClient.PRET })
    }

    @Test
    fun pertes_reparees_par_les_renvois() {
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        r.perte = 0.05
        repeat(20) { lire(r, CommandesCiv.FREQUENCE) }
        r.perte = 0.0
        r.avancer(500)
        val reponses = j.reponses().count { it.commencePar(0x03) }
        assertTrue(reponses >= 19, "réponses CI-V obtenues malgré 5 % de pertes : $reponses / 20")
        assertTrue(r.client.civ.renvoisDemandes + r.poste.civ.renvoisFaits > 0)
    }

    @Test
    fun session_tenue_dix_minutes_avec_renouvellement_du_jeton() {
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        r.avancer(10 * 60_000L, pasMs = 10)
        assertEquals(EtatClient.PRET, r.client.etat)
        assertTrue(r.poste.fluxAccordes)
    }

    @Test
    fun fermeture_propre_rend_le_jeton() {
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        r.client.fermer(r.t)
        r.avancer(1000)
        assertEquals(EtatClient.FERME, r.client.etat)
        assertTrue(r.poste.jetonRendu)
        assertFalse(r.poste.fluxAccordes)
    }

    @Test
    fun client_tue_en_emission_le_poste_emet_jusqu_au_tot() {
        // Reproduit la mesure du 2026-11-30 (docs/essai-p0.md, cas 2) : c'est le TOT du poste qui coupe.
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        assertTrue(r.client.envoyerCiv(Civ.trame(0xB6, 0x1C, 0x00, 0x01), r.t))
        r.avancer(100)
        assertTrue(r.poste.emission)
        r.clientMort = true
        r.avancer(31_000)
        assertFalse(r.poste.fluxAccordes, "session abandonnée après 30 s")
        assertTrue(r.poste.emission, "mais le poste émet toujours")
        r.avancer(155_000, pasMs = 50)
        assertFalse(r.poste.emission, "coupé par le TOT à 3 min")
    }

    @Test
    fun silence_mesure_quand_le_reseau_coupe() {
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        assertTrue(r.client.silenceMs(r.t) < 200)
        r.coupe = true
        r.avancer(1500)
        assertTrue(r.client.silenceMs(r.t) >= 1400)
    }

    @Test
    fun coupure_de_25_s_la_meme_session_reprend() {
        // Mesure A2 du 2026-12-01 : le poste garde la session ; le client aussi (perte de liaison à 60 s).
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        r.coupe = true
        r.avancer(25_000, pasMs = 10)
        r.coupe = false
        r.avancer(500)
        assertEquals(EtatClient.PRET, r.client.etat)
        lire(r, CommandesCiv.FREQUENCE)
        assertTrue(j.reponses().any { it.commencePar(0x03) })
    }

    @Test
    fun longue_coupure_client_neuf_et_reservation_du_poste() {
        // Mesures C et B du 2026-12-01 : après abandon, le poste réserve ~66 s ; le client repart sous une nouvelle
        // identité et redemande les flux toutes les 5 s.
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        val portsAvant = r.client.controle.sidLocal
        r.coupe = true
        r.avancer(70_000, pasMs = 10)
        assertEquals(EtatClient.CONNEXION, r.client.etat)
        assertTrue(r.client.controle.sidLocal != portsAvant, "nouvelle identité")
        r.coupe = false
        assertTrue(r.avancerJusqua(40_000) { r.client.etat == EtatClient.PRET }, "repris après la réservation du poste")
        assertTrue(r.t < 30_000 + 66_000 + 3 + 10_000 + 3_000 + 1_000 + 6_000, "au plus 5 s après la fin de la réservation")
    }

    @Test
    fun reseau_revenu_apres_abandon_reprise_rapide_jeton_rendu() {
        // Coupure de 40 s : le poste a abandonné la session (30 s) et réserve ~66 s. Au retour du réseau, l'ancienne
        // session se tait ; 2 s plus tard le client repart, rend l'ancien jeton (réservation levée) : prêt en quelques s.
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        val sidAvant = r.client.controle.sidLocal
        r.coupe = true
        r.avancer(40_000, pasMs = 10)
        r.coupe = false
        r.client.reseauRevenu(r.t)
        val t0 = r.t
        assertTrue(r.avancerJusqua(10_000) { r.client.etat == EtatClient.PRET && r.client.controle.sidLocal != sidAvant })
        assertTrue(r.t - t0 < 6_000, "prêt ${r.t - t0} ms après le retour du réseau")
    }

    @Test
    fun reseau_revenu_session_encore_vivante_on_la_garde() {
        val j = Journal()
        val r = reseau(j)
        connecte(r)
        val sidAvant = r.client.controle.sidLocal
        r.coupe = true
        r.avancer(20_000, pasMs = 10)
        r.coupe = false
        r.client.reseauRevenu(r.t)
        r.avancer(5_000)
        assertEquals(EtatClient.PRET, r.client.etat)
        assertEquals(sidAvant, r.client.controle.sidLocal, "même session : pas de reprise")
    }

    @Test
    fun ci_v_muet_alors_que_le_son_arrive_reprise_de_zero_espacee() {
        val details = mutableListOf<String>()
        val j = object : EcouteurClient {
            override fun surEtat(etat: EtatClient, detail: String) { details += "$etat:$detail" }
        }
        val c = ComportementFauxPoste(civMuet = true)
        val r = ReseauSimule(config, j, c)
        r.client.demarrer(r.t)
        assertTrue(r.avancerJusqua(3000) { r.client.etat == EtatClient.PRET })
        val sidAvant = r.client.controle.sidLocal
        // Le scrutateur interroge sans cesse : une trame toutes les 250 ms, aucune réponse
        fun interroger(ms: Long) { var reste = ms; while (reste > 0) { r.client.envoyerCiv(Civ.trame(0xB6, *CommandesCiv.FREQUENCE), r.t); r.avancer(250); reste -= 250 } }
        interroger(9_000)
        assertEquals(EtatClient.PRET, r.client.etat, "pas avant 10 s")
        interroger(2_000)
        assertTrue("CONNEXION:${ClientIcom.DETAIL_CIV_MUET}" in details, "reprise pour CI-V muet : $details")
        assertTrue(r.avancerJusqua(5000) { r.client.etat == EtatClient.PRET })
        assertTrue(r.client.controle.sidLocal != sidAvant, "client neuf")
        // Toujours muet : pas de nouvelle reprise avant 30 s après la première
        val n = details.count { it.endsWith(ClientIcom.DETAIL_CIV_MUET) }
        interroger(15_000)
        assertEquals(n, details.count { it.endsWith(ClientIcom.DETAIL_CIV_MUET) }, "espacement de 30 s")
        interroger(20_000)
        assertEquals(n + 1, details.count { it.endsWith(ClientIcom.DETAIL_CIV_MUET) })
        // Le poste répond de nouveau : plus aucune reprise
        c.civMuet = false
        assertTrue(r.avancerJusqua(5000) { r.client.etat == EtatClient.PRET })
        val fin = details.size
        interroger(60_000)
        assertEquals(fin, details.size, "CI-V vivant : la liaison reste")
        assertEquals(EtatClient.PRET, r.client.etat)
    }
}
