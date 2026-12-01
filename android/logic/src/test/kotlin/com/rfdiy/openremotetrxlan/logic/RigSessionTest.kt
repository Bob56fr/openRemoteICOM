// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.icomlan.ConfigClient
import com.rfdiy.openremotetrxlan.icomlan.EcouteurClient
import com.rfdiy.openremotetrxlan.icomlan.EtatClient
import com.rfdiy.openremotetrxlan.icomlan.simulateur.ReseauSimule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** La session des écrans (RigSession) contre le faux poste : ce que les écrans repris d'openRemoteTRX voient. */
class RigSessionTest {
    private class Banc {
        lateinit var session: RigSession
        val r: ReseauSimule
        var micro = false
        private var dernierSon = 0L

        init {
            val ecouteur = object : EcouteurClient {
                override fun surEtat(etat: EtatClient, detail: String) = session.surEtatClient(r.t, etat, detail)
                override fun surCiv(trame: ByteArray) = session.surCiv(r.t, trame)
            }
            r = ReseauSimule(ConfigClient("essai", "essai", "banc"), ecouteur)
            session = RigSession(
                ModelePoste.charger("IC-7300MK2"), ConfigSecurite(Bande.FRANCE_HF_50), MemoireEnRam(),
                { r.client.envoyerCiv(it, r.t) }, { true }, horlogeMurale = { 0L },
            )
            r.apresTic = { t ->
                session.tick(t, r.client.silenceMs(t))
                if (micro && session.doitEnvoyerSon && t - dernierSon >= 20) {
                    r.client.envoyerSon(ByteArray(320), t)
                    session.surSonEmis(t)
                    dernierSon = t
                }
            }
        }

        val etat get() = session.snapshot

        fun connecter() {
            session.begin(r.t)
            r.client.demarrer(r.t)
            assertTrue(r.avancerJusqua(3000) { r.client.etat == EtatClient.PRET })
            r.avancer(3000)
        }
    }

    @Test
    fun connexion_et_etat_pour_les_ecrans() {
        val b = Banc()
        assertEquals(LinkStatus.DISCONNECTED, b.etat.status)
        b.connecter()
        val e = b.etat
        assertEquals(LinkStatus.CONNECTED, e.status)
        val caps = assertNotNull(e.hello?.capabilities)
        assertEquals(listOf("LSB", "USB", "AM", "FM"), caps.modes)
        assertEquals(160, e.hello?.spectrum?.levelMax, "spectre du poste par le CI-V (lot L5)")
        val rig = assertNotNull(e.state?.rig)
        assertEquals(28_429_580L, rig.frequencyHz)
        assertEquals("FM", rig.mode)
        assertEquals(15000, rig.passbandHz, "FM, FIL1")
        assertEquals("RX", e.state?.ptt?.state)
        assertNotNull(rig.strengthDb)
        assertTrue("NB" in rig.functions && "NR" in rig.functions)
        assertEquals(1.0, rig.levels["RFPOWER"])
        assertFalse(e.listener)
        // Fonctions de la station : absentes, donc cachées
        assertNull(e.selcall); assertNull(e.presence); assertNull(e.friends); assertNull(e.diffusion)
    }

    @Test
    fun reglages_a_corriger_puis_corriges() {
        val b = Banc()
        b.connecter()
        assertEquals(listOf(Reglage.SOURCE_PHONIE), b.etat.reglages.map { it.reglage })
        b.session.corrigerReglages(b.r.t)
        b.r.avancer(4000)
        assertTrue(b.etat.reglages.isEmpty())
        assertEquals(5, b.r.poste.menus[0x84])
    }

    @Test
    fun commandes_des_ecrans_traduites_en_civ() {
        val b = Banc()
        b.connecter()
        b.session.setFrequency(b.r.t, 14_200_000)
        b.session.setMode(b.r.t, "USB")
        b.r.avancer(1500)
        assertEquals(14_200_000L, b.r.poste.frequence)
        assertEquals(ModeCiv.USB, b.r.poste.mode)
        assertEquals("USB", b.etat.state?.rig?.mode)
        b.session.pressControl(b.r.t, "NB")
        b.session.pressControl(b.r.t, "ATT")
        b.session.pressControl(b.r.t, "PREAMP")
        b.r.avancer(1500)
        assertEquals(1, b.r.poste.fonctions16[0x22], "NB")
        assertEquals(0x20, b.r.poste.attenuateur, "ATT 20 dB")
        assertEquals(1, b.r.poste.fonctions16[0x02], "P.AMP1")
        b.session.pressControl(b.r.t, "FIL")
        b.r.avancer(1500)
        assertEquals(2, b.r.poste.filtre, "FIL1 -> FIL2")
        b.session.setSquelch(b.r.t, 0.5)
        b.r.avancer(500)
        assertEquals(127, b.r.poste.squelch)
        b.session.selectBand(b.r.t, "40")
        b.r.avancer(1500)
        assertTrue(b.r.poste.frequence in 7_000_000L..7_200_000L, "bande 40 m : ${b.r.poste.frequence}")
    }

    @Test
    fun memoires_dans_le_telephone() {
        val b = Banc()
        var gardees: List<com.rfdiy.openremotetrxlan.protocol.Memory>? = null
        b.session.onMemoires = { gardees = it }
        b.connecter()
        b.session.saveMemory(b.r.t, "Relais 10 m", 29_620_000, "FM", favorite = true)
        assertEquals(1, b.etat.memories.size)
        assertEquals(1, gardees?.size)
        b.session.recallMemory(b.r.t, b.etat.memories[0].id)
        b.r.avancer(1500)
        assertEquals(29_620_000L, b.r.poste.frequence)
        b.session.deleteMemory(b.r.t, b.etat.memories[0].id)
        assertTrue(b.etat.memories.isEmpty())
    }

    @Test
    fun ptt_desarme_puis_arme_avec_le_micro() {
        val b = Banc()
        b.connecter()
        b.session.corrigerReglages(b.r.t)
        b.r.avancer(4000)
        b.session.pressPtt(b.r.t)
        b.r.avancer(1000)
        assertFalse(b.r.poste.emission, "pas armé : pas d'émission")
        b.session.setArmed(b.r.t, true)
        b.micro = true
        b.session.pressPtt(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.r.poste.emission)
        val ptt = assertNotNull(b.etat.ptt)
        assertTrue(ptt.mine && ptt.transmitting)
        assertNotNull(b.etat.state?.rig?.levels?.get("RFPOWER_METER"), "Po affiché en émission")
        val reste = assertNotNull(b.etat.state?.ptt?.totRemainingS, "compte à rebours du TOT")
        assertTrue(reste in 55.0..60.0, "TOT de 60 s par défaut, juste après le début : $reste s")
        assertTrue((b.r.poste.puissance) <= 63, "FM plafonnée à 25 W")
        b.session.pressPtt(b.r.t)
        b.r.avancer(1000)
        assertFalse(b.r.poste.emission)
        assertEquals("RX", b.etat.state?.ptt?.state)
    }

    @Test
    fun reglage_refuse_pendant_l_emission() {
        val b = Banc()
        b.connecter()
        b.session.corrigerReglages(b.r.t)
        b.r.avancer(4000)
        b.session.setArmed(b.r.t, true)
        b.micro = true
        b.session.pressPtt(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.r.poste.emission)
        b.session.setFrequency(b.r.t, 28_600_000)
        b.r.avancer(500)
        assertEquals(28_429_580L, b.r.poste.frequence, "fréquence inchangée pendant l'émission")
        b.session.stop(b.r.t)
        b.r.avancer(1000)
        assertFalse(b.r.poste.emission)
    }

    @Test
    fun deconnexion_remet_les_reglages() {
        val b = Banc()
        b.connecter()
        b.session.corrigerReglages(b.r.t)
        b.r.avancer(4000)
        assertEquals(5, b.r.poste.menus[0x84])
        b.session.disconnect(b.r.t, remettreReglages = true)
        b.r.avancer(500)
        assertEquals(4, b.r.poste.menus[0x84])
        assertEquals(LinkStatus.DISCONNECTED, b.etat.status)
    }

    @Test
    fun deconnexion_poste_deja_sur_lan_rendu_au_micro() {
        // Poste laissé sur LAN (arrêt brutal, RS-BA1…) : rien à corriger, origine inconnue
        val b = Banc()
        b.r.poste.menus[0x84] = 5
        b.connecter()
        assertTrue(b.etat.reglages.isEmpty())
        b.session.disconnect(b.r.t, remettreReglages = true)
        b.r.avancer(500)
        assertEquals(0, b.r.poste.menus[0x84], "jamais laissé sur LAN : MIC")
    }

    @Test
    fun source_rendue_en_partant() {
        val m = ModelePoste.charger("IC-7300MK2")
        val reg = ReglagesConnexion(m, EtatPoste(m), Commandeur(m) { true }, MemoireEnRam())
        assertEquals(4, reg.sourceEnPartant(4), "MIC + ACC d'origine gardé")
        assertEquals(3, reg.sourceEnPartant(3), "MIC + USB d'origine gardé")
        assertEquals(0, reg.sourceEnPartant(null), "origine inconnue : MIC")
        assertEquals(0, reg.sourceEnPartant(5), "origine LAN : MIC")
        assertEquals(0, reg.sourceEnPartant(9), "valeur hors du poste : MIC")
    }

    @Test
    fun pendant_la_reconnexion_aucun_etat_suppose() {
        val b = Banc()
        b.connecter()
        b.session.corrigerReglages(b.r.t)
        b.r.avancer(4000)
        b.session.setArmed(b.r.t, true)
        b.micro = true
        b.session.pressPtt(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.r.poste.emission)
        b.r.coupe = true
        b.r.avancer(65_000, pasMs = 10)
        assertEquals(LinkStatus.RECONNECTING, b.etat.status)
        assertNull(b.etat.state, "rien n'est relu : aucun état du poste affiché")
        assertNull(b.etat.ptt)
        assertTrue(b.etat.rigNotice.isNotEmpty() && b.etat.rigNoticeBad, "bandeau de reconnexion (et d'émission possible)")
        b.r.coupe = false
        b.r.client.reseauRevenu(b.r.t)
        assertTrue(b.r.avancerJusqua(15_000) { b.etat.status == LinkStatus.CONNECTED && b.etat.state?.ptt?.state == "RX" })
        assertFalse(b.r.poste.emission)
        assertEquals("", b.etat.rigNotice)
    }

    @Test
    fun spectre_seulement_quand_on_le_regarde() {
        val b = Banc()
        val recus = mutableListOf<com.rfdiy.openremotetrxlan.protocol.SpectrumFrame>()
        b.session.onSpectre = { recus += it }
        b.connecter()
        b.r.avancer(1000)
        assertTrue(recus.isEmpty(), "rien tant que la vue n'est pas ouverte")
        b.session.watchSpectrum(b.r.t, true)
        b.r.avancer(1500)
        assertTrue(b.r.poste.scopeMarche && b.r.poste.scopeSortie)
        assertTrue(recus.size >= 8, "balayages reçus : ${recus.size}")
        val f = recus.last()
        assertEquals(475, f.size)
        assertEquals(28_429_580L - 25_000, f.lowHz, "centré : centre - demi-largeur")
        assertEquals(28_429_580L + 25_000, f.highHz)
        assertEquals(120, f.level(282), "le signal du faux poste")
        assertEquals("ok", (b.etat.state?.spectrum?.get("state") as? kotlinx.serialization.json.JsonPrimitive)?.content)
        // Réglages depuis l'écran
        b.session.spectrumSet(b.r.t, "span", kotlinx.serialization.json.JsonPrimitive(100_000))
        b.session.spectrumSet(b.r.t, "speed", kotlinx.serialization.json.JsonPrimitive("fast"))
        b.session.spectrumSet(b.r.t, "ref", kotlinx.serialization.json.JsonPrimitive(-7.5))
        b.session.spectrumSet(b.r.t, "mode", kotlinx.serialization.json.JsonPrimitive("fixed"))
        b.r.avancer(1500)
        assertEquals(100_000L, b.r.poste.scopeSpan)
        assertEquals(0, b.r.poste.scopeVitesse)
        assertEquals(1, b.r.poste.scopeMode)
        val reglages = HfScope.settings(b.etat.state)
        assertEquals("fixed", reglages.mode)
        assertEquals(100_000L, reglages.spanHz)
        assertEquals("fast", reglages.speed)
        assertEquals(-7.5, reglages.refDb)
        // Vue fermée : le poste n'envoie plus rien
        b.session.watchSpectrum(b.r.t, false)
        b.r.avancer(500)
        val n = recus.size
        b.r.avancer(1000)
        assertEquals(n, recus.size)
        assertFalse(b.r.poste.scopeSortie)
    }

    @Test
    fun preferences_audio_appliquees_puis_remises_en_partant() {
        val b = Banc()
        b.session.setNiveauLan(0, 128)
        b.session.setAfSqlLan(0, true)
        b.connecter()
        b.r.avancer(6000)
        assertEquals(128, b.r.poste.menus[0x83], "niveau LAN appliqué à la connexion")
        assertEquals(1, b.r.poste.menus[0x80], "AF SQL appliqué")
        assertEquals(128, b.etat.niveauLan)
        assertEquals(true, b.etat.afSqlLan)
        b.session.disconnect(b.r.t, remettreReglages = true)
        b.r.avancer(500)
        assertEquals(255, b.r.poste.menus[0x83], "valeur d'origine remise")
        assertEquals(0, b.r.poste.menus[0x80])
    }

    @Test
    fun niveau_de_modulation_reglable_en_emission() {
        val b = Banc()
        b.connecter()
        b.session.corrigerReglages(b.r.t)
        b.r.avancer(4000)
        b.session.setArmed(b.r.t, true)
        b.micro = true
        b.session.pressPtt(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.r.poste.emission)
        b.session.setNiveauLan(b.r.t, 100)
        b.r.avancer(300)
        assertEquals(100, b.r.poste.menus[0x83], "réglé pendant l'émission")
        assertNotNull(b.etat.state?.rig?.levels?.get("ALC"), "ALC affiché en émission")
        b.session.setFrequency(b.r.t, 28_600_000)
        b.r.avancer(300)
        assertEquals(28_429_580L, b.r.poste.frequence, "les autres réglages restent refusés en émission")
        b.session.disconnect(b.r.t, remettreReglages = true)
        b.r.avancer(500)
        assertEquals(255, b.r.poste.menus[0x83], "valeur d'origine remise en partant")
    }

    @Test
    fun tot_de_l_application_reglable_et_borne() {
        val b = Banc()
        b.session.setTotAppli(b.r.t, 10)
        assertEquals(30_000L, b.session.pilote.securite.config.totAppliMs, "30 s au minimum")
        b.session.setTotAppli(b.r.t, 600)
        assertEquals(150_000L, b.session.pilote.securite.config.totAppliMs, "150 s au maximum")
        b.session.setTotAppli(b.r.t, 120)
        b.connecter()
        b.session.corrigerReglages(b.r.t)
        b.r.avancer(4000)
        b.session.setArmed(b.r.t, true)
        b.micro = true
        b.session.pressPtt(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.r.poste.emission)
        val reste = assertNotNull(b.etat.state?.ptt?.totRemainingS)
        assertTrue(reste in 115.0..120.0, "compte à rebours de 120 s : $reste s")
        b.r.avancer(100_000)
        assertTrue(b.r.poste.emission, "toujours en émission à 101 s")
        b.r.avancer(20_000)
        assertFalse(b.r.poste.emission, "coupé par le TOT de l'application à 120 s, avant celui du poste")
    }

    @Test
    fun squelch_ouvert_et_puissance_relus() {
        val b = Banc()
        b.connecter()
        b.r.poste.smetre = 60
        b.r.poste.squelch = 0
        b.r.avancer(3000)
        assertEquals(true, b.etat.state?.rig?.dcd, "signal au-dessus du seuil : squelch ouvert")
        b.r.poste.squelch = 200
        b.r.avancer(1000)
        assertEquals(false, b.etat.state?.rig?.dcd, "signal sous le seuil : squelch fermé")
        val w = assertNotNull(b.etat.state?.rig?.levels?.get("RFPOWER_W"), "puissance en watts")
        assertTrue(w in 0.0..100.0)
        assertTrue(Indicators.of(null, b.etat.state).any { it.label == "${Math.round(w)} W" && it.on }, "voyant de puissance")
    }

    @Test
    fun voyant_du_coupleur() {
        val b = Banc()
        b.connecter()
        fun voyant() = Indicators.of(null, b.etat.state).firstOrNull { it.label.startsWith("TUNE") }
        b.r.avancer(2000)
        assertEquals(Indicator("TUNER", false), voyant(), "arrêté : gris")
        b.r.poste.tuner = 2
        b.r.avancer(1500)
        assertEquals(Indicator("TUNER…", true), voyant(), "accord en cours")
        b.r.poste.tuner = 1
        b.r.avancer(1500)
        assertEquals(Indicator("TUNER", true), voyant(), "en service : vert")
        b.r.poste.tuner = 2
        b.r.avancer(1500)
        b.r.poste.tuner = 0
        b.r.avancer(1500)
        assertEquals(Indicator("TUNER", on = true, alert = true), voyant(), "accord raté : rouge")
        b.r.poste.tuner = 1
        b.r.avancer(1500)
        assertEquals(Indicator("TUNER", true), voyant(), "accord réussi ensuite : vert")
    }

    @Test
    fun coupleur_desactive_pendant_l_emission() {
        val b = Banc()
        b.connecter()
        b.r.poste.tuner = 1
        b.session.corrigerReglages(b.r.t)
        b.r.avancer(4000)
        b.session.setArmed(b.r.t, true)
        b.micro = true
        b.session.pressPtt(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.r.poste.emission)
        b.r.poste.tuner = 0                                   // accord impossible : le poste coupe le coupleur
        b.r.avancer(1000)
        assertFalse(b.r.poste.emission, "retour en réception")
        val st = assertNotNull(b.etat)
        assertTrue(st.alerteTuner, "grand message affiché")
        assertFalse(st.armed, "émission reverrouillée")
        b.session.setArmed(b.r.t, true)
        b.session.pressPtt(b.r.t)
        b.r.avancer(1000)
        assertFalse(b.r.poste.emission, "pas d'émission tant que le message n'est pas validé")
        b.session.acquitterTuner(b.r.t)
        b.r.avancer(500)
        assertFalse(b.etat.alerteTuner)
        b.session.pressPtt(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.r.poste.emission, "message validé et émission réarmée : on peut émettre")
        b.session.pressPtt(b.r.t)
        b.r.avancer(1000)
    }

    @Test
    fun coupleur_arrete_en_reception_sans_message() {
        val b = Banc()
        b.connecter()
        b.r.poste.tuner = 1
        b.r.avancer(2000)
        b.r.poste.tuner = 0
        b.r.avancer(2000)
        assertFalse(b.etat.alerteTuner, "coupleur arrêté hors émission : pas de message")
    }

    @Test
    fun boutons_tuner_et_rit() {
        val b = Banc()
        b.connecter()
        b.r.avancer(2000)
        val chips = Controls.chips(null, b.etat.state).map { it.key }
        assertTrue(chips.indexOf("TUNER") == chips.indexOf("PWR") + 1, "TUNER juste après la puissance : $chips")
        assertTrue("RIT" in chips)
        b.session.pressControl(b.r.t, "TUNER")
        b.r.avancer(1500)
        assertEquals(1, b.r.poste.tuner, "coupleur en service")
        b.session.pressControl(b.r.t, "RIT")
        b.r.avancer(1500)
        assertTrue(b.r.poste.rit)
        assertEquals(true, b.etat.state?.rig?.functions?.get("RIT"))
        b.session.setOffset(b.r.t, "RIT", -120)
        b.r.avancer(1500)
        assertEquals(-120, b.r.poste.ritHz)
        assertEquals(-120, b.etat.state?.rig?.offsets?.get("RIT"))
        b.session.setOffset(b.r.t, "RIT", 900)
        b.r.avancer(1500)
        assertEquals(150, b.r.poste.ritHz, "borné à +150 Hz")
    }

    @Test
    fun decalage_bcd() {
        for (hz in listOf(0, 7, 150, -150, -42, 9999, -1234)) {
            assertEquals(hz, com.rfdiy.openremotetrxlan.icomlan.civ.Civ.lireDecalage(com.rfdiy.openremotetrxlan.icomlan.civ.Civ.decalageBcd(hz), 0))
        }
    }

    @Test
    fun qsy_sur_un_spot_du_cluster_refuse_en_emission() {
        val b = Banc()
        b.connecter()
        val spot = Spot(7, 14195.0, 14_195_000, "K1ABC", "W1AW", "SSB", false, "cluster", "1200", 1, "", "", "", "USB", 0.0, 0)
        b.session.majCluster(b.r.t, com.rfdiy.openremotetrxlan.logic.cluster.VueCluster(listOf(spot), "green", null, 0, listOf(spot)))
        assertEquals(listOf(spot), b.etat.spots, "spots publiés pour le spectre")
        assertEquals("green", b.etat.clusterHealth)
        b.session.qsySpot(b.r.t, 7)
        b.r.avancer(1500)
        assertEquals(14_195_000L, b.r.poste.frequence)
        assertEquals(0x01, b.r.poste.mode, "USB")
        assertFalse(b.r.poste.modeData, "jamais un mode DATA")
        // En émission : le QSY est refusé comme tout réglage
        b.session.corrigerReglages(b.r.t)
        b.r.avancer(4000)
        b.session.setArmed(b.r.t, true)
        b.micro = true
        b.session.pressPtt(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.r.poste.emission)
        val autre = spot.copy(id = 8, khz = 14250.0, hz = 14_250_000)
        b.session.majCluster(b.r.t, com.rfdiy.openremotetrxlan.logic.cluster.VueCluster(listOf(spot, autre), "green", null, 0, emptyList()))
        b.session.qsySpot(b.r.t, 8)
        b.r.avancer(1000)
        assertEquals(14_195_000L, b.r.poste.frequence, "QSY refusé pendant l'émission")
        b.session.pressPtt(b.r.t)
        b.r.avancer(1000)
        assertFalse(b.r.poste.emission)
    }

    @Test
    fun poste_muet_sur_le_ci_v_message_et_reprise_sans_emission() {
        val b = Banc()
        b.r.poste.comportement.civMuet = true
        b.session.begin(b.r.t)
        b.r.client.demarrer(b.r.t)
        assertTrue(b.r.avancerJusqua(3000) { b.r.client.etat == EtatClient.PRET })
        b.r.avancer(5000)
        // PTT à 0 de la connexion envoyé, jamais confirmé : état d'émission INCONNU, PTT pas rouge
        assertEquals("UNKNOWN", b.etat.state?.ptt?.state)
        assertEquals(Tr.t("lan.etat_inconnu"), b.etat.ptt?.fault)
        assertFalse(b.etat.ptt?.mine == true, "PTT pas rouge")
        b.session.setArmed(b.r.t, true)
        b.micro = true
        b.session.pressPtt(b.r.t)
        assertTrue(b.r.avancerJusqua(12_000) { b.etat.status == LinkStatus.RECONNECTING }, "reprise lancée")
        assertTrue(b.etat.log.any { it.text == Tr.t("lan.civ_muet") }, "raison de la reprise dans le journal")
        // PTT à 0 de la connexion jamais confirmé : état d'émission INCONNU (ni TX ni RX), émission refusée
        assertEquals(Tr.t("lan.civ_muet"), b.etat.rigNotice)
        assertNull(b.etat.state, "pendant la reprise : aucun état supposé (règle 8)")
        b.session.pressPtt(b.r.t)
        b.r.avancer(200)
        assertFalse(b.r.poste.emission)
        assertFalse(b.r.poste.emission, "aucune émission tant que le poste ne répond pas")
        // Le poste répond de nouveau : réception, désarmé, rien n'émet
        b.r.poste.comportement.civMuet = false
        assertTrue(b.r.avancerJusqua(10_000) { b.etat.status == LinkStatus.CONNECTED && b.etat.state?.ptt?.state == "RX" })
        assertFalse(b.etat.armed)
        assertFalse(b.r.poste.emission)
    }
}
