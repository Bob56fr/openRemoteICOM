// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.protocol.SpectrumFrame

/**
 * Spectre du poste par le CI-V (lot L5, manuel CI-V de l'IC-7300MK2 p. 24-25). Par le réseau, le poste envoie
 * chaque balayage en UNE trame `27 00` :
 *
 *     27 00 | 00 (VFO) | 01 (morceau) | 01 (nombre de morceaux) | mode | bas ou centre (5 o. BCD)
 *           | haut ou span (5 o. BCD) | hors plage (00/01) | 475 points de 0 à 160
 *
 * En mode centré, les deux champs de fréquence sont le centre et la demi-largeur (« span ±2,5 kHz »).
 */
object SpectreIcom {
    const val NIVEAU_MAX = 160
    val MODES = listOf("center", "fixed", "scroll_center", "scroll_fixed")
    val VITESSES = listOf("fast", "mid", "slow")
    /** Largeurs permises (Hz, demi-largeur), comme l'écran repris (HfScope.SPANS_HZ). */
    val SPANS_HZ = listOf(2500L, 5000L, 10_000L, 25_000L, 50_000L, 100_000L, 250_000L, 500_000L)

    /** Corps CI-V (après FE FE dest src) d'une trame 27 00 -> balayage, ou null (illisible, autre morceau). */
    fun lire(corps: ByteArray, seq: Long): SpectrumFrame? {
        if (corps.size < 16 || u(corps, 0) != 0x27 || u(corps, 1) != 0x00) return null
        val morceau = bcd(u(corps, 3))
        val total = bcd(u(corps, 4))
        if (morceau != 1 || total != 1) return null                   // par le réseau : tout en un seul morceau
        val mode = u(corps, 5)
        val a = frequence(corps, 6) ?: return null
        val b = Civ.lireFrequence(corps, 11)
        val horsPlage = u(corps, 16) == 1
        val points = if (corps.size > 17) corps.copyOfRange(17, corps.size) else ByteArray(0)
        val (bas, haut) = if (mode == 0 || mode == 2) (a - b) to (a + b) else a to b
        if (haut <= bas) return null
        return SpectrumFrame(mode, horsPlage, seq, bas.coerceAtLeast(0), haut, points)
    }

    /** Fréquence BCD de 5 octets ; le chiffre du gigahertz à F signale une valeur négative (manuel). */
    private fun frequence(c: ByteArray, debut: Int): Long? {
        val haut = u(c, debut + 4)
        if ((haut and 0x0F) == 0x0F) return -Civ.lireFrequence(byteArrayOf(c[debut], c[debut + 1], c[debut + 2], c[debut + 3], 0), 0)
        return Civ.lireFrequence(c, debut)
    }

    // ------------------------------------------------------------------ réglages : écriture

    fun commandeMode(mode: String): ByteArray? = MODES.indexOf(mode).takeIf { it >= 0 }?.let { b(0x27, 0x14, 0x00, it) }

    fun commandeSpan(hz: Long): ByteArray? = hz.takeIf { it in SPANS_HZ }?.let { b(0x27, 0x15, 0x00) + Civ.frequenceBcd(it) }

    fun commandeVitesse(v: String): ByteArray? = VITESSES.indexOf(v).takeIf { it >= 0 }?.let { b(0x27, 0x1A, 0x00, it) }

    /** Niveau de référence : -20 à +20 dB par pas de 0,5 dB (27 19 00 | dizaines-unités | dixièmes 0 | signe). */
    fun commandeRef(db: Double): ByteArray? {
        val demi = Math.round(db * 2)
        if (demi !in -40..40) return null
        val absDixiemes = Math.abs(demi) * 5                          // en dixièmes de dB
        val entier = (absDixiemes / 10).toInt()
        val dixieme = (absDixiemes % 10).toInt()
        return b(0x27, 0x19, 0x00, ((entier / 10) shl 4) or (entier % 10), dixieme shl 4, if (demi < 0) 1 else 0)
    }

    // ------------------------------------------------------------------ réglages : lecture des réponses

    fun lireRef(c: ByteArray): Double? {
        if (c.size < 6) return null
        val entier = bcd(u(c, 3))
        val dixieme = u(c, 4) shr 4
        val v = entier + dixieme / 10.0
        return if (u(c, 5) == 1) -v else v
    }

    fun lireSpan(c: ByteArray): Long? = if (c.size >= 8) Civ.lireFrequence(c, 3) else null

    private fun u(c: ByteArray, i: Int) = c[i].toInt() and 0xFF
    private fun bcd(o: Int) = (o shr 4) * 10 + (o and 0x0F)
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
}
