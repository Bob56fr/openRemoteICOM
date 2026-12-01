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
    private val civMuetMs: Long = CIV_MUET_MS,
) {
    private var sid = alea.nextInt()
    val controle = TransportFlux("contrôle", sid, Cote.CLIENT, { emettre(Canal.CONTROLE, it) })
    val civ = TransportFlux("CI-V", sid, Cote.CLIENT, { emettre(Canal.CIV, it) })
    val son = TransportFlux("son", sid, Cote.CLIENT, { emettre(Canal.SON, it) }, inactifs = false)

    private fun emettre(canal: Canal, d: ByteArray) {
        captureAdieu?.add(Adieu(canal, d.copyOf()))
        sortie(canal, d)
    }

    /** Paquet d'adieu de l'ancienne session, à renvoyer sur son flux d'origine (ancien port, ancien port du poste). */
    class Adieu(val canal: Canal, val donnees: ByteArray)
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
                    derniereDonnee = t
                    attenteCivDepuis = -1L
                    val n = minOf(r.le16(0x11), r.size - Taille.EN_TETE_CIV)
                    ecouteur.surCiv(r.copyOfRange(Taille.EN_TETE_CIV, Taille.EN_TETE_CIV + n))
                }
            }
            Canal.SON -> {
                val r = son.recevoir(d, t) ?: return
                if (r.size > Taille.EN_TETE_SON && r.typePaquet() == 0) {
                    derniereDonnee = t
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
        // CI-V muet alors que le son arrive (essai du 2026-12-01 : session précédente tuée sans rendre le jeton, le
        // poste envoie encore le CI-V à l'ancien client) : reprise de zéro, au plus une fois toutes les 30 s.
        if (etat == EtatClient.PRET && attenteCivDepuis >= 0 && t - attenteCivDepuis > civMuetMs &&
            (derniereRelanceCiv < 0 || t - derniereRelanceCiv >= ECART_RELANCE_CIV_MS)) {
            derniereRelanceCiv = t
            relancer(t, DETAIL_CIV_MUET)
        }
        // Réseau revenu : si l'ancienne session ne s'est pas manifestée dans les 2 s, on repart tout de suite (le
        // jeton rendu par la relance passe alors, et lève la réservation du poste : mesure D du 2026-12-01).
        if (etat == EtatClient.PRET) adieu = emptyList()
        if (adieu.isNotEmpty() && t < adieuJusqua && t >= prochainAdieu) {
            adieu.forEach(sortieAdieu)
            prochainAdieu = t + 5_000
        }
        val rev = reseauRevenuA
        if (rev != null && t - rev >= ATTENTE_RESEAU_REVENU_MS) {
            reseauRevenuA = null
            if ((etat == EtatClient.PRET || etat == EtatClient.ATTENTE_POSTE) && derniereVie() < rev) relancer(t)
        }
        verifierPret(t)
    }

    private var reseauRevenuA: Long? = null

    /**
     * Android signale un réseau de nouveau disponible. Si le poste se taisait, on lui laisse 2 s pour reprendre
     * l'ancienne session ; sinon reprise immédiate, sans attendre [perteLiaisonMs].
     */
    fun reseauRevenu(t: Long) {
        if (silenceMs(t) > ATTENTE_RESEAU_REVENU_MS) reseauRevenuA = t
        if (adieu.isNotEmpty()) prochainAdieu = t                     // adieux renvoyés tout de suite
    }

    /** Envoie une trame CI-V complète (FE FE … FD). */
    fun envoyerCiv(trame: ByteArray, t: Long): Boolean {
        if (etat != EtatClient.PRET) return false
        if (attenteCivDepuis < 0) attenteCivDepuis = t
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

    /**
     * Temps depuis le dernier signe de vie du poste. Prêt : dernière trame CI-V ou tranche de son reçue (le poste
     * envoie le son en continu et répond au scrutateur) — après l'abandon d'une session, ses flux peuvent encore
     * répondre aux pings alors que le CI-V est mort. Sinon : tout paquet reçu.
     */
    fun silenceMs(t: Long): Long {
        val dernier = derniereVie()
        return if (dernier < 0) t - t0 else t - dernier
    }

    private fun derniereVie(): Long =
        if (etat == EtatClient.PRET) maxOf(derniereDonnee, tPret)
        else maxOf(controle.dernierRecu, civ.dernierRecu, son.dernierRecu)

    /** Dernière DONNÉE reçue (trame CI-V ou son) : les pings et inactifs ne prouvent pas que le CI-V vit. */
    private var derniereDonnee = -1L

    /** Première trame CI-V envoyée depuis la dernière trame CI-V reçue (-1 : rien en attente). */
    private var attenteCivDepuis = -1L
    private var derniereRelanceCiv = -1L

    // « Adieux » de l'ancienne session (jeton rendu, au revoir) gardés après une reprise de zéro : renvoyés au retour
    // du réseau puis toutes les 5 s jusqu'à la nouvelle session (2 min au plus). Le poste lève alors sa réservation.
    private var captureAdieu: MutableList<Adieu>? = null
    private var adieu: List<Adieu> = emptyList()
    private var adieuJusqua = 0L
    private var prochainAdieu = 0L

    /** Envoi des adieux de l'ancienne session ; la couche UDP les fait partir des ANCIENS ports, vers les anciens ports du poste. */
    var sortieAdieu: (Adieu) -> Unit = { sortie(it.canal, it.donnees) }
    private var tPret = -1L

    /**
     * Le poste se tait depuis plus de [PERTE_LIAISON_MS] : liaison perdue (réseau coupé, poste éteint).
     * On repart de zéro, « es-tu là ? » toutes les 500 ms jusqu'au retour du poste.
     */
    private fun relancer(t: Long, detail: String = "liaison perdue, reconnexion") {
        // Mesures du 2026-12-01 (docs/essai-p0.md) : reprendre avec le même client bloque le poste (plus de CI-V
        // pendant des minutes) ; un client NEUF (nouvel identifiant, nouveaux ports) précédé d'une fermeture propre
        // de l'ancienne session est accepté tout de suite. On rend donc le jeton (au cas où le réseau serait revenu),
        // puis on repart sous une nouvelle identité ; la couche UDP change de ports ([surRelance]).
        // Mêmes adieux qu'une fermeture propre (mesure D : CI-V rendu en 0,9 s) : fermeture du CI-V, jeton rendu,
        // « au revoir » sur les trois flux.
        captureAdieu = mutableListOf()
        if (civOuvert) civ.envoyerSuivi(paquetOuvertureCiv(ouvrir = false), t)
        session.fermer(t)
        civ.fermer(); son.fermer(); controle.fermer()
        adieu = captureAdieu.orEmpty()
        captureAdieu = null
        adieuJusqua = t + 120_000
        prochainAdieu = t + 5_000
        sid = alea.nextInt()
        surRelance()
        civ.reinitialiser(sid)
        son.reinitialiser(sid)
        controle.reinitialiser(sid)
        civOuvert = false
        portCivPoste = 0
        portSonPoste = 0
        // seqCiv et seqSon CONTINUENT (essai du 2026-12-01) : après une session abandonnée, le poste ignore les trames
        // CI-V et le son dont la numérotation est « plus ancienne » que la sienne ; repartir à 0 rendait le CI-V
        // muet une dizaine de secondes après la reprise (état illisible, émission refusée).
        session = nouvelleSession()
        t0 = t
        attenteCivDepuis = -1L
        changer(EtatClient.CONNEXION, detail)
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
            tPret = t
            attenteCivDepuis = -1L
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
        const val ATTENTE_RESEAU_REVENU_MS = 2_000L
        /** Aucune réponse CI-V depuis ce délai alors que des trames partent : reprise de zéro. */
        const val CIV_MUET_MS = 10_000L
        const val ECART_RELANCE_CIV_MS = 30_000L
        /** Détail de l'état CONNEXION quand la reprise vient d'un CI-V muet (texte propre dans la session). */
        const val DETAIL_CIV_MUET = "CI-V muet, reconnexion"
    }
}
