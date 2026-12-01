// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.core

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Sonde de gel (diagnostic, 2026-12-01) : si le fil de l'écran ne répond plus depuis 3 s, ou si le fil de la liaison
 * avec le poste ne fait plus son tic depuis 2 s, la pile de ce fil est écrite dans le journal (étiquette ORTRXlan),
 * une fois par gel. Ne touche à rien d'autre.
 */
internal object SondeGel {
    @Volatile private var ecran = SystemClock.elapsedRealtime()
    @Volatile private var tic = 0L
    @Volatile private var filLiaison: Thread? = null
    @Volatile private var demarree = false
    private val principal = Handler(Looper.getMainLooper())

    fun demarrer() {
        if (demarree) return
        demarree = true
        Thread({
            var ecranSignale = false
            var liaisonSignale = false
            while (true) {
                principal.post { ecran = SystemClock.elapsedRealtime() }
                try { Thread.sleep(1000) } catch (e: InterruptedException) { return@Thread }
                val t = SystemClock.elapsedRealtime()
                val gelEcran = t - ecran
                if (gelEcran > 3000 && !ecranSignale) {
                    ecranSignale = true
                    Log.e("ORTRXlan", "GEL écran depuis $gelEcran ms :\n" + pile(Looper.getMainLooper().thread))
                } else if (gelEcran <= 3000) ecranSignale = false
                val f = filLiaison
                val gelLiaison = if (tic > 0) t - tic else 0
                if (f != null && gelLiaison > 2000 && !liaisonSignale) {
                    liaisonSignale = true
                    Log.e("ORTRXlan", "GEL liaison depuis $gelLiaison ms :\n" + pile(f))
                } else if (gelLiaison <= 2000) liaisonSignale = false
            }
        }, "sonde-gel").apply { isDaemon = true }.start()
    }

    /** Appelé à chaque tic du fil de la liaison. */
    fun ticLiaison() {
        tic = SystemClock.elapsedRealtime()
        filLiaison = Thread.currentThread()
    }

    /** Liaison fermée : plus de tic attendu. */
    fun finLiaison() { tic = 0; filLiaison = null }

    private fun pile(f: Thread): String = f.stackTrace.take(40).joinToString("\n") { "  at $it" }
}
