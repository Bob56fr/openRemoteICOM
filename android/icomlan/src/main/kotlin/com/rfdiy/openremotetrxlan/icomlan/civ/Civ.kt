// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan.civ

/** Trame CI-V décodée : FE FE destination source corps… FD (docs/protocole-icom-lan.md § 7). */
class TrameCiv(val destination: Int, val source: Int, val corps: ByteArray) {
    val commande get() = if (corps.isEmpty()) -1 else corps[0].toInt() and 0xFF

    /** Par le réseau, le poste renvoie l'écho de chaque commande (§ 9.1) : à ignorer. */
    fun estEcho(controleur: Int = Civ.CONTROLEUR) = source == controleur

    val estOk get() = corps.size == 1 && commande == Civ.OK
    val estRefus get() = corps.size == 1 && commande == Civ.NG

    /** Vrai si le corps commence par [prefixe] (commande et sous-commandes). */
    fun commencePar(vararg prefixe: Int): Boolean =
        corps.size >= prefixe.size && prefixe.indices.all { (corps[it].toInt() and 0xFF) == prefixe[it] }

    /** Données après les [n] premiers octets du corps. */
    fun donnees(n: Int): ByteArray = if (corps.size <= n) ByteArray(0) else corps.copyOfRange(n, corps.size)
}

object Civ {
    const val CONTROLEUR = 0xE0
    const val OK = 0xFB
    const val NG = 0xFA

    fun trame(adresse: Int, vararg corps: Int, source: Int = CONTROLEUR): ByteArray =
        byteArrayOf(0xFE.toByte(), 0xFE.toByte(), adresse.toByte(), source.toByte()) +
            ByteArray(corps.size) { corps[it].toByte() } + byteArrayOf(0xFD.toByte())

    fun trame(adresse: Int, corps: ByteArray, source: Int = CONTROLEUR): ByteArray =
        byteArrayOf(0xFE.toByte(), 0xFE.toByte(), adresse.toByte(), source.toByte()) + corps + byteArrayOf(0xFD.toByte())

    /** Décode une trame complète ; null si elle est mal formée. */
    fun lire(t: ByteArray): TrameCiv? {
        if (t.size < 6) return null
        if (t[0] != 0xFE.toByte() || t[1] != 0xFE.toByte() || t[t.size - 1] != 0xFD.toByte()) return null
        return TrameCiv(t[2].toInt() and 0xFF, t[3].toInt() and 0xFF, t.copyOfRange(4, t.size - 1))
    }

    /** Fréquence en hertz sur 5 octets BCD, chiffres de poids faible d'abord. */
    fun frequenceBcd(hz: Long): ByteArray {
        require(hz in 0..9_999_999_999L)
        var v = hz
        return ByteArray(5) {
            val bas = (v % 10).toInt(); v /= 10
            val haut = (v % 10).toInt(); v /= 10
            ((haut shl 4) or bas).toByte()
        }
    }

    fun lireFrequence(b: ByteArray, debut: Int = 0): Long {
        var hz = 0L
        var facteur = 1L
        for (i in 0 until 5) {
            val o = b[debut + i].toInt() and 0xFF
            hz += (o and 0x0F) * facteur
            facteur *= 10
            hz += (o shr 4) * facteur
            facteur *= 10
        }
        return hz
    }

    /** Valeur 0 à 9999 sur 2 octets BCD, poids fort d'abord (niveaux « 0255 »). */
    fun niveauBcd(v: Int): ByteArray {
        require(v in 0..9999)
        return byteArrayOf((((v / 1000) shl 4) or ((v / 100) % 10)).toByte(), ((((v / 10) % 10) shl 4) or (v % 10)).toByte())
    }

    fun lireNiveau(b: ByteArray, debut: Int = 0): Int {
        fun d(o: Int) = ((o shr 4) * 10) + (o and 0x0F)
        return d(b[debut].toInt() and 0xFF) * 100 + d(b[debut + 1].toInt() and 0xFF)
    }

    /**
     * Décalage du clarifieur (21 00) : 2 octets BCD, unités d'abord (10 Hz / 1 Hz, puis 1 kHz / 100 Hz), puis le signe
     * (00 positif, 01 négatif). ±9999 Hz au plus.
     */
    fun decalageBcd(hz: Int): ByteArray {
        val v = kotlin.math.abs(hz).coerceAtMost(9999)
        fun b(x: Int) = (((x / 10) shl 4) or (x % 10)).toByte()
        return byteArrayOf(b(v % 100), b(v / 100), if (hz < 0) 1 else 0)
    }

    /** Lit le décalage écrit par [decalageBcd] à partir de [debut]. */
    fun lireDecalage(b: ByteArray, debut: Int): Int {
        fun d(o: Byte) = ((o.toInt() shr 4) and 0x0F) * 10 + (o.toInt() and 0x0F)
        val v = d(b[debut]) + d(b[debut + 1]) * 100
        return if (b[debut + 2].toInt() == 1) -v else v
    }
}


/** Commandes CI-V utilisées en L1 (lecture), IC-7300MK2 (§ 7.3). Les écritures permises viendront en L2 (liste fermée). */
object CommandesCiv {
    val FREQUENCE = intArrayOf(0x03)
    val MODE = intArrayOf(0x04)
    val ETAT_EMISSION = intArrayOf(0x1C, 0x00)
    val MODE_DATA = intArrayOf(0x1A, 0x06)
    val DATA_OFF_MOD = intArrayOf(0x1A, 0x05, 0x00, 0x84)
    val DATA_MOD = intArrayOf(0x1A, 0x05, 0x00, 0x85)
    val NIVEAU_LAN = intArrayOf(0x1A, 0x05, 0x00, 0x83)
    val TOT = intArrayOf(0x1A, 0x05, 0x00, 0x32)
    val VOX = intArrayOf(0x16, 0x46)
    val IDENTITE = intArrayOf(0x19, 0x00)
    val PUISSANCE = intArrayOf(0x14, 0x0A)
}
