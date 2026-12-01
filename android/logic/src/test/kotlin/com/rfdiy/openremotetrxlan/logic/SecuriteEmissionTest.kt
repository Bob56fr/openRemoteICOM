// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.icomlan.ConfigClient
import com.rfdiy.openremotetrxlan.icomlan.EcouteurClient
import com.rfdiy.openremotetrxlan.icomlan.EtatClient
import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.icomlan.simulateur.ComportementFauxPoste
import com.rfdiy.openremotetrxlan.icomlan.simulateur.ReseauSimule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Tests de panne de la sécurité d'émission contre le faux poste (CAHIER-DES-CHARGES.md § 6.2, règle 13).
 * Le faux poste démarre comme le vrai le soir du 2026-11-30 : FM, 28,43 MHz, DATA OFF MOD = MIC + ACC,
 * TOT 3 min, VOX coupé, puissance au maximum.
 */
class SecuriteEmissionTest {

    /** Banc : client + faux poste + pilote, en temps simulé ; un micro qui envoie 20 ms de son toutes les 20 ms. */
    private class Banc(
        bandes: List<Bande> = Bande.FRANCE_HF_50,
        comportement: ComportementFauxPoste = ComportementFauxPoste(),
    ) {
        val memoire = MemoireEnRam()
        var micro = true
        var bips = 0
        private var dernierSon = 0L
        lateinit var pilote: PilotePoste
        val r: ReseauSimule

        init {
            val ecouteur = object : EcouteurClient {
                override fun surEtat(etat: EtatClient, detail: String) {
                    if (etat == EtatClient.PRET) pilote.surFluxOuverts(r.t)
                    if (etat == EtatClient.CONNEXION) pilote.surLiaisonPerdue()
                }
                override fun surCiv(trame: ByteArray) = pilote.surCiv(trame, r.t)
            }
            r = ReseauSimule(ConfigClient("essai", "essai", "banc"), ecouteur, comportement)
            pilote = PilotePoste(
                ModelePoste.charger("IC-7300MK2"), ConfigSecurite(bandes), memoire,
                { r.client.envoyerCiv(it, r.t) },
            )
            pilote.securite.surBip = { bips++ }
            r.apresTic = { t ->
                pilote.tic(t, r.client.silenceMs(t))
                if (micro && pilote.securite.doitEnvoyerSon && t - dernierSon >= 20) {
                    r.client.envoyerSon(ByteArray(320), t)
                    pilote.securite.surSonEmis(t)
                    dernierSon = t
                }
            }
        }

        val poste get() = r.poste
        val phase get() = pilote.securite.phase

        fun connecter() {
            r.client.demarrer(r.t)
            assertTrue(r.avancerJusqua(3000) { r.client.etat == EtatClient.PRET })
            r.avancer(3000) // le scrutateur relit tout
        }

        /** Corrige les réglages du poste comme le ferait l'opérateur avec « Corriger ». */
        fun corrigerReglages() {
            val ecarts = assertNotNull(pilote.reglages.ecarts())
            pilote.reglages.corriger(ecarts)
            r.avancer(4000)
            assertEquals(emptyList(), pilote.reglages.ecarts())
        }

        fun emettre(): List<Refus> {
            val refus = pilote.appuiPtt(r.t)
            r.avancer(1500)
            return refus
        }
    }

    private fun pret(b: Banc = Banc()): Banc = b.apply { connecter(); corrigerReglages() }

    @Test
    fun la_premiere_commande_est_ptt_a_zero() {
        val b = Banc()
        b.connecter()
        val premiere = Civ.lire(b.poste.tramesRecues.first())!!
        assertTrue(premiere.commencePar(0x1C, 0x00, 0x00), "première trame : ${b.poste.tramesRecues.first().joinToString(" ") { "%02x".format(it) }}")
    }

    @Test
    fun source_pas_lan_refusee_puis_corrigee_et_remise_en_partant() {
        val b = Banc()
        b.connecter()
        assertTrue(Refus.SOURCE_PAS_LAN in b.pilote.appuiPtt(b.r.t))
        assertFalse(b.poste.emission)
        assertEquals(listOf(Ecart(Reglage.SOURCE_PHONIE, 4, 5)), b.pilote.reglages.ecarts())
        b.corrigerReglages()
        assertEquals(5, b.poste.menus[0x84])
        assertEquals(mapOf(Reglage.SOURCE_PHONIE to 4), b.memoire.lire(), "valeur d'origine gardée")
        b.pilote.reglages.remettre()
        b.r.avancer(500)
        assertEquals(4, b.poste.menus[0x84], "MIC + ACC remis en partant")
        assertTrue(b.memoire.lire().isEmpty())
    }

    @Test
    fun emission_en_fm_puissance_ramenee_a_25_w_d_abord() {
        val b = pret()
        assertEquals(255, b.poste.puissance)
        assertEquals(emptyList(), b.emettre())
        assertEquals(Phase.EMISSION, b.phase)
        assertTrue(b.poste.emission)
        assertTrue(Refus.EMISSION_EXTERNE !in b.pilote.refus(b.r.t), "notre émission n'est pas « lancée ailleurs »")
        assertTrue(b.poste.puissance <= 63, "puissance ${b.poste.puissance}")
        // Quelqu'un remonte la puissance en façade pendant l'émission : retour en réception.
        b.poste.puissance = 200
        b.r.avancer(2000)
        assertFalse(b.poste.emission)
        assertEquals(Retour.PUISSANCE_TROP_FORTE, b.pilote.securite.dernierRetour)
    }

    @Test
    fun en_blu_pas_de_plafond() {
        val b = Banc()
        b.poste.mode = ModeCiv.USB
        b.poste.frequence = 14_200_000
        pret(b)
        assertEquals(emptyList(), b.emettre())
        assertTrue(b.poste.emission)
        assertEquals(255, b.poste.puissance)
    }

    @Test
    fun bascule_second_appui_retour_en_reception() {
        val b = pret()
        b.emettre()
        assertTrue(b.poste.emission)
        b.pilote.appuiPtt(b.r.t)
        b.r.avancer(1000)
        assertFalse(b.poste.emission)
        assertEquals(Phase.RECEPTION, b.phase)
        assertEquals(Retour.BASCULE, b.pilote.securite.dernierRetour)
    }

    @Test
    fun tot_de_l_application_60_s_avec_bip() {
        val b = pret()
        b.emettre()
        b.r.avancer(45_000, pasMs = 10)
        assertTrue(b.poste.emission)
        assertEquals(0, b.bips)
        b.r.avancer(6_000, pasMs = 10)
        assertEquals(1, b.bips, "bip 10 s avant la coupure")
        b.r.avancer(10_000, pasMs = 10)
        assertFalse(b.poste.emission)
        assertEquals(Retour.TOT_APPLI, b.pilote.securite.dernierRetour)
    }

    @Test
    fun micro_perdu_retour_en_reception() {
        val b = pret()
        b.emettre()
        assertTrue(b.poste.emission)
        b.micro = false
        b.r.avancer(1000)
        assertFalse(b.poste.emission)
        assertEquals(Retour.SON_ARRETE, b.pilote.securite.dernierRetour)
    }

    @Test
    fun roger_bip_a_la_fin_voulue_seulement() {
        val b = pret()
        b.pilote.securite.rogerBipMs = 220
        b.emettre()
        b.pilote.appuiPtt(b.r.t)                      // fin voulue
        b.r.avancer(100)
        assertEquals(Phase.ROGER, b.phase)
        assertTrue(b.poste.emission, "le bip part encore")
        assertTrue(b.pilote.securite.doitEnvoyerSon)
        b.r.avancer(1000)
        assertFalse(b.poste.emission)
        assertEquals(Retour.BASCULE, b.pilote.securite.dernierRetour)
    }

    @Test
    fun roger_bip_jamais_sur_stop_ni_coupure_de_securite() {
        val b = pret()
        b.pilote.securite.rogerBipMs = 220
        b.emettre()
        b.pilote.stop(b.r.t)
        b.r.avancer(20)
        assertEquals(Phase.RETOUR, b.phase, "STOP : PTT à 0 tout de suite")
        b.r.avancer(1000)
        b.emettre()
        b.micro = false                               // micro perdu : sécurité
        b.r.avancer(1500)
        assertFalse(b.poste.emission)
        assertEquals(Retour.SON_ARRETE, b.pilote.securite.dernierRetour)
        b.micro = true
        b.r.avancer(500)
        b.emettre()
        b.pilote.appuiPtt(b.r.t)                      // fin voulue : bip…
        b.r.avancer(40)
        assertEquals(Phase.ROGER, b.phase)
        b.pilote.appuiPtt(b.r.t)                      // … second appui pendant le bip : coupe tout de suite
        b.r.avancer(20)
        assertEquals(Phase.RETOUR, b.phase)
    }

    @Test
    fun micro_du_casque_bluetooth_lent_a_demarrer() {
        // Constat du 2026-12-01 : le casque Bluetooth met 1 à 3 s à passer en mode appel ; le chien de garde le permet.
        val b = pret()
        b.pilote.securite.micCasque = true
        b.micro = false
        b.pilote.appuiPtt(b.r.t)
        b.r.avancer(3000)
        assertTrue(b.poste.emission, "encore en émission : le casque a jusqu'à 4 s")
        b.micro = true
        b.r.avancer(3000)
        assertTrue(b.poste.emission, "le son du casque est arrivé")
        b.micro = false
        b.r.avancer(1000)
        assertFalse(b.poste.emission, "puis le chien de garde normal (500 ms)")
        assertEquals(Retour.SON_ARRETE, b.pilote.securite.dernierRetour)
    }

    @Test
    fun micro_du_casque_jamais_demarre() {
        val b = pret()
        b.pilote.securite.micCasque = true
        b.micro = false
        b.pilote.appuiPtt(b.r.t)
        b.r.avancer(6000)
        assertFalse(b.poste.emission)
        assertEquals(Retour.SON_ARRETE, b.pilote.securite.dernierRetour)
    }

    @Test
    fun hors_bande_refuse_et_sortie_de_bande_en_emission() {
        val b = Banc()
        b.poste.frequence = 27_555_000 // CB : pas une bande radioamateur
        pret(b)
        assertTrue(Refus.HORS_BANDE in b.emettre())
        assertFalse(b.poste.emission)
        b.poste.frequence = 28_500_000
        b.r.avancer(1500)
        b.emettre()
        assertTrue(b.poste.emission)
        b.poste.frequence = 27_555_000 // on tourne le bouton pendant l'émission
        b.r.avancer(1500)
        assertFalse(b.poste.emission)
        assertEquals(Retour.HORS_BANDE, b.pilote.securite.dernierRetour)
    }

    @Test
    fun controle_des_frequences_desactive_par_l_operateur() {
        val b = Banc()
        b.poste.frequence = 27_405_000                  // CB, canal 40
        pret(b)
        assertTrue(Refus.HORS_BANDE in b.emettre())
        b.pilote.securite.config = b.pilote.securite.config.copy(horsBandes = true)
        b.r.avancer(500)
        assertEquals(emptyList(), b.emettre())
        assertTrue(b.poste.emission, "émission hors bandes permise")
        assertTrue(b.poste.puissance <= 63, "le plafond FM reste appliqué")
        b.micro = false
        b.r.avancer(1500)
        assertFalse(b.poste.emission, "le chien de garde du son reste actif")
    }

    @Test
    fun split_c_est_la_frequence_d_emission_qui_compte() {
        val b = Banc()
        b.poste.frequence = 28_500_000
        b.poste.autreVfo = 27_555_000
        b.poste.split = 0x01
        pret(b)
        assertTrue(Refus.HORS_BANDE in b.emettre())
        b.poste.split = 0x12
        b.r.avancer(1500)
        assertTrue(Refus.DUPLEX in b.emettre())
        assertFalse(b.poste.emission)
    }

    @Test
    fun liste_de_bandes_vide_reception_seule() {
        val b = pret(Banc(bandes = emptyList()))
        assertTrue(Refus.BANDES_VIDES in b.emettre())
        assertFalse(b.poste.emission)
    }

    @Test
    fun modes_data_et_cw_refuses() {
        val b = pret()
        b.poste.modeData = true
        b.r.avancer(1500)
        assertTrue(Refus.MODE_DATA in b.emettre())
        b.poste.modeData = false
        b.poste.mode = ModeCiv.CW
        b.r.avancer(1500)
        assertTrue(Refus.MODE_INTERDIT in b.emettre())
        assertFalse(b.poste.emission)
    }

    @Test
    fun tot_du_poste_off_refuse_puis_corrige() {
        val b = Banc()
        b.poste.menus[0x32] = 0
        b.connecter()
        assertTrue(Refus.TOT_POSTE_OFF in b.emettre())
        assertTrue(b.pilote.reglages.ecarts()!!.any { it.reglage == Reglage.TOT_POSTE })
        b.corrigerReglages()
        assertEquals(1, b.poste.menus[0x32], "TOT du poste à 3 min")
        assertEquals(emptyList(), b.emettre())
    }

    @Test
    fun vox_actif_refuse() {
        val b = Banc()
        b.poste.vox = 1
        b.connecter()
        assertTrue(Refus.VOX_ACTIF in b.emettre())
        b.corrigerReglages()
        assertEquals(0, b.poste.vox)
    }

    @Test
    fun arriere_plan_appel_et_ecran_verrouille() {
        val b = pret()
        b.emettre()
        b.pilote.contexte = ContexteAppli(premierPlan = false)
        b.r.avancer(1000)
        assertFalse(b.poste.emission)
        assertEquals(Retour.ARRIERE_PLAN, b.pilote.securite.dernierRetour)
        // En arrière-plan mais session média active (casque, Android Auto) : permis.
        b.pilote.contexte = ContexteAppli(premierPlan = false, sessionMediaActive = true)
        b.emettre()
        assertTrue(b.poste.emission)
        b.pilote.contexte = ContexteAppli(appelEnCours = true)
        b.r.avancer(1000)
        assertFalse(b.poste.emission)
        assertEquals(Retour.APPEL, b.pilote.securite.dernierRetour)
        b.pilote.contexte = ContexteAppli(ecranVerrouille = true)
        assertTrue(Refus.ECRAN_VERROUILLE in b.emettre())
    }

    @Test
    fun changement_de_reseau_retour_en_reception() {
        val b = pret()
        b.emettre()
        b.pilote.securite.surChangementReseau(b.r.t)
        b.r.avancer(1000)
        assertFalse(b.poste.emission)
        assertEquals(Retour.RESEAU_CHANGE, b.pilote.securite.dernierRetour)
    }

    @Test
    fun emission_lancee_ailleurs_affichee_et_stop() {
        val b = pret()
        b.poste.emettreDepuisLaFacade(b.r.t)
        b.r.avancer(1000)
        assertEquals(Phase.EMISSION_EXTERNE, b.phase)
        assertTrue(Refus.EMISSION_EXTERNE in b.pilote.refus(b.r.t))
        b.pilote.stop(b.r.t)
        b.r.avancer(1000)
        assertFalse(b.poste.emission)
        assertEquals(Phase.RECEPTION, b.phase)
    }

    @Test
    fun paquets_perdus_le_ptt_a_zero_finit_par_passer() {
        val b = pret()
        b.emettre()
        b.r.perte = 0.3
        b.pilote.appuiPtt(b.r.t)
        b.r.avancer(5000)
        b.r.perte = 0.0
        b.r.avancer(1000)
        assertFalse(b.poste.emission)
        assertEquals(Phase.RECEPTION, b.phase)
    }

    @Test
    fun coupure_courte_du_reseau_ptt_a_zero_a_la_reprise() {
        val b = pret()
        b.emettre()
        b.r.coupe = true
        b.r.avancer(1500)
        assertFalse(b.pilote.securite.doitEnvoyerSon, "plus de son d'émission après 1 s de silence")
        b.r.avancer(3000)
        assertEquals(Retour.LIAISON_PERDUE, b.pilote.securite.dernierRetour)
        assertTrue(b.poste.emission, "le poste ne reçoit rien : il émet toujours")
        b.r.coupe = false
        b.r.avancer(1500)
        assertFalse(b.poste.emission, "le PTT à 0 répété arrive dès la reprise")
    }

    @Test
    fun coupure_de_25_s_ptt_a_zero_au_retour_du_reseau() {
        // Bug du 2026-12-01 (Wi-Fi coupé plus de 10 s : plus moyen de repasser en réception) : la session est
        // maintenant gardée 60 s, et le PTT à 0 répété passe dès le retour du réseau.
        val b = pret()
        b.emettre()
        b.r.coupe = true
        b.r.avancer(25_000, pasMs = 10)
        assertTrue(b.poste.emission)
        b.r.coupe = false
        b.r.avancer(1500)
        assertFalse(b.poste.emission)
        assertEquals(Phase.RECEPTION, b.phase)
    }

    @Test
    fun coupure_longue_client_neuf_puis_ptt_a_zero_d_abord() {
        val b = pret()
        b.emettre()
        b.r.coupe = true
        b.r.avancer(70_000, pasMs = 10)
        assertEquals(Phase.LIAISON_PERDUE_EN_EMISSION, b.phase)
        assertTrue(b.poste.emission, "le poste a lâché la session mais émet jusqu'à son TOT")
        b.r.coupe = false
        assertTrue(b.r.avancerJusqua(40_000) { b.r.client.etat == EtatClient.PRET }, "reconnexion")
        b.r.avancer(1000)
        assertFalse(b.poste.emission, "première commande de la nouvelle session : PTT à 0")
        assertEquals(Phase.RECEPTION, b.phase)
    }

    @Test
    fun coupure_de_40_s_reseau_revenu_ptt_a_zero_en_quelques_secondes() {
        // Correctif du 2026-12-01 : au retour du réseau, reprise sans attendre 60 s, jeton rendu (réservation levée).
        val b = pret()
        b.emettre()
        b.r.coupe = true
        b.r.avancer(40_000, pasMs = 10)
        assertTrue(b.poste.emission)
        b.r.coupe = false
        b.r.client.reseauRevenu(b.r.t)
        val t0 = b.r.t
        assertTrue(b.r.avancerJusqua(10_000) { !b.poste.emission }, "poste repassé en réception")
        assertTrue(b.r.t - t0 < 7_000, "${b.r.t - t0} ms après le retour du réseau")
    }

    @Test
    fun application_tuee_c_est_le_tot_du_poste_qui_coupe() {
        val b = pret()
        b.emettre()
        b.r.clientMort = true
        b.r.avancer(176_000, pasMs = 50)
        assertTrue(b.poste.emission)
        b.r.avancer(5_000, pasMs = 50)
        assertFalse(b.poste.emission, "TOT du poste réglé à 3 min par la correction")
    }

    @Test
    fun rien_ne_part_sans_etat_relu() {
        val b = Banc()
        b.r.client.demarrer(b.r.t)
        assertTrue(b.r.avancerJusqua(3000) { b.r.client.etat == EtatClient.PRET })
        // Tout juste connecté : rien n'est encore relu.
        assertEquals(listOf(Refus.RETOUR_EN_COURS), b.pilote.appuiPtt(b.r.t))
        b.r.avancer(100)
        // Second appui : toujours refusé (retour pas encore confirmé, ou source pas sur LAN)
        assertTrue(b.pilote.appuiPtt(b.r.t).isNotEmpty())
        b.r.avancer(500)
        assertFalse(b.poste.emission)
    }

    // ---------------------------------------------------------------- règle 6 relevée par Android (lot L6)

    private val capteursBase = CapteursAppli(
        premierPlan = true, voiture = false, boutonsPtt = false, conduiteManuelle = false,
        ecranVerrouille = false, appelTelephone = false, sonPrisPourUnMoment = false,
    )

    /** En émission, puis contexte relevé : null si l'émission continue, sinon le motif du retour en réception. */
    private fun emissionPuis(c: CapteursAppli): Retour? {
        val b = pret()
        b.emettre()
        assertTrue(b.poste.emission)
        b.pilote.contexte = c.contexte()
        b.r.avancer(1000)
        return if (b.poste.emission) null else b.pilote.securite.dernierRetour
    }

    @Test
    fun capteurs_telephone_tenu_en_main() {
        val c = capteursBase
        assertEquals(null, emissionPuis(c), "écran de l'application visible : on émet")
        assertEquals(Retour.ARRIERE_PLAN, emissionPuis(c.copy(premierPlan = false)), "autre application")
        assertEquals(Retour.ECRAN_VERROUILLE, emissionPuis(c.copy(ecranVerrouille = true)), "écran verrouillé, application devant")
        assertEquals(Retour.ARRIERE_PLAN, emissionPuis(c.copy(premierPlan = false, ecranVerrouille = true)), "écran verrouillé")
        assertEquals(Retour.APPEL, emissionPuis(c.copy(appelTelephone = true)), "appel entrant")
        assertEquals(Retour.APPEL, emissionPuis(c.copy(sonPrisPourUnMoment = true)), "appel par une messagerie")
    }

    @Test
    fun capteurs_voiture_et_boutons() {
        val auto = capteursBase.copy(premierPlan = false, ecranVerrouille = true, voiture = true)
        assertEquals(null, emissionPuis(auto), "Android Auto, téléphone verrouillé : on émet")
        assertEquals(Retour.APPEL, emissionPuis(auto.copy(appelTelephone = true)), "appel en voiture : réception")
        val casque = capteursBase.copy(premierPlan = false, ecranVerrouille = true, boutonsPtt = true)
        assertEquals(Retour.ARRIERE_PLAN, emissionPuis(casque), "PTT au bouton du casque, téléphone verrouillé : réception")
        assertEquals(Retour.ARRIERE_PLAN, emissionPuis(capteursBase.copy(premierPlan = false, boutonsPtt = true)), "autre application")
        val conduite = capteursBase.copy(ecranVerrouille = true, conduiteManuelle = true)
        assertEquals(null, emissionPuis(conduite), "mode conduite, écran verrouillé, application devant")
        assertEquals(Retour.ARRIERE_PLAN, emissionPuis(conduite.copy(premierPlan = false)), "mode conduite sans session média")
    }

    @Test
    fun capteurs_refus_avant_emission() {
        val b = pret()
        b.pilote.contexte = capteursBase.copy(appelTelephone = true).contexte()
        assertTrue(Refus.APPEL_EN_COURS in b.emettre())
        b.pilote.contexte = capteursBase.copy(premierPlan = false).contexte()
        assertTrue(Refus.ARRIERE_PLAN in b.emettre())
    }

    @Test
    fun connexion_perdue_avant_la_premiere_relecture_etat_inconnu_et_emission_refusee() {
        // 2026-12-01 : poste muet sur le CI-V (session précédente encore active) ; le PTT à 0 de la connexion n'est
        // jamais confirmé. Ni « TX » ni « RX » : état inconnu, émission refusée, puis réception relue au retour.
        val c = ComportementFauxPoste(civMuet = true)
        val b = Banc(comportement = c)
        b.r.client.demarrer(b.r.t)
        assertTrue(b.r.avancerJusqua(3000) { b.r.client.etat == EtatClient.PRET })
        assertEquals(Phase.RETOUR, b.phase, "PTT à 0 de la connexion envoyé, pas confirmé")
        assertTrue(b.r.avancerJusqua(15_000) { b.phase == Phase.ETAT_INCONNU }, "reprise pour CI-V muet : ${b.phase}")
        assertEquals(listOf(Refus.NON_CONNECTE), b.pilote.appuiPtt(b.r.t))
        assertFalse(b.poste.emission)
        c.civMuet = false
        assertTrue(b.r.avancerJusqua(40_000) { b.phase == Phase.RECEPTION }, "réception relue : ${b.phase}")
        assertFalse(b.poste.emission)
    }

    @Test
    fun perte_en_emission_puis_nouvelle_perte_pendant_le_ptt_a_zero_reste_une_perte_en_emission() {
        // Le poste a pu rester en émission : une nouvelle perte avant toute relecture n'est jamais un « état inconnu ».
        val b = pret()
        b.emettre()
        assertTrue(b.poste.emission)
        b.r.coupe = true
        b.r.avancer(70_000, pasMs = 10)
        assertEquals(Phase.LIAISON_PERDUE_EN_EMISSION, b.phase)
        b.poste.comportement.civMuet = true                   // au retour, le poste ne répond plus sur le CI-V
        b.r.coupe = false
        assertTrue(b.r.avancerJusqua(40_000) { b.r.client.etat == EtatClient.PRET }, "reconnexion")
        assertEquals(Phase.RETOUR, b.phase)
        assertTrue(b.r.avancerJusqua(15_000) { b.r.client.etat != EtatClient.PRET }, "reprise pour CI-V muet")
        b.r.avancer(10)
        assertEquals(Phase.LIAISON_PERDUE_EN_EMISSION, b.phase, "émission possible jamais démentie")
        assertTrue(b.poste.emission, "le poste muet n'a pas reçu le PTT à 0")
        b.poste.comportement.civMuet = false
        assertTrue(b.r.avancerJusqua(40_000) { b.phase == Phase.RECEPTION }, "réception relue : ${b.phase}")
        assertFalse(b.poste.emission, "PTT à 0 passé dès que le poste répond")
    }
}
