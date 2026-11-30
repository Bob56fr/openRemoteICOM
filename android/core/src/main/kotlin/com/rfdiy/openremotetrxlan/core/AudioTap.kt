// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.core

import com.rfdiy.openremotetrxlan.logic.SpectrumAnalyser
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Prise du son REÇU du poste, pour le waterfall audio : échantillons 16 bits ramenés en mono
 * puis confiés à l'analyseur. Branchée seulement pendant que le waterfall est affiché ; n'a aucun effet sur l'écoute.
 */
class AudioTap {
    val analyser = SpectrumAnalyser()
    @Volatile var sampleRate = 48_000
        private set
    private var mono = FloatArray(0)

    /** Son reçu du poste (PCM 16 bits petit-boutiste, mono), confié à l'analyseur (lot L4). */
    fun pousser(pcm: ByteArray, rate: Int) {
        val frames = pcm.size / 2
        if (frames <= 0) return
        sampleRate = rate
        val b = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        if (mono.size < frames) mono = FloatArray(frames)
        for (f in 0 until frames) mono[f] = b.getShort(f * 2) / 32768f
        analyser.push(mono, frames)
    }
}
