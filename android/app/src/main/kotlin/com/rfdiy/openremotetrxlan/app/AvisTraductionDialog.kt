// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.logic.AvisTraduction
import com.rfdiy.openremotetrxlan.logic.Tr
import kotlinx.coroutines.delay

private const val PREF_AVIS_VU = "avis_traduction_vu"

/**
 * Fenêtre « clin d'œil » de la traduction japonaise ([AvisTraduction]) : après l'image d'ouverture, en japonais, à
 * la première utilisation puis à chaque changement des textes japonais. Cachée dès qu'une émission commence (elle
 * ne doit jamais couvrir le STOP) ; fermée = empreinte des textes mémorisée.
 */
@Composable
internal fun AvisTraductionDialog() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(RigHub.PREFS, Context.MODE_PRIVATE) }
    val ui by RigHub.ui.collectAsStateWithLifecycle()
    var apresOuverture by remember { mutableStateOf(false) }
    var ferme by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(3500); apresOuverture = true }         // image d'ouverture : 3 s
    val emission = ui.rig.ptt?.transmitting == true
    if (ferme || !apresOuverture || !AvisTraduction.aMontrer(Tr.lang, prefs.getString(PREF_AVIS_VU, null), emission)) return
    val fermer = {
        ferme = true
        prefs.edit().putString(PREF_AVIS_VU, Tr.signature(Tr.lang)).apply()
    }
    AlertDialog(
        onDismissRequest = fermer,
        title = { Text(Tr.t("lan.japon.titre")) },
        text = {
            Column {
                Text(Tr.t("lan.japon.texte"))
                Spacer(Modifier.height(8.dp))
                Text(Tr.t("lan.japon.anglais"), style = MaterialTheme.typography.bodySmall, color = Page.TEXTE_2)
            }
        },
        confirmButton = { Button(onClick = fermer) { Text(Tr.t("lan.japon.compris")) } },
        dismissButton = {
            OutlinedButton(onClick = { fermer(); openLink(context, AvisTraduction.URL) }) { Text(Tr.t("lan.japon.avis")) }
        },
    )
}
