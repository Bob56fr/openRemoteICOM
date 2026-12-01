// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.core

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import android.util.Log
import com.rfdiy.openremotetrxlan.logic.TamponGigue

/**
 * Son REÇU du poste (lot L4) : PCM 16 bits petit-boutiste mono, [frequence] Hz (16 kHz demandés au poste),
 * tranches de 20 ms. Le fil réseau appelle [ajouter] ; un fil de lecture à priorité audio vide le tampon
 * anti-gigue vers le haut-parleur (ou le casque, la voiture), et joue du silence s'il est vide.
 */
internal class SonReception(private val frequence: Int = 16_000) {
    private val tampon = TamponGigue()
    private val verrou = Object()
    @Volatile private var marche = false
    @Volatile var muet = false
    /** Gain du son reçu en dB (lot L5 ter : le poste n'a pas de niveau de sortie pour le LAN), écrêté à la pleine échelle. */
    @Volatile var gainDb = 0f
    /** Prise pour le waterfall audio (null = pas affiché). */
    @Volatile var prise: AudioTap? = null
    private var fil: Thread? = null

    private val octetsParTranche = frequence / 50 * 2

    /** Trous du tampon (le haut-parleur a manqué de son) depuis le démarrage. */
    val trous: Long get() = synchronized(verrou) { tampon.trous }

    private fun appliquerGain(pcm: ByteArray): ByteArray {
        val g = gainDb
        if (g == 0f) return pcm
        val f = Math.pow(10.0, g / 20.0)
        val out = ByteArray(pcm.size)
        for (i in 0 until pcm.size / 2) {
            val v = ((pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)).toShort()
            val w = (v * f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[2 * i] = w.toByte()
            out[2 * i + 1] = (w shr 8).toByte()
        }
        return out
    }

    fun demarrer() {
        if (marche) return
        marche = true
        fil = Thread({ boucle() }, "son-reception").apply { start() }
    }

    fun arreter() {
        marche = false
        fil?.join(500)
        fil = null
        synchronized(verrou) { tampon.vider() }
    }

    /** Fil réseau : ne bloque jamais. */
    fun ajouter(pcm: ByteArray) {
        prise?.pousser(pcm, frequence)
        synchronized(verrou) { tampon.ajouter(pcm) }
    }

    private fun boucle() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val min = AudioTrack.getMinBufferSize(frequence, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val piste = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(frequence).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
            )
            .setBufferSizeInBytes(maxOf(min, octetsParTranche * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        val silence = ByteArray(octetsParTranche)
        try {
            piste.play()
            while (marche) {
                val t = synchronized(verrou) { tampon.prendre() }
                val donnees = if (t == null || muet) silence else appliquerGain(t)
                piste.write(donnees, 0, donnees.size)            // bloquant : cadence le fil sur le haut-parleur
            }
        } finally {
            runCatching { piste.stop() }
            piste.release()
        }
    }
}

/**
 * Micro du téléphone (ou du casque Bluetooth en mode appel) vers le poste, lot L4 : PCM 16 bits mono
 * [frequence] Hz (8 kHz, comme RS-BA1), tranches de 20 ms passées à [surTranche] depuis le fil du micro.
 * Ouvert seulement pendant l'émission. Si le micro se tait, plus aucune tranche ne part : le chien de garde de
 * la sécurité d'émission (500 ms) remet le poste en réception.
 */
internal class SonEmission(private val frequence: Int = 8_000, private val surTranche: (ByteArray) -> Unit) {
    @Volatile private var marche = false
    private var fil: Thread? = null
    private val octetsParTranche = frequence / 50 * 2

    val ouvert get() = marche

    fun ouvrir() {
        if (marche) return
        marche = true
        fil = Thread({ boucle() }, "son-emission").apply { start() }
    }

    fun fermer() {
        marche = false
        fil?.join(500)
        fil = null
    }

    @SuppressLint("MissingPermission")                            // vérifiée avant la connexion (micro accordé)
    private fun boucle() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val min = AudioRecord.getMinBufferSize(frequence, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val micro = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, frequence, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, octetsParTranche * 4),
            )
        } catch (e: Exception) {
            Log.w("ORTRXlan", "micro : ouverture impossible", e)
            marche = false
            return                                                 // pas de micro : rien ne part, le chien de garde coupe
        }
        try {
            if (micro.state != AudioRecord.STATE_INITIALIZED) { Log.w("ORTRXlan", "micro : non initialisé"); return }
            micro.startRecording()
            Log.i("ORTRXlan", "micro : enregistrement démarré, appareil ${micro.routedDevice?.productName} (type ${micro.routedDevice?.type})")
            var premiere = true
            val tranche = ByteArray(octetsParTranche)
            while (marche) {
                var lus = 0
                while (lus < tranche.size && marche) {
                    val n = micro.read(tranche, lus, tranche.size - lus)
                    if (n <= 0) { Log.w("ORTRXlan", "micro : lecture en échec ($n)"); return }   // micro perdu : plus rien ne part
                    lus += n
                }
                if (lus == tranche.size) {
                    if (premiere) { Log.i("ORTRXlan", "micro : première tranche"); premiere = false }
                    surTranche(tranche.copyOf())
                }
            }
        } finally {
            marche = false
            runCatching { micro.stop() }
            micro.release()
        }
    }
}
