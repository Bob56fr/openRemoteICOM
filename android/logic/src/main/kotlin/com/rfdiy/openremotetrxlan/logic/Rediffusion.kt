// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlin.math.abs
import kotlin.math.roundToInt

/** Ce que l'onglet Audio montre de la rediffusion. */
data class VueRediffusion(
    val etat: Rediffusion.Etat = Rediffusion.Etat.VIDE,
    val dureeMs: Long = 0,
    val maxMs: Long = 0,
    val positionMs: Long = 0,
)

/**
 * Rediffusion du son REÇU (demande de l'utilisateur du 2026-12-01, fonction d'openRemoteTRX recodée ici) : on
 * enregistre ce que le poste reçoit, puis on le renvoie en émission à la place du micro.
 *
 * Sécurité : l'enregistrement ne se fait qu'en réception et dure au plus le TOT de l'application moins 5 s. La
 * diffusion passe par l'appui PTT NORMAL (armement, bandes relues, TOT du poste, mode DATA… : [SecuriteEmission]
 * décide) ; le son de l'enregistrement ne part qu'une fois l'émission CONFIRMÉE par le poste ; à la fin, STOP (jamais
 * une bascule, qui pourrait relancer une émission déjà coupée). Toute sortie de l'émission (STOP, TOT, chien de garde,
 * arrière-plan…) arrête la diffusion pour de bon : elle ne reprend jamais d'elle-même. Le micro reste fermé du
 * début de la demande à la fin.
 *
 * Son reçu : 16 kHz, son émis : 8 kHz, PCM 16 bits mono petit-boutiste (docs/protocole-icom-lan.md).
 */
class Rediffusion(private val frequenceEmission: Int = 8000, private val frequenceReception: Int = 16000) {
    enum class Etat { VIDE, ENREGISTREMENT, PRETE, DEMANDEE, DIFFUSION }

    var etat = Etat.VIDE
        private set
    private var echantillons = ShortArray(0)
    private var longueur = 0
    private var max = 0
    private var position = 0
    private var gain = 1.0
    private var reste = 0                               // échantillon reçu en attente de son voisin (16 -> 8 kHz)
    private var resteValide = false

    /** Demande de diffusion en cours ou diffusion : le micro doit rester fermé. */
    val active get() = etat == Etat.DEMANDEE || etat == Etat.DIFFUSION

    /** Durées arrondies à la demi-seconde : l'écran n'est pas redessiné à chaque tranche de 20 ms. */
    fun vue() = VueRediffusion(etat, ms(longueur), ms(max), ms(position))

    private fun ms(n: Int) = n * 1000L / frequenceEmission / 500 * 500

    /** Commence un enregistrement de [maxMs] au plus ; refusé (false) pendant une diffusion. */
    fun enregistrer(maxMs: Long): Boolean {
        if (active || maxMs <= 0) return false
        max = (maxMs * frequenceEmission / 1000).toInt()
        if (echantillons.size < max) echantillons = ShortArray(max)
        longueur = 0
        position = 0
        resteValide = false
        etat = Etat.ENREGISTREMENT
        return true
    }

    fun arreterEnregistrement() {
        if (etat == Etat.ENREGISTREMENT) etat = if (longueur > 0) Etat.PRETE else Etat.VIDE
    }

    fun effacer() {
        if (active) return
        longueur = 0
        position = 0
        etat = Etat.VIDE
    }

    /**
     * Son reçu du poste (16 kHz) : gardé seulement pendant un enregistrement ET en réception (jamais le son renvoyé
     * pendant une émission). Ramené à 8 kHz par moyenne de deux échantillons ; fin automatique à la durée maximale.
     */
    fun ajouterRecu(pcm: ByteArray, enReception: Boolean) {
        if (etat != Etat.ENREGISTREMENT) return
        if (!enReception) return arreterEnregistrement()
        val pas = frequenceReception / frequenceEmission
        var i = 0
        while (i + 1 < pcm.size) {
            val v = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            i += 2
            if (pas == 2) {
                if (!resteValide) { reste = v; resteValide = true; continue }
                resteValide = false
                if (longueur < max) echantillons[longueur++] = ((reste + v) / 2).toShort()
            } else if (longueur < max) echantillons[longueur++] = v.toShort()
            if (longueur >= max) {
                etat = Etat.PRETE
                return
            }
        }
    }

    /** Diffusion demandée (l'appui PTT normal vient d'être accepté) : le son attend l'émission confirmée. */
    fun demander(): Boolean {
        if (etat != Etat.PRETE || longueur == 0) return false
        position = 0
        // Crête ramenée à -3 dBFS, gain au plus x8 (un enregistrement très faible ne devient pas du bruit fort)
        var crete = 1
        for (k in 0 until longueur) crete = maxOf(crete, abs(echantillons[k].toInt()))
        gain = (0.7 * Short.MAX_VALUE / crete).coerceIn(0.1, 8.0)
        etat = Etat.DEMANDEE
        return true
    }

    /**
     * Suit la phase de la sécurité d'émission à chaque tic : émission confirmée -> diffusion ; toute autre phase
     * après le début (refus, retour, coupure) -> fin, l'enregistrement reste disponible.
     */
    fun suivre(phase: Phase) {
        when (etat) {
            Etat.DEMANDEE -> when (phase) {
                Phase.EMISSION -> etat = Etat.DIFFUSION
                Phase.PREPARATION, Phase.DEMANDE -> Unit
                else -> abandonner()
            }
            Etat.DIFFUSION -> if (phase != Phase.EMISSION) abandonner()
            else -> Unit
        }
    }

    /** Diffusion arrêtée (STOP de l'opérateur, coupure) : rien ne repart. */
    fun abandonner() {
        if (active) {
            etat = Etat.PRETE
            position = 0
        }
    }

    /** 20 ms de l'enregistrement à émettre ; null = fin de l'enregistrement (la session envoie alors STOP). */
    fun tranche(): ByteArray? {
        if (etat != Etat.DIFFUSION) return null
        if (position >= longueur) {
            abandonner()
            return null
        }
        val n = frequenceEmission / 50
        val out = ByteArray(n * 2)
        for (k in 0 until n) {
            val v = if (position < longueur) (echantillons[position] * gain).roundToInt().coerceIn(-32768, 32767) else 0
            if (position < longueur) position++
            out[2 * k] = v.toByte()
            out[2 * k + 1] = (v shr 8).toByte()
        }
        return out
    }
}
