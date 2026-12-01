// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.icomlan.civ.Civ

/**
 * Liste FERMÉE des commandes CI-V que l'application peut envoyer (CAHIER-DES-CHARGES.md § 5 et § 7).
 * Toute autre commande est refusée avant de partir. Le PTT (`1C 00 01`) n'est permis qu'à
 * [SecuriteEmission], qui passe [pttPermis].
 */
class ListeFermee(private val m: ModelePoste) {

    /** Lectures permises : commande sans donnée. */
    private val lectures: List<IntArray> = listOf(
        intArrayOf(0x03), intArrayOf(0x04), intArrayOf(0x0F), intArrayOf(0x1C, 0x00), intArrayOf(0x1C, 0x01), intArrayOf(0x1A, 0x06),
        intArrayOf(0x21, 0x00), intArrayOf(0x21, 0x01),
        intArrayOf(0x25, 0x00), intArrayOf(0x25, 0x01), intArrayOf(0x19, 0x00), intArrayOf(0x11),
        intArrayOf(0x14, 0x01), intArrayOf(0x14, 0x02), intArrayOf(0x14, 0x03), intArrayOf(0x14, 0x0A),
        intArrayOf(0x15, 0x01), intArrayOf(0x15, 0x02), intArrayOf(0x15, 0x11), intArrayOf(0x15, 0x12), intArrayOf(0x15, 0x13),
        intArrayOf(0x16, 0x02), intArrayOf(0x16, 0x22), intArrayOf(0x16, 0x40), intArrayOf(0x16, 0x41), intArrayOf(0x16, 0x46),
        intArrayOf(0x1A, 0x05, 0x00, m.menuDataOffMod), intArrayOf(0x1A, 0x05, 0x00, m.menuDataMod),
        intArrayOf(0x1A, 0x05, 0x00, m.menuNiveauLan), intArrayOf(0x1A, 0x05, 0x00, m.menuTot),
        intArrayOf(0x1A, 0x05, 0x00, m.menuAfSqlLan),
        // Spectre (lot L5)
        intArrayOf(0x27, 0x10), intArrayOf(0x27, 0x11), intArrayOf(0x27, 0x14, 0x00), intArrayOf(0x27, 0x15, 0x00),
        intArrayOf(0x27, 0x19, 0x00), intArrayOf(0x27, 0x1A, 0x00),
    )

    /** Rend vrai si [corps] (commande + données, sans FE FE … FD) peut partir. */
    fun permise(corps: ByteArray, pttPermis: Boolean = false): Boolean {
        val c = corps.map { it.toInt() and 0xFF }
        if (lectures.any { it.toList() == c }) return true
        fun commence(vararg p: Int) = c.size >= p.size && p.indices.all { c[it] == p[it] }
        return when {
            // Retour en réception : toujours permis. Émission : seulement par la sécurité d'émission.
            c == listOf(0x1C, 0x00, 0x00) -> true
            c == listOf(0x1C, 0x00, 0x01) -> pttPermis
            // Coupleur : seulement arrêt / en service ; « 02 » (lancer un accord) émet et n'est jamais envoyé.
            c == listOf(0x1C, 0x01, 0x00) || c == listOf(0x1C, 0x01, 0x01) -> true
            // RIT : marche / arrêt, décalage de réception ±150 Hz (2 octets BCD + signe)
            c == listOf(0x21, 0x01, 0x00) || c == listOf(0x21, 0x01, 0x01) -> true
            commence(0x21, 0x00) && c.size == 5 && bcdValide(corps, 2, 2) && c[4] in 0..1 &&
                Civ.lireDecalage(corps, 2) in -Radio.RIT_LIMIT_HZ..Radio.RIT_LIMIT_HZ -> true
            // Fréquence (5 octets BCD) et mode : réglages de réception, l'émission est vérifiée à part.
            commence(0x05) && c.size == 6 && bcdValide(corps, 1, 5) -> true
            commence(0x06) && c.size == 3 && c[1] in ModeCiv.PHONIE && c[2] in 1..3 -> true
            // Sortie d'un mode DATA (« Passer en USB ») : seulement vers DATA OFF.
            c == listOf(0x1A, 0x06, 0x00, 0x00) -> true
            // Split et duplex : seulement les couper.
            c == listOf(0x0F, 0x00) -> true
            // Niveaux de réception et puissance : 0000 à 0255
            (commence(0x14, 0x01) || commence(0x14, 0x02) || commence(0x14, 0x03) || commence(0x14, 0x0A)) &&
                c.size == 4 && bcdValide(corps, 2, 2) && Civ.lireNiveau(corps, 2) <= m.echellePuissance -> true
            // Préampli, atténuateur, NB, NR
            commence(0x16, 0x02) && c.size == 3 && c[2] in 0..2 -> true
            commence(0x11) && c.size == 2 && c[1] in listOf(0x00, 0x20) -> true
            (commence(0x16, 0x22) || commence(0x16, 0x40)) && c.size == 3 && c[2] in 0..1 -> true
            // Réglages à la connexion (§ 7)
            commence(0x16, 0x46) && c.size == 3 && c[2] in 0..1 -> true
            commence(0x1A, 0x05, 0x00, m.menuDataOffMod) && c.size == 5 && c[4] in 0..m.sourceMax -> true
            commence(0x1A, 0x05, 0x00, m.menuDataMod) && c.size == 5 && c[4] in 0..m.sourceMax -> true
            commence(0x1A, 0x05, 0x00, m.menuTot) && c.size == 5 && c[4] in m.totValeurs.keys -> true
            // Audio (lot L5 ter) : niveau de modulation LAN 0000 à 0255, AF SQL du son LAN
            commence(0x1A, 0x05, 0x00, m.menuNiveauLan) && c.size == 6 && bcdValide(corps, 4, 2) && Civ.lireNiveau(corps, 4) <= 255 -> true
            commence(0x1A, 0x05, 0x00, m.menuAfSqlLan) && c.size == 5 && c[4] in 0..1 -> true
            // Spectre (lot L5) : marche, sortie des données, mode, demi-largeur de la liste, vitesse, référence ±20 dB
            (commence(0x27, 0x10) || commence(0x27, 0x11)) && c.size == 3 && c[2] in 0..1 -> true
            commence(0x27, 0x14, 0x00) && c.size == 4 && c[3] in 0..3 -> true
            commence(0x27, 0x15, 0x00) && c.size == 8 && bcdValide(corps, 3, 5) && Civ.lireFrequence(corps, 3) in SpectreIcom.SPANS_HZ -> true
            commence(0x27, 0x1A, 0x00) && c.size == 4 && c[3] in 0..2 -> true
            commence(0x27, 0x19, 0x00) && c.size == 6 && bcdValide(corps, 3, 2) && c[5] in 0..1 &&
                (SpectreIcom.lireRef(corps)?.let { it in -20.0..20.0 } == true) -> true
            else -> false
        }
    }

    private fun bcdValide(b: ByteArray, debut: Int, n: Int) =
        (debut until debut + n).all { val o = b[it].toInt() and 0xFF; (o shr 4) <= 9 && (o and 0x0F) <= 9 }
}

/** Envoie les commandes CI-V après contrôle par la [ListeFermee]. */
class Commandeur(
    private val modele: ModelePoste,
    private val envoyer: (ByteArray) -> Boolean,
) {
    private val liste = ListeFermee(modele)
    var refusees = 0
        private set

    fun lire(vararg corps: Int): Boolean = envoyerCorps(ByteArray(corps.size) { corps[it].toByte() }, false)

    fun ecrire(corps: ByteArray): Boolean = envoyerCorps(corps, false)

    fun ecrire(vararg corps: Int): Boolean = ecrire(ByteArray(corps.size) { corps[it].toByte() })

    /** Réservé à [SecuriteEmission]. */
    internal fun pttUn(): Boolean = envoyerCorps(byteArrayOf(0x1C, 0x00, 0x01), true)

    fun pttZero(): Boolean = envoyerCorps(byteArrayOf(0x1C, 0x00, 0x00), false)

    private fun envoyerCorps(corps: ByteArray, ptt: Boolean): Boolean {
        if (!liste.permise(corps, ptt)) {
            refusees++
            return false
        }
        return envoyer(Civ.trame(modele.adresseCiv, corps))
    }
}
