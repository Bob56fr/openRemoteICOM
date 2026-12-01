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
import kotlin.test.assertTrue

/**
 * Rediffusion du son reçu contre le faux poste : tests de panne (CLAUDE.md, règle 10) d'un code qui fait émettre.
 * Le banc fait ce que fait RigService : son reçu -> session, et pendant la rediffusion, une tranche toutes les 20 ms.
 */
class RediffusionTest {
    private class Banc {
        lateinit var session: RigSession
        val r: ReseauSimule
        /** Faux : le service n'envoie plus les tranches (fil bloqué) -> le chien de garde doit couper. */
        var envoi = true
        var micro = false
        private var dernierSon = 0L

        init {
            val ecouteur = object : EcouteurClient {
                override fun surEtat(etat: EtatClient, detail: String) = session.surEtatClient(r.t, etat, detail)
                override fun surCiv(trame: ByteArray) = session.surCiv(r.t, trame)
                override fun surSon(echantillons: ByteArray) = session.surSonRecu(echantillons)
            }
            r = ReseauSimule(ConfigClient("essai", "essai", "banc"), ecouteur)
            session = RigSession(
                ModelePoste.charger("IC-7300MK2"), ConfigSecurite(Bande.FRANCE_HF_50), MemoireEnRam(),
                { r.client.envoyerCiv(it, r.t) }, { true }, horlogeMurale = { 0L },
            )
            r.apresTic = { t ->
                session.tick(t, r.client.silenceMs(t))
                if (t - dernierSon >= 20 && session.doitEnvoyerSon) {
                    if (envoi && session.enRediffusion) {
                        session.trancheRediffusion(t)?.let { r.client.envoyerSon(it, t); session.surSonEmis(t) }
                    } else if (micro && !session.rediffusionActive) {
                        r.client.envoyerSon(ByteArray(320), t)
                        session.surSonEmis(t)
                    }
                    dernierSon = t
                }
            }
        }

        val vue get() = session.snapshot.rediffusion
        val poste get() = r.poste

        /** Connecté, réglages corrigés, émission autorisée, 3 s de son reçu enregistrées. */
        fun pret(armer: Boolean = true) {
            session.begin(r.t)
            r.client.demarrer(r.t)
            assertTrue(r.avancerJusqua(3000) { r.client.etat == EtatClient.PRET })
            r.avancer(3000)
            session.corrigerReglages(r.t)
            r.avancer(4000)
            if (armer) session.setArmed(r.t, true)
            session.enregistrerRediffusion(r.t)
            r.avancer(3000)
            session.arreterEnregistrement(r.t)
            assertEquals(Rediffusion.Etat.PRETE, vue.etat)
            assertTrue(vue.dureeMs in 2500..3000, "3 s enregistrées : ${vue.dureeMs} ms")
            poste.octetsSonRecus = 0
            poste.creteSonRecu = 0
        }
    }

    @Test
    fun rediffusion_emission_normale_son_enregistre_puis_stop_a_la_fin() {
        val b = Banc()
        b.pret()
        b.session.rediffuser(b.r.t)
        b.r.avancer(1000)
        assertTrue(b.poste.emission, "émission par le chemin normal")
        assertEquals(Rediffusion.Etat.DIFFUSION, b.vue.etat)
        b.r.avancer(4000)
        assertFalse(b.poste.emission, "STOP à la fin de l'enregistrement")
        assertEquals("RX", b.session.snapshot.state?.ptt?.state)
        assertEquals(Rediffusion.Etat.PRETE, b.vue.etat, "l'enregistrement reste disponible")
        assertTrue(b.poste.octetsSonRecus in 40_000L..52_000L, "≈ 3 s à 8 kHz, 16 bits : ${b.poste.octetsSonRecus} octets")
        assertTrue(b.poste.creteSonRecu > 10_000, "le son reçu (sinus du faux poste) est bien renvoyé, à -3 dBFS")
        assertEquals(Retour.STOP, b.session.pilote.securite.dernierRetour)
        b.r.avancer(3000)
        assertFalse(b.poste.emission, "rien ne repart")
    }

    @Test
    fun stop_pendant_la_rediffusion_rien_ne_repart() {
        val b = Banc()
        b.pret()
        b.session.rediffuser(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.poste.emission)
        b.session.stop(b.r.t)
        b.r.avancer(300)
        assertFalse(b.poste.emission)
        val octets = b.poste.octetsSonRecus
        b.r.avancer(5000)
        assertFalse(b.poste.emission, "jamais de reprise d'elle-même")
        assertEquals(octets, b.poste.octetsSonRecus, "plus aucun son d'émission")
        assertEquals(Rediffusion.Etat.PRETE, b.vue.etat)
    }

    @Test
    fun son_de_la_rediffusion_bloque_chien_de_garde() {
        val b = Banc()
        b.pret()
        b.session.rediffuser(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.poste.emission)
        b.envoi = false                                 // fil du service bloqué
        b.r.avancer(1500)
        assertFalse(b.poste.emission, "plus de son pendant 500 ms : PTT à 0")
        assertEquals(Retour.SON_ARRETE, b.session.pilote.securite.dernierRetour)
        b.envoi = true
        b.r.avancer(3000)
        assertFalse(b.poste.emission, "la rediffusion ne reprend pas quand le son revient")
    }

    @Test
    fun refusee_sans_armement_et_hors_bande() {
        val b = Banc()
        b.pret(armer = false)
        b.session.rediffuser(b.r.t)
        b.r.avancer(1500)
        assertFalse(b.poste.emission, "pas armé : pas d'émission")
        assertEquals(Rediffusion.Etat.PRETE, b.vue.etat)
        b.session.setArmed(b.r.t, true)
        b.session.setFrequency(b.r.t, 26_000_000)        // hors des bandes autorisées
        b.r.avancer(1500)
        b.session.rediffuser(b.r.t)
        b.r.avancer(1500)
        assertFalse(b.poste.emission, "hors bande : refusée comme le PTT")
        assertEquals(Rediffusion.Etat.PRETE, b.vue.etat)
        assertEquals(0L, b.poste.octetsSonRecus)
    }

    @Test
    fun pendant_une_emission_au_micro_ni_bascule_ni_enregistrement() {
        val b = Banc()
        b.pret()
        b.micro = true
        b.session.pressPtt(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.poste.emission)
        b.session.rediffuser(b.r.t)                    // ne doit ni couper ni relancer l'émission en cours
        b.r.avancer(500)
        assertTrue(b.poste.emission)
        assertEquals(Rediffusion.Etat.PRETE, b.vue.etat)
        b.session.enregistrerRediffusion(b.r.t)
        b.r.avancer(500)
        assertEquals(Rediffusion.Etat.PRETE, b.vue.etat, "pas d'enregistrement en émission")
        b.session.pressPtt(b.r.t)
        b.r.avancer(1000)
        assertFalse(b.poste.emission)
    }

    @Test
    fun enregistrement_borne_au_tot_moins_5_s() {
        val b = Banc()
        b.pret()
        b.session.setTotAppli(b.r.t, 30)
        b.session.enregistrerRediffusion(b.r.t)
        assertEquals(25_000L, b.vue.maxMs, "TOT de 30 s : 25 s au plus")
        b.r.avancer(27_000)
        assertEquals(Rediffusion.Etat.PRETE, b.vue.etat, "arrêt automatique à la durée maximale")
        assertEquals(25_000L, b.vue.dureeMs)
    }

    @Test
    fun deconnexion_arrete_tout() {
        val b = Banc()
        b.pret()
        b.session.rediffuser(b.r.t)
        b.r.avancer(1500)
        assertTrue(b.poste.emission)
        b.session.disconnect(b.r.t, remettreReglages = false)
        b.r.avancer(500)
        assertFalse(b.poste.emission)
        assertFalse(b.session.rediffusionActive)
    }

    @Test
    fun conversion_16_vers_8_khz_et_gain_borne() {
        val r = Rediffusion()
        assertTrue(r.enregistrer(1000))
        // 40 ms à 16 kHz : 640 échantillons constants de 1000 -> 320 échantillons de 1000 à 8 kHz
        val pcm = ByteArray(640 * 2) { i -> if (i % 2 == 0) (1000 and 0xFF).toByte() else (1000 shr 8).toByte() }
        r.ajouterRecu(pcm, enReception = true)
        r.ajouterRecu(pcm, enReception = false)        // une émission arrête l'enregistrement : rien de plus
        assertEquals(Rediffusion.Etat.PRETE, r.etat)
        assertTrue(r.demander())
        r.suivre(Phase.DEMANDE)
        assertEquals(Rediffusion.Etat.DEMANDEE, r.etat, "rien ne part avant l'émission confirmée")
        assertEquals(null, r.tranche())
        r.suivre(Phase.EMISSION)
        val t = r.tranche()!!
        assertEquals(320, t.size, "20 ms à 8 kHz")
        val v = (t[0].toInt() and 0xFF) or (t[1].toInt() shl 8)
        assertEquals(8000, v, "gain borné à x8 pour un enregistrement faible")
        r.tranche()
        assertEquals(null, r.tranche(), "fin : null (la session envoie STOP)")
        assertEquals(Rediffusion.Etat.PRETE, r.etat)
        r.demander(); r.suivre(Phase.RETOUR)
        assertEquals(Rediffusion.Etat.PRETE, r.etat, "refus ou retour : abandon")
    }
}
