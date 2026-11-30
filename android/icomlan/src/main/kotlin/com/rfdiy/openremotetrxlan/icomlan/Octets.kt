// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan

// Lecture et écriture des champs des paquets (docs/protocole-icom-lan.md § 2) :
// en-tête commun en petit-boutiste, identifiants de session et champs internes en gros-boutiste.

internal fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF

internal fun ByteArray.le16(i: Int): Int = u8(i) or (u8(i + 1) shl 8)

internal fun ByteArray.be16(i: Int): Int = (u8(i) shl 8) or u8(i + 1)

internal fun ByteArray.le32(i: Int): Int = le16(i) or (le16(i + 2) shl 16)

internal fun ByteArray.be32(i: Int): Int = (be16(i) shl 16) or be16(i + 2)

internal fun ByteArray.ecrireLe16(i: Int, v: Int) {
    this[i] = v.toByte()
    this[i + 1] = (v ushr 8).toByte()
}

internal fun ByteArray.ecrireBe16(i: Int, v: Int) {
    this[i] = (v ushr 8).toByte()
    this[i + 1] = v.toByte()
}

internal fun ByteArray.ecrireLe32(i: Int, v: Int) {
    ecrireLe16(i, v)
    ecrireLe16(i + 2, v ushr 16)
}

internal fun ByteArray.ecrireBe32(i: Int, v: Int) {
    ecrireBe16(i, v ushr 16)
    ecrireBe16(i + 2, v)
}

/** Texte terminé par un zéro, sur au plus [taille] octets. */
internal fun ByteArray.texte(i: Int, taille: Int): String {
    val fin = (i until minOf(i + taille, size)).firstOrNull { this[it] == 0.toByte() } ?: minOf(i + taille, size)
    return String(this, i, fin - i, Charsets.ISO_8859_1)
}

internal fun ByteArray.ecrireTexte(i: Int, taille: Int, texte: String) {
    val b = texte.toByteArray(Charsets.ISO_8859_1)
    for (k in 0 until taille) this[i + k] = if (k < b.size) b[k] else 0
}

/** Écart de séquence sur 16 bits, de -32768 à 32767 : positif si [b] est après [a]. */
internal fun ecartSeq(a: Int, b: Int): Int {
    val d = (b - a) and 0xFFFF
    return if (d >= 0x8000) d - 0x10000 else d
}

fun ByteArray.hexa(): String = joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }
