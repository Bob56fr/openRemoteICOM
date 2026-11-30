// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/**
 * Assemble l'état relu, le scrutateur, les réglages à la connexion et la sécurité d'émission au-dessus
 * d'un client Icom. Sans fil ni horloge : la couche du dessus appelle [surCiv], [surFluxOuverts] et [tic]
 * depuis le fil du client.
 */
class PilotePoste(
    val modele: ModelePoste,
    config: ConfigSecurite,
    memoire: MemoireReglages,
    /** Envoie une trame CI-V complète ; faux si la liaison n'est pas prête. */
    envoyerCiv: (ByteArray) -> Boolean,
    emissionPermiseParLePoste: () -> Boolean = { true },
) {
    val etat = EtatPoste(modele)
    val commandeur = Commandeur(modele, envoyerCiv)
    val scrutateur = Scrutateur(modele, commandeur)
    val reglages = ReglagesConnexion(modele, etat, commandeur, memoire)
    val securite = SecuriteEmission(modele, etat, commandeur, config, emissionPermiseParLePoste)

    var contexte = ContexteAppli()

    private var connecte = false

    fun surCiv(trame: ByteArray, t: Long) {
        etat.appliquer(trame, t)
    }

    /** Flux CI-V et son ouverts : on oublie l'ancien état, on relit tout, et PTT à 0 d'abord. */
    fun surFluxOuverts(t: Long) {
        connecte = true
        etat.oublier()
        securite.surConnexion(t)
        scrutateur.toutRelire()
    }

    fun surLiaisonPerdue() {
        connecte = false
    }

    fun tic(t: Long, silenceMs: Long) {
        if (connecte) scrutateur.tic(t, securite.enEmission)
        securite.tic(t, contexte, connecte, silenceMs)
    }

    fun appuiPtt(t: Long): List<Refus> = securite.appuiPtt(t, contexte, connecte)

    fun stop(t: Long) = securite.stop(t)

    fun refus(t: Long): List<Refus> = securite.verifier(t, contexte, connecte)
}
