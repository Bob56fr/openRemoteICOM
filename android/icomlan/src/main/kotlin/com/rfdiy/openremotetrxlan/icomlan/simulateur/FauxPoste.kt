// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan.simulateur

import com.rfdiy.openremotetrxlan.icomlan.Canal
import com.rfdiy.openremotetrxlan.icomlan.Cote
import com.rfdiy.openremotetrxlan.icomlan.EtatFlux
import com.rfdiy.openremotetrxlan.icomlan.Masquage
import com.rfdiy.openremotetrxlan.icomlan.Nature
import com.rfdiy.openremotetrxlan.icomlan.Taille
import com.rfdiy.openremotetrxlan.icomlan.TransportFlux
import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.icomlan.ecrireBe16
import com.rfdiy.openremotetrxlan.icomlan.ecrireBe32
import com.rfdiy.openremotetrxlan.icomlan.ecrireLe16
import com.rfdiy.openremotetrxlan.icomlan.ecrireTexte
import com.rfdiy.openremotetrxlan.icomlan.le16
import com.rfdiy.openremotetrxlan.icomlan.u8
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Comportement du faux poste. Les valeurs par défaut reproduisent ce qui a été mesuré sur l'IC-7300MK2
 * le 2026-11-30 (docs/protocole-icom-lan.md § 9, docs/essai-p0.md).
 */
class ComportementFauxPoste(
    var compte: String = "essai",
    var motDePasse: String = "essai",
    var nom: String = "Faux 7300MK2",
    var adresseCiv: Int = 0xB6,
    /** Nom de l'ordinateur qui occupe déjà le poste, ou null. */
    var occupePar: String? = null,
    /** Refuse la demande de flux (ancienne session encore réservée) : erreur `ff ff ff fd`. */
    var refuserFlux: Boolean = false,
    /**
     * Client muet abandonné après ce délai. Mesuré : 14,7 s pour RS-BA1 tué (ports fermés), au moins 25 s pour une
     * coupure réseau (2026-12-01).
     */
    var abandonSessionMs: Long = 30_000,
    /** Après un abandon, flux refusés aux nouveaux clients pendant ce délai (mesuré : ~66 s), sauf jeton rendu. */
    var reservationMs: Long = 66_000,
    /** TOT du poste ; mesuré : l'émission continue jusqu'à lui, même après l'abandon de la session. */
    var totMs: Long = 180_000,
    var emissionParReseau: Boolean = true,
    /**
     * CI-V muet (ni écho ni réponse) alors que le son continue : vu le 2026-12-01 après un client tué sans rendre le
     * jeton, le poste envoyait encore le CI-V à l'ancien client.
     */
    var civMuet: Boolean = false,
)

/**
 * Faux poste Icom pour les tests, sans réseau ni horloge, comme [com.rfdiy.openremotetrxlan.icomlan.ClientIcom].
 * Il gère un seul client à la fois. Ports annoncés : [portCiv], [portSon].
 */
class FauxPoste(
    val comportement: ComportementFauxPoste = ComportementFauxPoste(),
    private val sortie: (Canal, ByteArray) -> Unit,
    alea: Random = Random(1),
    val portCiv: Int = 50002,
    val portSon: Int = 50003,
) {
    val controle = TransportFlux("poste contrôle", alea.nextInt(), Cote.POSTE, { sortie(Canal.CONTROLE, it) })
    val civ = TransportFlux("poste CI-V", alea.nextInt(), Cote.POSTE, { sortie(Canal.CIV, it) })
    val son = TransportFlux("poste son", alea.nextInt(), Cote.POSTE, { sortie(Canal.SON, it) }, inactifs = false)

    // État radio observable par les tests
    var frequence = 28_429_580L
    var mode = 0x05
    var filtre = 0x01
    var emission = false
        private set
    var debutEmission = 0L
        private set
    var vox = 0
    var autreVfo = 28_500_000L
    /** Valeur de la commande 0F : 00 simplex, 01 split, 11 / 12 duplex. */
    var split = 0x00
    var modeData = false
    /** Réglages de réception : 16 02 préampli, 16 22 NB, 16 40 NR ; 11 atténuateur ; 14 03 squelch. */
    val fonctions16 = mutableMapOf(0x02 to 0, 0x22 to 0, 0x40 to 0)
    var attenuateur = 0x00
    var squelch = 0
    /** S-mètre (15 02) : 120 = S9. */
    var smetre = 60
    /** Coupleur d'antenne (1C 01) : 0 arrêt, 1 en service, 2 accord en cours. */
    var tuner = 0
    /** RIT (21 01) et son décalage en Hz (21 00). */
    var rit = false
    var ritHz = 0

    // Spectre (27 xx) : marche, sortie, mode (0 centré), demi-largeur, vitesse, référence (dixièmes de dB, signe)
    var scopeMarche = false
    var scopeSortie = false
    var scopeMode = 0
    var scopeSpan = 25_000L
    var scopeVitesse = 1
    var scopeRef = byteArrayOf(0x00, 0x00, 0x00)
    var balayagesEnvoyes = 0
        private set
    private var dernierBalayage = 0L
    /** Heure du dernier son d'émission reçu du client (-1 : jamais). */
    var dernierSonRecu = -1L
        private set
    /** Son d'émission reçu du client : octets et crête (tests de la rediffusion). */
    var octetsSonRecus = 0L
    var creteSonRecu = 0
    val menus = mutableMapOf(0x84 to 4, 0x85 to 1, 0x83 to 255, 0x89 to 1, 0x32 to 1, 0x80 to 0)
    var puissance = 255
    val tramesRecues = mutableListOf<ByteArray>()

    var identifie = false
        private set
    var fluxAccordes = false
        private set
    var jetonRendu = false
        private set
    var sessionsAbandonnees = 0
        private set

    private var jeton = ByteArray(4)
    private var reserveJusqua = Long.MIN_VALUE
    private var jetonAbandonne: ByteArray? = null
    private var demande = ByteArray(2)
    private var interne = 1
    private var seqSon = 0
    private var dernierSon = 0L
    private var phase = 0.0

    fun recevoir(canal: Canal, d: ByteArray, t: Long) {
        when (canal) {
            Canal.CONTROLE -> controle.recevoir(d, t)?.let { session(it, t) }
            Canal.CIV -> civ.recevoir(d, t)?.let { trameCiv(it, t) }
            Canal.SON -> son.recevoir(d, t)?.let {
                if (it.size > Taille.EN_TETE_SON) {
                    dernierSonRecu = t
                    octetsSonRecus += it.size - Taille.EN_TETE_SON
                    var i = Taille.EN_TETE_SON
                    while (i + 1 < it.size) {
                        val v = (it[i].toInt() and 0xFF) or (it[i + 1].toInt() shl 8)
                        creteSonRecu = maxOf(creteSonRecu, kotlin.math.abs(v.toShort().toInt()))
                        i += 2
                    }
                }
            }
        }
    }

    fun tic(t: Long) {
        controle.tic(t)
        civ.tic(t)
        son.tic(t)
        if (emission && t - debutEmission >= comportement.totMs) emission = false
        if (fluxAccordes) {
            val dernier = maxOf(controle.dernierRecu, civ.dernierRecu, son.dernierRecu)
            if (t - dernier >= comportement.abandonSessionMs) abandonner(t)
        }
        if (fluxAccordes && scopeMarche && scopeSortie && civ.etat == EtatFlux.OUVERT && t - dernierBalayage >= 100) {
            envoyerBalayage(t)
            dernierBalayage = t
        }
        if (fluxAccordes && son.etat == EtatFlux.OUVERT && t - dernierSon >= 20) {
            envoyerSon(t)
            dernierSon = t
        }
    }

    /** Émission lancée depuis la façade du poste (ou par un autre logiciel). */
    fun emettreDepuisLaFacade(t: Long) {
        emission = true
        debutEmission = t
    }

    /** Ce que fait le vrai poste quand le client se tait : il lâche la session mais PAS l'émission. */
    private fun abandonner(t: Long) {
        reserveJusqua = t + comportement.reservationMs
        jetonAbandonne = jeton.copyOf()
        fluxAccordes = false
        identifie = false
        sessionsAbandonnees++
        civ.fermer()
        son.fermer()
    }

    private fun session(d: ByteArray, t: Long) {
        when (d.size) {
            Taille.IDENTIFICATION -> {
                demande = d.copyOfRange(0x1A, 0x1C)
                val ok = d.copyOfRange(0x40, 0x50).contentEquals(Masquage.masquer(comportement.compte)) &&
                    d.copyOfRange(0x50, 0x60).contentEquals(Masquage.masquer(comportement.motDePasse))
                val r = reponse(Taille.REPONSE_IDENTIFICATION, 0x00)
                if (ok) {
                    jeton = Random.nextBytes(4)
                    jeton.copyInto(r, 0x1C)
                    r.ecrireTexte(0x40, 16, "FTTH")
                    identifie = true
                    jetonRendu = false
                } else {
                    r.ecrireBe32(0x30, -2)
                }
                controle.envoyerSuivi(r, t)
            }
            Taille.JETON -> {
                val nature = d.u8(0x15)
                val r = reponse(Taille.JETON, nature)
                controle.envoyerSuivi(r, t)
                when (nature) {
                    Nature.CONFIRMER_JETON -> {
                        controle.envoyerSuivi(capacites(), t)
                        controle.envoyerSuivi(occupation(), t)
                    }
                    Nature.RENDRE_JETON -> {
                        // L'ancienne session rend son jeton : la réservation tombe (mesure D du 2026-12-01).
                        val rendu = d.copyOfRange(0x1C, 0x20)
                        if (jetonAbandonne?.contentEquals(rendu) == true) reserveJusqua = Long.MIN_VALUE
                        if (rendu.contentEquals(jeton)) {                  // la session en cours se ferme
                            jetonRendu = true
                            identifie = false
                            fluxAccordes = false
                        }
                    }
                    Nature.RENDRE_FLUX -> fluxAccordes = false
                }
            }
            Taille.FLUX -> {
                val r = reponse(Taille.ETAT, Nature.DEMANDE_FLUX)
                if (comportement.refuserFlux || comportement.occupePar != null || !identifie || t < reserveJusqua) {
                    r.ecrireBe32(0x30, -3)
                } else {
                    r.ecrireBe16(0x42, portCiv)
                    r.ecrireBe16(0x46, portSon)
                    fluxAccordes = true
                }
                controle.envoyerSuivi(r, t)
                controle.envoyerSuivi(occupation(), t)
            }
        }
    }

    private fun reponse(longueur: Int, nature: Int): ByteArray {
        val r = controle.paquet(longueur)
        r.ecrireBe32(0x10, longueur - 0x10)
        r[0x14] = 2
        r[0x15] = nature.toByte()
        r.ecrireBe16(0x16, interne++)
        demande.copyInto(r, 0x1A)
        jeton.copyInto(r, 0x1C)
        return r
    }

    private fun capacites(): ByteArray {
        val r = reponse(Taille.CAPACITES, 0x02)
        r[0x40] = 0
        r[0x41] = 1
        val b = 0x42
        r[b + 0x07] = 0x10
        r[b + 0x08] = 0x80.toByte()
        byteArrayOf(0x00, 0x90.toByte(), 0xC7.toByte(), 0x16, 0x99.toByte(), 0x10).copyInto(r, b + 0x0A)
        r.ecrireTexte(b + 0x10, 32, comportement.nom)
        r.ecrireTexte(b + 0x30, 32, "ICOM_VAUDIO")
        r[b + 0x52] = comportement.adresseCiv.toByte()
        r.ecrireBe16(b + 0x53, 0x018B)
        r.ecrireBe16(b + 0x55, if (comportement.emissionParReseau) 0x018B else 0)
        r.ecrireBe32(b + 0x5A, 19200)
        return r
    }

    private fun occupation(): ByteArray {
        val r = reponse(Taille.FLUX, 0x00)
        r[0x14] = 3
        r.ecrireTexte(0x40, 32, comportement.nom)
        val autre = comportement.occupePar
        if (autre != null) {
            r[0x60] = 1
            r.ecrireTexte(0x64, 16, autre)
            byteArrayOf(192.toByte(), 168.toByte(), 1, 50).copyInto(r, 0x84)
        } else if (fluxAccordes) {
            r[0x60] = 1
        }
        return r
    }

    private fun trameCiv(d: ByteArray, t: Long) {
        if (d.size <= Taille.EN_TETE_CIV || d.u8(0x10) != 0xC1) return
        if (civ.etat != EtatFlux.OUVERT) return                       // session abandonnée : plus de CI-V
        if (comportement.civMuet) return
        val n = minOf(d.le16(0x11), d.size - Taille.EN_TETE_CIV)
        val brute = d.copyOfRange(Taille.EN_TETE_CIV, Taille.EN_TETE_CIV + n)
        tramesRecues += brute
        envoyerCiv(brute, t) // écho, comme le vrai poste
        val tr = Civ.lire(brute) ?: return
        if (tr.destination != comportement.adresseCiv) return
        val c = tr.corps.map { it.toInt() and 0xFF }
        val reponse: ByteArray = when {
            c == listOf(0x03) -> byteArrayOf(0x03) + Civ.frequenceBcd(frequence)
            c == listOf(0x04) -> byteArrayOf(0x04, mode.toByte(), filtre.toByte())
            c == listOf(0x1C, 0x00) -> byteArrayOf(0x1C, 0x00, if (emission) 1 else 0)
            c.size == 3 && c[0] == 0x1C && c[1] == 0x00 -> {
                val avant = emission
                emission = c[2] == 1
                if (emission && !avant) debutEmission = t
                byteArrayOf(Civ.OK.toByte())
            }
            c == listOf(0x1A, 0x06) -> byteArrayOf(0x1A, 0x06, if (modeData) 1 else 0, if (modeData) 1 else 0)
            c.size == 4 && c[0] == 0x1A && c[1] == 0x06 -> {
                modeData = c[2] != 0
                byteArrayOf(Civ.OK.toByte())
            }
            c == listOf(0x0F) -> byteArrayOf(0x0F, split.toByte())
            c.size == 2 && c[0] == 0x0F -> {
                split = c[1]
                byteArrayOf(Civ.OK.toByte())
            }
            c == listOf(0x25, 0x00) -> byteArrayOf(0x25, 0x00) + Civ.frequenceBcd(frequence)
            c == listOf(0x25, 0x01) -> byteArrayOf(0x25, 0x01) + Civ.frequenceBcd(autreVfo)
            c.size == 6 && c[0] == 0x05 -> {
                frequence = Civ.lireFrequence(tr.corps, 1)
                byteArrayOf(Civ.OK.toByte())
            }
            c.size == 3 && c[0] == 0x06 -> {
                mode = c[1]
                filtre = c[2]
                byteArrayOf(Civ.OK.toByte())
            }
            c.size == 3 && c[0] == 0x16 && c[1] == 0x46 -> {
                vox = c[2]
                byteArrayOf(Civ.OK.toByte())
            }
            c.size == 4 && c[0] == 0x1A && c[1] == 0x05 && c[2] == 0x00 && menus.containsKey(c[3]) ->
                byteArrayOf(0x1A, 0x05, 0x00, c[3].toByte()) + valeurMenu(c[3])
            c.size >= 5 && c[0] == 0x1A && c[1] == 0x05 && c[2] == 0x00 && menus.containsKey(c[3]) -> {
                menus[c[3]] = if (c.size == 5) c[4] else Civ.lireNiveau(tr.corps, 4)
                byteArrayOf(Civ.OK.toByte())
            }
            c == listOf(0x16, 0x46) -> byteArrayOf(0x16, 0x46, vox.toByte())
            c == listOf(0x14, 0x0A) -> byteArrayOf(0x14, 0x0A) + Civ.niveauBcd(puissance)
            c.size == 4 && c[0] == 0x14 && c[1] == 0x0A -> {
                puissance = Civ.lireNiveau(tr.corps, 2)
                byteArrayOf(Civ.OK.toByte())
            }
            c == listOf(0x19, 0x00) -> byteArrayOf(0x19, 0x00, comportement.adresseCiv.toByte())
            c.size == 2 && c[0] == 0x16 && fonctions16.containsKey(c[1]) -> byteArrayOf(0x16, c[1].toByte(), fonctions16[c[1]]!!.toByte())
            c.size == 3 && c[0] == 0x16 && fonctions16.containsKey(c[1]) -> {
                fonctions16[c[1]] = c[2]
                byteArrayOf(Civ.OK.toByte())
            }
            c == listOf(0x27, 0x10) -> byteArrayOf(0x27, 0x10, if (scopeMarche) 1 else 0)
            c == listOf(0x27, 0x11) -> byteArrayOf(0x27, 0x11, if (scopeSortie) 1 else 0)
            c.size == 3 && c[0] == 0x27 && c[1] == 0x10 -> { scopeMarche = c[2] == 1; byteArrayOf(Civ.OK.toByte()) }
            c.size == 3 && c[0] == 0x27 && c[1] == 0x11 -> { scopeSortie = c[2] == 1; byteArrayOf(Civ.OK.toByte()) }
            c == listOf(0x27, 0x14, 0x00) -> byteArrayOf(0x27, 0x14, 0x00, scopeMode.toByte())
            c.size == 4 && c[0] == 0x27 && c[1] == 0x14 -> { scopeMode = c[3]; byteArrayOf(Civ.OK.toByte()) }
            c == listOf(0x27, 0x15, 0x00) -> byteArrayOf(0x27, 0x15, 0x00) + Civ.frequenceBcd(scopeSpan)
            c.size == 8 && c[0] == 0x27 && c[1] == 0x15 -> { scopeSpan = Civ.lireFrequence(tr.corps, 3); byteArrayOf(Civ.OK.toByte()) }
            c == listOf(0x27, 0x1A, 0x00) -> byteArrayOf(0x27, 0x1A, 0x00, scopeVitesse.toByte())
            c.size == 4 && c[0] == 0x27 && c[1] == 0x1A -> { scopeVitesse = c[3]; byteArrayOf(Civ.OK.toByte()) }
            c == listOf(0x27, 0x19, 0x00) -> byteArrayOf(0x27, 0x19, 0x00) + scopeRef
            c.size == 6 && c[0] == 0x27 && c[1] == 0x19 -> { scopeRef = tr.corps.copyOfRange(3, 6); byteArrayOf(Civ.OK.toByte()) }
            c == listOf(0x11) -> byteArrayOf(0x11, attenuateur.toByte())
            c.size == 2 && c[0] == 0x11 -> {
                attenuateur = c[1]
                byteArrayOf(Civ.OK.toByte())
            }
            c == listOf(0x14, 0x03) -> byteArrayOf(0x14, 0x03) + Civ.niveauBcd(squelch)
            c.size == 4 && c[0] == 0x14 && c[1] == 0x03 -> {
                squelch = Civ.lireNiveau(tr.corps, 2)
                byteArrayOf(Civ.OK.toByte())
            }
            c == listOf(0x15, 0x02) -> byteArrayOf(0x15, 0x02) + Civ.niveauBcd(if (emission) 0 else smetre)
            // Squelch ouvert quand le signal dépasse le seuil (modèle simple du poste).
            c == listOf(0x1C, 0x01) -> byteArrayOf(0x1C, 0x01, tuner.toByte())
            c.size == 3 && c[0] == 0x1C && c[1] == 0x01 -> { tuner = c[2]; byteArrayOf(Civ.OK.toByte()) }
            c == listOf(0x21, 0x01) -> byteArrayOf(0x21, 0x01, if (rit) 1 else 0)
            c.size == 3 && c[0] == 0x21 && c[1] == 0x01 -> { rit = c[2] != 0; byteArrayOf(Civ.OK.toByte()) }
            c == listOf(0x21, 0x00) -> byteArrayOf(0x21, 0x00) + Civ.decalageBcd(ritHz)
            c.size == 5 && c[0] == 0x21 && c[1] == 0x00 -> { ritHz = Civ.lireDecalage(tr.corps, 2); byteArrayOf(Civ.OK.toByte()) }
            c == listOf(0x15, 0x01) -> byteArrayOf(0x15, 0x01, if (!emission && smetre >= squelch) 0x01 else 0x00)
            c.size == 2 && c[0] == 0x15 && c[1] in listOf(0x11, 0x12, 0x13) ->
                byteArrayOf(0x15, c[1].toByte()) + Civ.niveauBcd(if (!emission) 0 else when (c[1]) { 0x11 -> 100; 0x12 -> 20; else -> 30 })
            else -> byteArrayOf(Civ.NG.toByte())
        }
        envoyerCiv(Civ.trame(Civ.CONTROLEUR, reponse, source = comportement.adresseCiv), t)
    }

    private fun valeurMenu(m: Int): ByteArray =
        if (m == 0x83) Civ.niveauBcd(menus[m]!!) else byteArrayOf(menus[m]!!.toByte())

    private fun envoyerCiv(trame: ByteArray, t: Long) {
        if (civ.etat != EtatFlux.OUVERT) return
        val d = civ.paquet(Taille.EN_TETE_CIV + trame.size)
        d[0x10] = 0xC1.toByte()
        d.ecrireLe16(0x11, trame.size)                               // jusqu'à ~500 octets (spectre)
        trame.copyInto(d, Taille.EN_TETE_CIV)
        civ.envoyerSuivi(d, t)
    }

    /** Un balayage en une trame 27 00, comme le vrai poste par le réseau : centré, un « signal » à +5 kHz. */
    private fun envoyerBalayage(t: Long) {
        val points = ByteArray(475) { i -> (if (i in 280..285) 120 else 20 + (i * 7 + balayagesEnvoyes) % 9).toByte() }
        val corps = byteArrayOf(0x27, 0x00, 0x00, 0x01, 0x01, scopeMode.toByte()) +
            Civ.frequenceBcd(frequence) + Civ.frequenceBcd(scopeSpan) + byteArrayOf(0x00) + points
        envoyerCiv(Civ.trame(Civ.CONTROLEUR, corps, source = comportement.adresseCiv), t)
        balayagesEnvoyes++
    }

    /** 20 ms de son à 16 kHz, 16 bits petit-boutiste : un sinus à 1 kHz, pour vérifier la chaîne du son. */
    private fun envoyerSon(t: Long) {
        val ech = 320
        val d = son.paquet(Taille.EN_TETE_SON + ech * 2)
        d[0x10] = 0x81.toByte()
        d[0x11] = 0x01
        d.ecrireBe16(0x12, seqSon)
        seqSon = (seqSon + 1) and 0xFFFF
        d.ecrireBe16(0x16, ech * 2)
        for (i in 0 until ech) {
            val v = (8000 * sin(phase)).toInt()
            phase += 2 * PI * 1000 / 16000
            d[Taille.EN_TETE_SON + 2 * i] = v.toByte()
            d[Taille.EN_TETE_SON + 2 * i + 1] = (v shr 8).toByte()
        }
        son.envoyerSuivi(d, t)
    }
}
