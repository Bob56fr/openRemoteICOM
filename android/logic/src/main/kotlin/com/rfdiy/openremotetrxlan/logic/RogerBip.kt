// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Roger bip (lot L5 ter) : bip de fin envoyé dans le son d'émission à la fin VOULUE d'une émission (pour que les
 * correspondants sachent qu'on a fini). Son PCM 16 bits petit-boutiste mono, 8 kHz, tranches de 20 ms.
 */
enum class TypeRoger(val cle: String, val tonalites: List<Pair<Int, Int>>) {
    AUCUN("aucun", emptyList()),
    /** Un bip de 1 kHz, 150 ms. */
    COURT("court", listOf(1000 to 150)),
    /** Deux tons montants, 1 kHz puis 1,5 kHz, 100 ms chacun. */
    DEUX_TONS("deux_tons", listOf(1000 to 100, 1500 to 100)),
    ;

    /** Durée totale (ms) ; 20 ms de silence en tête pour séparer le bip de la voix. */
    val dureeMs: Long get() = if (tonalites.isEmpty()) 0 else 20L + tonalites.sumOf { it.second }

    companion object {
        fun deCle(c: String?) = entries.firstOrNull { it.cle == c } ?: AUCUN
    }
}

/** Fabrique le roger bip tranche par tranche ; après la fin, rend du silence. */
class GenerateurRoger(type: TypeRoger, private val frequence: Int = 8000, niveau: Double = 0.35) {
    private val echantillons: ShortArray

    init {
        val l = mutableListOf<Short>()
        repeat(frequence * 20 / 1000) { l += 0 }
        val amplitude = niveau * Short.MAX_VALUE
        val fondu = frequence * 5 / 1000                         // 5 ms de montée et de descente : pas de claquement
        for ((hz, ms) in type.tonalites) {
            val n = frequence * ms / 1000
            for (i in 0 until n) {
                val env = min(1.0, min(i, n - 1 - i).toDouble() / fondu)
                l += (amplitude * env * sin(2 * PI * hz * i / frequence)).toInt().toShort()
            }
        }
        echantillons = l.toShortArray()
    }

    private var position = 0
    val termine get() = position >= echantillons.size

    /** 20 ms de son (silence une fois le bip fini). */
    fun tranche(): ByteArray {
        val n = frequence / 50
        val out = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = if (position < echantillons.size) echantillons[position].toInt() else 0
            position++
            out[2 * i] = v.toByte()
            out[2 * i + 1] = (v shr 8).toByte()
        }
        return out
    }
}
