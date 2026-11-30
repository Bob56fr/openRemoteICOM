// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan

import kotlin.random.Random

/** Son demandé au poste (docs/protocole-icom-lan.md § 5.6). RS-BA1 : réception 16 kHz, émission 8 kHz. */
data class ParametresSon(
    val frequenceReception: Int = 16000,
    val codecReception: Int = Codec.PCM16_MONO,
    val emission: Boolean = false,
    val frequenceEmission: Int = 8000,
    val codecEmission: Int = Codec.PCM16_MONO,
    val tamponMs: Int = 100,
)

/** Ce que le poste dit de lui (§ 5.5). */
class Capacites(
    val identifiant: ByteArray,
    val nom: String,
    val nomSon: String,
    val adresseCiv: Int,
    val masqueReception: Int,
    val masqueEmission: Int,
    val vitesseCiv: Int,
) {
    /** Un masque d'émission vide veut dire : pas d'émission par le réseau. */
    val emissionPermise get() = masqueEmission != 0

    companion object {
        const val DEBUT_BLOC = 0x42
        const val TAILLE_BLOC = 0x66

        fun lire(d: ByteArray): Capacites {
            val b = DEBUT_BLOC
            return Capacites(
                identifiant = d.copyOfRange(b, b + 0x10),
                nom = d.texte(b + 0x10, 32),
                nomSon = d.texte(b + 0x30, 32),
                adresseCiv = d.u8(b + 0x52),
                masqueReception = d.be16(b + 0x53),
                masqueEmission = d.be16(b + 0x55),
                vitesseCiv = d.be32(b + 0x5A),
            )
        }
    }
}

sealed interface EvenementSession {
    data class Identifie(val liaison: String) : EvenementSession
    data object IdentifiantsRefuses : EvenementSession
    class CapacitesRecues(val capacites: Capacites) : EvenementSession
    /** Le poste sert déjà un autre ordinateur. */
    data class PosteOccupe(val par: String, val adresse: String) : EvenementSession
    /** Flux refusés : souvent une ancienne session encore réservée (§ 9). Nouvel essai au prochain jeton. */
    data class FluxRefuses(val code: Int) : EvenementSession
    data class FluxAccordes(val portCiv: Int, val portSon: Int) : EvenementSession
    data object DeconnecteParLePoste : EvenementSession
    data object JetonRefuse : EvenementSession
}

/**
 * Session du flux de contrôle côté client (§ 5) : identification, jeton, capacités, demande des flux,
 * renouvellement du jeton toutes les 60 s, restitution du jeton à la fermeture.
 */
class SessionClient(
    private val compte: String,
    private val motDePasse: String,
    private val nomOrdinateur: String,
    private val son: ParametresSon,
    private val ctl: TransportFlux,
    /** Ports locaux CI-V et son annoncés au poste. */
    private val portsLocaux: () -> Pair<Int, Int>,
    private val evenement: (EvenementSession) -> Unit,
    alea: Random = Random.Default,
) {
    enum class Etape { ARRET, IDENTIFICATION, ATTENTE_POSTE, DEMANDE_FLUX, FLUX, FERMEE }

    var etape = Etape.ARRET
        private set
    var capacites: Capacites? = null
        private set

    private var interne = 1
    private val demandeJeton = alea.nextBytes(2)
    private var jeton = ByteArray(4)
    private var dernierJeton = 0L
    private var posteLibre = false
    private var derniereDemande = Long.MIN_VALUE / 2

    init {
        // Contrôle immédiat, plutôt qu'à l'envoi : un mot de passe accentué est refusé tout de suite.
        Masquage.masquer(compte)
        Masquage.masquer(motDePasse)
    }

    /** À appeler quand le flux de contrôle est ouvert. */
    fun demarrer(t: Long) {
        val d = paquetSession(Taille.IDENTIFICATION, Nature.IDENTIFICATION)
        Masquage.masquer(compte).copyInto(d, 0x40)
        Masquage.masquer(motDePasse).copyInto(d, 0x50)
        d.ecrireTexte(0x60, 16, nomOrdinateur.take(15))
        ctl.envoyerSuivi(d, t)
        etape = Etape.IDENTIFICATION
    }

    fun recevoir(d: ByteArray, t: Long) {
        when (d.size) {
            Taille.REPONSE_IDENTIFICATION -> recevoirIdentification(d, t)
            Taille.JETON -> if (d.u8(0x14) == 2 && d.u8(0x15) == Nature.RENOUVELER_JETON && d.be32(0x30) != 0) {
                evenement(EvenementSession.JetonRefuse)
            }
            Taille.CAPACITES -> {
                val c = Capacites.lire(d)
                capacites = c
                evenement(EvenementSession.CapacitesRecues(c))
                demanderFluxSiPret(t)
            }
            Taille.FLUX -> recevoirOccupation(d, t)
            Taille.ETAT -> recevoirEtat(d)
        }
    }

    fun tic(t: Long) {
        if (etape == Etape.ARRET || etape == Etape.IDENTIFICATION || etape == Etape.FERMEE) return
        if (t - dernierJeton >= RENOUVELLEMENT_MS) envoyerJeton(Nature.RENOUVELER_JETON, t)
        // Flux refusés (ancienne session encore réservée, jusqu'à ~66 s mesurées) ou poste occupé : nouvelle demande
        // toutes les 5 s, pour récupérer le CI-V (et pouvoir envoyer « PTT à 0 ») au plus tôt.
        if (etape == Etape.ATTENTE_POSTE && capacites != null && t - derniereDemande >= REDEMANDE_FLUX_MS) demanderFlux(t)
    }

    /** Rend le jeton (sinon le poste peut rester réservé de longues minutes, § 9). */
    fun fermer(t: Long) {
        if (etape != Etape.ARRET && etape != Etape.IDENTIFICATION && etape != Etape.FERMEE) {
            envoyerJeton(Nature.RENDRE_JETON, t)
        }
        etape = Etape.FERMEE
    }

    private fun recevoirIdentification(d: ByteArray, t: Long) {
        if (etape != Etape.IDENTIFICATION) return
        if (d.be32(0x30) == ERREUR_IDENTIFIANTS) {
            etape = Etape.FERMEE
            evenement(EvenementSession.IdentifiantsRefuses)
            return
        }
        if (d[0x1A] != demandeJeton[0] || d[0x1B] != demandeJeton[1]) return
        jeton = d.copyOfRange(0x1C, 0x20)
        etape = Etape.ATTENTE_POSTE
        evenement(EvenementSession.Identifie(d.texte(0x40, 16)))
        envoyerJeton(Nature.CONFIRMER_JETON, t)
        envoyerJeton(Nature.RENOUVELER_JETON, t)
    }

    private fun recevoirOccupation(d: ByteArray, t: Long) {
        val occupe = d.u8(0x60) != 0
        val par = d.texte(0x64, 16)
        val adresse = (0x84 until 0x88).joinToString(".") { d.u8(it).toString() }
        val autre = occupe && par.isNotEmpty() && adresse != "0.0.0.0" && par != nomOrdinateur.take(15)
        if (etape == Etape.FLUX) return
        if (autre) {
            posteLibre = false
            evenement(EvenementSession.PosteOccupe(par, adresse))
        } else {
            // Occupé sans autre ordinateur : sans doute une ancienne session à nous ; on demande quand même.
            posteLibre = true
            demanderFluxSiPret(t)
        }
    }

    private fun recevoirEtat(d: ByteArray) {
        val erreur = d.be32(0x30)
        val portCiv = d.be16(0x42)
        val portSon = d.be16(0x46)
        when (etape) {
            Etape.DEMANDE_FLUX -> if (erreur != 0 || portCiv == 0 || portSon == 0) {
                etape = Etape.ATTENTE_POSTE
                evenement(EvenementSession.FluxRefuses(erreur))
            } else {
                etape = Etape.FLUX
                evenement(EvenementSession.FluxAccordes(portCiv, portSon))
            }
            Etape.FLUX -> if (erreur == 0 && d.u8(0x40) == 1) {
                etape = Etape.ATTENTE_POSTE
                evenement(EvenementSession.DeconnecteParLePoste)
            }
            else -> Unit
        }
    }

    private fun demanderFluxSiPret(t: Long) {
        if (etape == Etape.ATTENTE_POSTE && posteLibre && capacites != null) demanderFlux(t)
    }

    private fun demanderFlux(t: Long) {
        val c = capacites ?: return
        val (portCiv, portSon) = portsLocaux()
        val emission = son.emission && c.emissionPermise
        val d = paquetSession(Taille.FLUX, Nature.DEMANDE_FLUX)
        c.identifiant.copyInto(d, 0x20)
        d.ecrireTexte(0x40, 32, c.nom)
        Masquage.masquer(compte).copyInto(d, 0x60)
        d[0x70] = 1
        d[0x71] = if (emission) 1 else 0
        d[0x72] = son.codecReception.toByte()
        d[0x73] = if (emission) son.codecEmission.toByte() else 0
        d.ecrireBe32(0x74, son.frequenceReception)
        d.ecrireBe32(0x78, if (emission) son.frequenceEmission else 0)
        d.ecrireBe32(0x7C, portCiv)
        d.ecrireBe32(0x80, portSon)
        d.ecrireBe32(0x84, son.tamponMs)
        d[0x88] = 1
        ctl.envoyerSuivi(d, t)
        derniereDemande = t
        etape = Etape.DEMANDE_FLUX
    }

    private fun envoyerJeton(nature: Int, t: Long) {
        ctl.envoyerSuivi(paquetSession(Taille.JETON, nature), t)
        dernierJeton = t
    }

    private fun paquetSession(longueur: Int, nature: Int): ByteArray {
        val d = ctl.paquet(longueur)
        d.ecrireBe32(0x10, longueur - 0x10)
        d[0x14] = 1
        d[0x15] = nature.toByte()
        d.ecrireBe16(0x16, interne)
        interne = (interne + 1) and 0xFFFF
        demandeJeton.copyInto(d, 0x1A)
        jeton.copyInto(d, 0x1C)
        return d
    }

    companion object {
        const val RENOUVELLEMENT_MS = 60_000L
        const val REDEMANDE_FLUX_MS = 5_000L
        /** `ff ff ff fe` en 0x30 de la réponse à l'identification : compte ou mot de passe faux. */
        const val ERREUR_IDENTIFIANTS = -2
    }
}
