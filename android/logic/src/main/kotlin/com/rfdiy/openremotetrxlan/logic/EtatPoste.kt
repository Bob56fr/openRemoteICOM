// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.icomlan.civ.TrameCiv

/** Une valeur relue sur le poste, avec l'heure de sa lecture. */
data class Lu<T>(val valeur: T, val t: Long) {
    fun fraiche(maintenant: Long, maxMs: Long) = maintenant - t <= maxMs
}

/**
 * État du poste tel que RELU sur le poste (CAHIER-DES-CHARGES.md § 6.2, règles 7 et 8) : jamais supposé.
 * Mis à jour par les réponses CI-V et les envois spontanés (transceive).
 */
class EtatPoste(private val modele: ModelePoste) {
    var frequence: Lu<Long>? = null; private set
    var mode: Lu<Int>? = null; private set
    var filtre: Lu<Int>? = null; private set
    var modeData: Lu<Boolean>? = null; private set
    /** Commande 0F : 00 / 10 simplex, 01 split, 11 / 12 duplex. */
    var split: Lu<Int>? = null; private set
    var autreVfo: Lu<Long>? = null; private set
    var emission: Lu<Boolean>? = null; private set
    var puissance: Lu<Int>? = null; private set
    var vox: Lu<Int>? = null; private set
    private val menus = HashMap<Int, Lu<Int>>()

    // Affichage (lot L3) : mesures et réglages de réception, valeurs CI-V brutes (0 à 255, ou 0/1/2).
    var smetre: Lu<Int>? = null; private set
    var po: Lu<Int>? = null; private set
    var tos: Lu<Int>? = null; private set
    var alc: Lu<Int>? = null; private set
    var preampli: Lu<Int>? = null; private set
    var attenuateur: Lu<Int>? = null; private set
    var nb: Lu<Int>? = null; private set
    var nr: Lu<Int>? = null; private set
    var squelch: Lu<Int>? = null; private set
    /** 15 01 : squelch ouvert (01, le son passe) ou fermé (00), comme le voyant vert du poste. */
    var squelchOuvert: Lu<Boolean>? = null; private set
    /**
     * 1C 01 : coupleur d'antenne 0 arrêt, 1 en service, 2 accord en cours. Le poste ne dit pas l'échec : un accord
     * qui retombe sur « arrêt » sans passer par « en service » est compté comme un échec ([tunerEchec]).
     */
    var tuner: Lu<Int>? = null; private set
    var tunerEchec = false; private set
    /** 21 01 : RIT en service ; 21 00 : décalage de réception en Hz. */
    var rit: Lu<Boolean>? = null; private set
    var ritHz: Lu<Int>? = null; private set

    // Spectre du poste (lot L5) : marche, sortie des données, mode, demi-largeur, vitesse, niveau de référence.
    var scopeMarche: Lu<Boolean>? = null; private set
    var scopeSortie: Lu<Boolean>? = null; private set
    var scopeMode: Lu<Int>? = null; private set
    var scopeSpan: Lu<Long>? = null; private set
    var scopeVitesse: Lu<Int>? = null; private set
    var scopeRef: Lu<Double>? = null; private set

    fun menu(numero: Int): Lu<Int>? = menus[numero]
    val sourcePhonie get() = menus[modele.menuDataOffMod]
    val tot get() = menus[modele.menuTot]

    /** Applique une trame reçue du poste ; rend vrai si elle a changé quelque chose. */
    fun appliquer(trame: ByteArray, t: Long): Boolean {
        val tr = Civ.lire(trame) ?: return false
        if (tr.source != modele.adresseCiv || tr.estEcho()) return false
        return appliquer(tr, t)
    }

    private fun appliquer(tr: TrameCiv, t: Long): Boolean {
        val c = tr.corps
        fun u(i: Int) = c[i].toInt() and 0xFF
        when {
            // 03 : réponse de fréquence ; 00 : envoi spontané (transceive)
            (tr.commencePar(0x03) || tr.commencePar(0x00)) && c.size == 6 -> frequence = Lu(Civ.lireFrequence(c, 1), t)
            (tr.commencePar(0x04) || tr.commencePar(0x01)) && c.size >= 2 -> {
                mode = Lu(u(1), t)
                if (c.size >= 3) filtre = Lu(u(2), t)
            }
            tr.commencePar(0x1C, 0x00) && c.size == 3 -> emission = Lu(u(2) != 0, t)
            tr.commencePar(0x1A, 0x06) && c.size >= 3 -> modeData = Lu(u(2) != 0, t)
            tr.commencePar(0x0F) && c.size == 2 -> split = Lu(u(1), t)
            tr.commencePar(0x25, 0x00) && c.size == 7 -> frequence = Lu(Civ.lireFrequence(c, 2), t)
            tr.commencePar(0x25, 0x01) && c.size == 7 -> autreVfo = Lu(Civ.lireFrequence(c, 2), t)
            tr.commencePar(0x14, 0x0A) && c.size == 4 -> puissance = Lu(Civ.lireNiveau(c, 2), t)
            tr.commencePar(0x16, 0x46) && c.size == 3 -> vox = Lu(u(2), t)
            tr.commencePar(0x15, 0x02) && c.size == 4 -> smetre = Lu(Civ.lireNiveau(c, 2), t)
            tr.commencePar(0x21, 0x01) && c.size == 3 -> rit = Lu(c[2].toInt() != 0, t)
            tr.commencePar(0x21, 0x00) && c.size == 5 -> ritHz = Lu(Civ.lireDecalage(c, 2), t)
            tr.commencePar(0x1C, 0x01) && c.size == 3 -> {
                val v = c[2].toInt() and 0xFF
                val avant = tuner?.valeur
                tunerEchec = if (v == 0) tunerEchec || avant == 2 else false
                tuner = Lu(v, t)
            }
            tr.commencePar(0x15, 0x01) && c.size == 3 -> squelchOuvert = Lu(c[2].toInt() != 0, t)
            tr.commencePar(0x15, 0x11) && c.size == 4 -> po = Lu(Civ.lireNiveau(c, 2), t)
            tr.commencePar(0x15, 0x12) && c.size == 4 -> tos = Lu(Civ.lireNiveau(c, 2), t)
            tr.commencePar(0x15, 0x13) && c.size == 4 -> alc = Lu(Civ.lireNiveau(c, 2), t)
            tr.commencePar(0x14, 0x03) && c.size == 4 -> squelch = Lu(Civ.lireNiveau(c, 2), t)
            tr.commencePar(0x16, 0x02) && c.size == 3 -> preampli = Lu(u(2), t)
            tr.commencePar(0x16, 0x22) && c.size == 3 -> nb = Lu(u(2), t)
            tr.commencePar(0x16, 0x40) && c.size == 3 -> nr = Lu(u(2), t)
            tr.commencePar(0x11) && c.size == 2 -> attenuateur = Lu(u(1), t)
            tr.commencePar(0x27, 0x10) && c.size == 3 -> scopeMarche = Lu(u(2) != 0, t)
            tr.commencePar(0x27, 0x11) && c.size == 3 -> scopeSortie = Lu(u(2) != 0, t)
            tr.commencePar(0x27, 0x14, 0x00) && c.size == 4 -> scopeMode = Lu(u(3), t)
            tr.commencePar(0x27, 0x15, 0x00) && c.size == 8 -> scopeSpan = SpectreIcom.lireSpan(c)?.let { Lu(it, t) }
            tr.commencePar(0x27, 0x1A, 0x00) && c.size == 4 -> scopeVitesse = Lu(u(3), t)
            tr.commencePar(0x27, 0x19, 0x00) && c.size == 6 -> scopeRef = SpectreIcom.lireRef(c)?.let { Lu(it, t) }
            tr.commencePar(0x1A, 0x05, 0x00) && c.size == 5 -> menus[u(3)] = Lu(u(4), t)
            tr.commencePar(0x1A, 0x05, 0x00) && c.size == 6 -> menus[u(3)] = Lu(Civ.lireNiveau(c, 4), t)
            else -> return false
        }
        return true
    }

    /**
     * Fréquence d'ÉMISSION relue (split compris), ou null si elle n'est pas sûre : valeur absente ou trop
     * ancienne, duplex (décalage non géré en v1). Une fréquence illisible = émission refusée (§ 6.2, règle 7).
     */
    fun frequenceEmission(t: Long, fraicheurMs: Long): Long? {
        val s = split?.takeIf { it.fraiche(t, fraicheurMs) } ?: return null
        return when (s.valeur) {
            0x00, 0x10 -> frequence?.takeIf { it.fraiche(t, fraicheurMs) }?.valeur
            0x01 -> autreVfo?.takeIf { it.fraiche(t, fraicheurMs) }?.valeur
            else -> null
        }
    }

    /** Durée du TOT du poste en secondes (0 = OFF), ou null si illisible. */
    fun totSecondes(): Int? = tot?.let { modele.totValeurs[it.valeur] }

    /** Oublie tout (déconnexion) : rien de l'ancien état ne doit servir à autoriser une émission. */
    fun oublier() {
        frequence = null; mode = null; filtre = null; modeData = null; split = null; autreVfo = null
        emission = null; puissance = null; vox = null
        scopeMarche = null; scopeSortie = null; scopeMode = null; scopeSpan = null; scopeVitesse = null; scopeRef = null
        smetre = null; po = null; tos = null; alc = null; preampli = null; attenuateur = null; nb = null; nr = null; squelch = null
        squelchOuvert = null; tuner = null; tunerEchec = false; rit = null; ritHz = null
        menus.clear()
    }
}
