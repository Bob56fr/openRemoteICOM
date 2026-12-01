// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.core

import android.content.Context
import com.rfdiy.openremotetrxlan.logic.cluster.Cty
import com.rfdiy.openremotetrxlan.logic.cluster.ServeurCluster
import com.rfdiy.openremotetrxlan.logic.cluster.TestServeur
import com.rfdiy.openremotetrxlan.logic.cluster.VerificationCluster
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Vérification des serveurs de secours, à l'ouverture de « Serveurs » (Réglages > Cluster DX) ou par « Revérifier ».
 * Résultat gardé 10 min : rouvrir ne relance pas un test (chaque test se connecte avec l'indicatif). Marche aussi
 * sans liaison avec le poste : c'est l'utilisateur qui la demande.
 */
object ClusterVerif {
    data class Etat(
        val enCours: Boolean = false,
        val debutMs: Long = 0,
        val total: Int = 0,
        val faits: Int = 0,
        val resultats: Map<String, TestServeur> = emptyMap(),
        /** Fin de la dernière vérification (horloge murale), 0 = jamais. */
        val finMs: Long = 0,
    )

    const val DUREE_MS = 20_000L
    const val GARDE_MS = 10 * 60_000L

    private val etat = MutableStateFlow(Etat())
    val etats: StateFlow<Etat> = etat

    /** Lance la vérification si aucune n'est en cours et (forcée ou dernière trop ancienne). */
    fun verifier(context: Context, force: Boolean) {
        val e = etat.value
        if (e.enCours) return
        if (!force && e.finMs > 0 && System.currentTimeMillis() - e.finMs < GARDE_MS) return
        val r = RigHub.reglagesCluster(context)
        if (!r.actif) return
        // Serveur en service : son état réel suffit, pas de seconde connexion avec le même indicatif.
        val enService = RigHub.ui.value.rig.clusterServeurs.filterValues { it.enService }.keys
        val aTester: List<ServeurCluster> = r.serveurs.filter { r.utilisable(it) && it.id !in enService }
        if (aTester.isEmpty()) {
            etat.value = e.copy(finMs = System.currentTimeMillis(), resultats = emptyMap())
            return
        }
        val app = context.applicationContext
        etat.value = Etat(enCours = true, debutMs = System.currentTimeMillis(), total = aTester.size, resultats = e.resultats)
        android.util.Log.i("ORTRXlan", "Vérification de ${aTester.size} serveurs : ${aTester.joinToString { it.id }}")
        Thread({
            val cty = runCatching { Cty.verifier(File(app.filesDir, "cty.dat").readBytes()) }.getOrDefault(Cty.VIDE)
            val res = runCatching {
                VerificationCluster(dureeMs = DUREE_MS).verifier(r, aTester, cty) { id, t ->
                    synchronized(this) { etat.value = etat.value.let { it.copy(faits = it.faits + 1, resultats = it.resultats + (id to t)) } }
                }
            }.getOrDefault(emptyMap())
            android.util.Log.i("ORTRXlan", "Vérification finie : " + res.entries.joinToString { "${it.key}=${it.value.pastille}" })
            synchronized(this) {
                etat.value = etat.value.copy(enCours = false, resultats = etat.value.resultats + res, finMs = System.currentTimeMillis())
            }
        }, "cluster-verif").apply { isDaemon = true }.start()
    }
}
