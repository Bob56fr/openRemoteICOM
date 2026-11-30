// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan

import kotlin.random.Random

data class ConfigClient(
    val compte: String,
    val motDePasse: String,
    val nomOrdinateur: String = "openRemoteTRXlan",
    val son: ParametresSon = ParametresSon(),
)

enum class EtatClient {
    ARRET,
    /** Recherche du poste et identification. */
    CONNEXION,
    /** Identifié, en attente des flux (poste occupé ou flux refusés : nouvel essai toutes les 60 s). */
    ATTENTE_POSTE,
    /** Flux CI-V et son ouverts : prêt. */
    PRET,
    FERMETURE,
    FERME,
    /** Compte ou mot de passe refusé : pas de nouvel essai. */
    REFUSE,
}

interface EcouteurClient {
    fun surEtat(etat: EtatClient, detail: String) {}
    fun surEvenement(e: EvenementSession) {}
    /** Trame CI-V complète reçue du poste, de FE FE à FD (échos compris : voir [com.rfdiy.openremotetrxlan.icomlan.civ.TrameCiv]). */
    fun surCiv(trame: ByteArray) {}
    /** Échantillons reçus, au format demandé dans [ParametresSon]. */
    fun surSon(echantillons: ByteArray) {}
}

/**
 * Client Icom complet, sans réseau ni horloge (§ 5.9) : les trois flux, la session, le CI-V et le son.
 * La couche UDP ([com.rfdiy.openremotetrxlan.icomlan.reseau.LienUdp]) lui passe les paquets et l'heure.
 *
 * [sortie] reçoit le canal et le paquet à envoyer ; les ports CI-V et son du poste sont dans
 * [portCivPoste] et [portSonPoste] une fois les flux accordés.
 */
class ClientIcom(
    private val config: ConfigClient,
    private val sortie: (Canal, ByteArray) -> Unit,
    private val ecouteur: EcouteurClient,
    portsLocaux: () -> Pair<Int, Int>,
    alea: Random = Random.Default,
    /** Silence du poste au-delà duquel la liaison est tenue pour perdue et la connexion reprise de zéro. */
    private val perteLiaisonMs: Long = PERTE_LIAISON_MS,
) {
    private var sid = alea.nextInt()
    val controle = TransportFlux("contrôle", sid, Cote.CLIENT, { sortie(Canal.CONTROLE, it) })
    val civ = TransportFlux("CI-V", sid, Cote.CLIENT, { sortie(Canal.CIV, it) })
    val son = TransportFlux("son", sid, Cote.CLIENT, { sortie(Canal.SON, it) }, inactifs = false)
    private val portsLocaux = portsLocaux
    private val alea = alea
    private var session = nouvelleSession()

    private fun nouvelleSession() = SessionClient(
        config.compte, config.motDePasse, config.nomOrdinateur, config.son, controle, portsLocaux,
        ::surEvenementSession, alea,
    )

    var etat = EtatClient.ARRET
        private set

    /** Appelé quand la liaison est reprise de zéro : la couche UDP doit ouvrir de nouveaux ports. */
    var surRelance: () -> Unit = {}
    var portCivPoste = 0
        private set
    var portSonPoste = 0
        private set
    val capacites get() = session.capacites

    private var seqCiv = 0
    private var seqSon = 0
    private var civOuvert = false
    private var finFermeture = 0L
    private var t0 = 0L
    private var maintenant = 0L

    fun demarrer(t: Long) {
        check(etat == EtatClient.ARRET) { "déjà démarré" }
        t0 = t
        changer(EtatClient.CONNEXION, "recherche du poste")
        controle.ouvrir(t)
    }

    fun recevoir(canal: Canal, d: ByteArray, t: Long) {
        maintenant = t
        when (canal) {
            Canal.CONTROLE -> {
                val avant = controle.etat
                val r = controle.recevoir(d, t)
                if (avant != EtatFlux.OUVERT && controle.etat == EtatFlux.OUVERT) session.demarrer(t)
                if (r != null) session.recevoir(r, t)
            }
            Canal.CIV -> {
                val r = civ.recevoir(d, t) ?: return
                if (r.size > Taille.EN_TETE_CIV && r.u8(0x10) == 0xC1) {
                    val n = minOf(r.le16(0x11), r.size - Taille.EN_TETE_CIV)
                    ecouteur.surCiv(r.copyOfRange(Taille.EN_TETE_CIV, Taille.EN_TETE_CIV + n))
                }
            }
            Canal.SON -> {
                val r = son.recevoir(d, t) ?: return
                if (r.size > Taille.EN_TETE_SON && r.typePaquet() == 0) {
                    val n = minOf(r.be16(0x16), r.size - Taille.EN_TETE_SON)
                    ecouteur.surSon(r.copyOfRange(Taille.EN_TETE_SON, Taille.EN_TETE_SON + n))
                }
            }
        }
        verifierPret(t)
    }

    fun tic(t: Long) {
        maintenant = t
        controle.tic(t)
        session.tic(t)
        civ.tic(t)
        son.tic(t)
        if (etat == EtatClient.FERMETURE && t >= finFermeture) terminer()
        if ((etat == EtatClient.PRET || etat == EtatClient.ATTENTE_POSTE) && silenceMs(t) > perteLiaisonMs) relancer(t)
        verifierPret(t)
    }

    /** Envoie une trame CI-V complète (FE FE … FD). */
    fun envoyerCiv(trame: ByteArray, t: Long): Boolean {
        if (etat != EtatClient.PRET) return false
        val d = civ.paquet(Taille.EN_TETE_CIV + trame.size)
        d[0x10] = 0xC1.toByte()
        d.ecrireLe16(0x11, trame.size)
        d.ecrireBe16(0x13, seqCiv)
        seqCiv = (seqCiv + 1) and 0xFFFF
        trame.copyInto(d, Taille.EN_TETE_CIV)
        civ.envoyerSuivi(d, t)
        return true
    }

    /** Envoie une tranche de son d'émission (20 ms conseillées), coupée en morceaux de 1364 octets au plus. */
    fun envoyerSon(echantillons: ByteArray, t: Long): Boolean {
        if (etat != EtatClient.PRET) return false
        var i = 0
        while (i < echantillons.size) {
            val n = minOf(MORCEAU_SON, echantillons.size - i)
            val d = son.paquet(Taille.EN_TETE_SON + n)
            d[0x10] = 0x80.toByte()
            d.ecrireBe16(0x12, seqSon)
            d.ecrireBe16(0x16, n)
            echantillons.copyInto(d, Taille.EN_TETE_SON, i, i + n)
            seqSon = (seqSon + 1) and 0xFFFF
            son.envoyerSuivi(d, t)
            i += n
        }
        return true
    }

    /**
     * Fermeture propre : fermeture du CI-V, restitution du jeton, puis 600 ms pour répondre aux dernières
     * demandes de renvoi du poste avant les « au revoir » (§ 5.9, étape 8). Continuer d'appeler [tic].
     */
    fun fermer(t: Long) {
        if (etat == EtatClient.FERME || etat == EtatClient.FERMETURE) return
        if (civOuvert) {
            civ.envoyerSuivi(paquetOuvertureCiv(ouvrir = false), t)
            civOuvert = false
        }
        session.fermer(t)
        finFermeture = t + DELAI_FERMETURE_MS
        changer(EtatClient.FERMETURE, "fermeture")
    }

    /** Temps depuis le dernier paquet reçu du poste, tous flux confondus. */
    fun silenceMs(t: Long): Long {
        val dernier = maxOf(controle.dernierRecu, civ.dernierRecu, son.dernierRecu)
        return if (dernier < 0) t - t0 else t - dernier
    }

    /**
     * Le poste se tait depuis plus de [PERTE_LIAISON_MS] : liaison perdue (réseau coupé, poste éteint).
     * On repart de zéro, « es-tu là ? » toutes les 500 ms jusqu'au retour du poste.
     */
    private fun relancer(t: Long) {
        // Mesures du 2026-12-01 (docs/essai-p0.md) : reprendre avec le même client bloque le poste (plus de CI-V
        // pendant des minutes) ; un client NEUF (nouvel identifiant, nouveaux ports) précédé d'une fermeture propre
        // de l'ancienne session est accepté tout de suite. On rend donc le jeton (au cas où le réseau serait revenu),
        // puis on repart sous une nouvelle identité ; la couche UDP change de ports ([surRelance]).
        session.fermer(t)
        civ.fermer(); son.fermer(); controle.fermer()
        sid = alea.nextInt()
        surRelance()
        civ.reinitialiser(sid)
        son.reinitialiser(sid)
        controle.reinitialiser(sid)
        civOuvert = false
        portCivPoste = 0
        portSonPoste = 0
        seqCiv = 0
        seqSon = 0
        session = nouvelleSession()
        t0 = t
        changer(EtatClient.CONNEXION, "liaison perdue, reconnexion")
        controle.ouvrir(t)
    }

    private fun terminer() {
        civ.fermer()
        son.fermer()
        controle.fermer()
        changer(EtatClient.FERME, "fermé")
    }

    private fun verifierPret(t: Long) {
        if (etat == EtatClient.ATTENTE_POSTE && portCivPoste != 0 && civ.etat == EtatFlux.OUVERT && son.etat == EtatFlux.OUVERT) {
            if (!civOuvert) {
                civ.envoyerSuivi(paquetOuvertureCiv(ouvrir = true), t)
                civOuvert = true
            }
            changer(EtatClient.PRET, "flux ouverts")
        }
        if (etat == EtatClient.PRET && (civ.etat == EtatFlux.CLOS || son.etat == EtatFlux.CLOS)) {
            changer(EtatClient.ATTENTE_POSTE, "flux fermés par le poste")
        }
    }

    private fun paquetOuvertureCiv(ouvrir: Boolean): ByteArray {
        val d = civ.paquet(Taille.OUVERTURE_CIV)
        d[0x10] = 0xC0.toByte()
        d[0x11] = 0x01
        d.ecrireBe16(0x13, seqCiv)
        seqCiv = (seqCiv + 1) and 0xFFFF
        d[0x15] = if (ouvrir) 0x05 else 0x00
        return d
    }

    private fun surEvenementSession(e: EvenementSession) {
        ecouteur.surEvenement(e)
        when (e) {
            is EvenementSession.Identifie -> changer(EtatClient.ATTENTE_POSTE, "identifié (${e.liaison})")
            EvenementSession.IdentifiantsRefuses -> changer(EtatClient.REFUSE, "compte ou mot de passe refusé")
            is EvenementSession.PosteOccupe -> changer(EtatClient.ATTENTE_POSTE, "poste utilisé par ${e.par} (${e.adresse})")
            is EvenementSession.FluxRefuses -> changer(EtatClient.ATTENTE_POSTE, "poste encore réservé (code %08x)".format(e.code))
            is EvenementSession.FluxAccordes -> {
                portCivPoste = e.portCiv
                portSonPoste = e.portSon
                // Les ports sont connus avant le premier envoi sur ces flux.
                civ.ouvrir(maintenant)
                son.ouvrir(maintenant)
            }
            EvenementSession.DeconnecteParLePoste -> {
                civOuvert = false
                changer(EtatClient.ATTENTE_POSTE, "déconnecté par le poste")
            }
            else -> Unit
        }
    }

    private fun changer(e: EtatClient, detail: String) {
        if (etat == e) return
        etat = e
        ecouteur.surEtat(e, detail)
    }

    companion object {
        const val MORCEAU_SON = 1364
        const val DELAI_FERMETURE_MS = 600L
        /**
         * Mesuré le 2026-12-01 : le poste garde la session d'un client muet au moins 25 s, et la reprend dès que le
         * client se manifeste ; on la garde donc 60 s (le « PTT à 0 » répété passe au retour du réseau).
         */
        const val PERTE_LIAISON_MS = 60_000L
    }
}
