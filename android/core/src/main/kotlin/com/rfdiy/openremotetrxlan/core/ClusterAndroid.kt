// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.core

import android.content.Context
import android.util.Log
import com.rfdiy.openremotetrxlan.logic.cluster.Cty
import com.rfdiy.openremotetrxlan.logic.cluster.MoteurCluster
import com.rfdiy.openremotetrxlan.logic.cluster.ReglagesCluster
import com.rfdiy.openremotetrxlan.logic.cluster.VueCluster
import java.io.File

/**
 * Cluster DX côté Android (lot L8) : réglages gardés dans le téléphone, moteur lancé pendant la liaison avec le
 * poste seulement (données 4G et batterie), table des pays cty.dat téléchargée une fois par semaine au plus.
 */
internal class ClusterAndroid(private val context: Context, private val surVue: (VueCluster) -> Unit) {
    private var moteur: MoteurCluster? = null

    fun demarrer() {
        if (moteur != null) return
        // Le cluster ne doit jamais faire tomber la liaison avec le poste (ni une émission en cours).
        runCatching {
            val m = MoteurCluster(reglages(context), surVue = { v -> runCatching { surVue(v) } })
            moteur = m
            m.demarrer()
            Log.i("ORTRXlan", "Cluster DX démarré")
            Thread({ runCatching { chargerPays(m) } }, "cluster-cty").apply { isDaemon = true }.start()
        }.onFailure { moteur = null; Log.e("ORTRXlan", "Cluster DX non démarré", it) }
    }

    fun arreter() {
        if (moteur != null) Log.i("ORTRXlan", "Cluster DX arrêté")
        runCatching { moteur?.arreter() }
        moteur = null
        runCatching { surVue(VueCluster.VIDE) }
    }

    fun regler(r: ReglagesCluster) { runCatching { moteur?.regler(r) } }

    /** cty.dat : le fichier gardé d'abord, puis une mise à jour s'il a plus de 7 jours (vérifiée avant de remplacer). */
    private fun chargerPays(m: MoteurCluster) {
        val f = File(context.filesDir, "cty.dat")
        runCatching { if (f.isFile) m.table(Cty.verifier(f.readBytes())) }
            .onFailure { Log.w("ORTRXlan", "cty.dat illisible : ${it.message}") }
        if (f.isFile && System.currentTimeMillis() - f.lastModified() < 7 * 24 * 3600_000L) return
        runCatching {
            val c = java.net.URI(Cty.URL).toURL().openConnection() as java.net.HttpURLConnection
            val octets = try {
                c.connectTimeout = 15_000; c.readTimeout = 30_000
                if (c.responseCode != 200) error("HTTP ${c.responseCode}")
                c.inputStream.use { com.rfdiy.openremotetrxlan.logic.cluster.TexteCluster.lireBorne(it, Cty.OCTETS_MAX) }
            } finally { c.disconnect() }
            val cty = Cty.verifier(octets)
            val tmp = File(context.filesDir, "cty.dat.tmp")
            tmp.writeBytes(octets)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            m.table(cty)
            Log.i("ORTRXlan", "cty.dat à jour : ${cty.entites} entités")
        }.onFailure { Log.w("ORTRXlan", "cty.dat non mis à jour : ${it.message}") }
    }

    companion object {
        const val PREF = "cluster_reglages"

        fun reglages(context: Context): ReglagesCluster {
            val prefs = context.getSharedPreferences(RigHub.PREFS, Context.MODE_PRIVATE)
            return ReglagesCluster.deJson(prefs.getString(PREF, null)).copy(cbAffiche = prefs.getBoolean(RigHub.PREF_BANDES_CB, false))
        }

        fun garder(context: Context, r: ReglagesCluster) {
            context.getSharedPreferences(RigHub.PREFS, Context.MODE_PRIVATE).edit().putString(PREF, r.versJson()).apply()
        }
    }
}
