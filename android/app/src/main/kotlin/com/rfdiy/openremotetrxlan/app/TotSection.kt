// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.logic.Tr

/**
 * Réglages > Durée maximale d'émission (2026-12-01) : TOT de l'application, de 30 à 150 s par pas de 5 s, 60 s par
 * défaut. Le TOT du poste (3 min) reste le filet de sécurité si le téléphone tombe.
 */
@Composable
internal fun TotSection() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(RigHub.PREFS, android.content.Context.MODE_PRIVATE) }
    var secondes by remember { mutableIntStateOf(prefs.getInt(RigHub.PREF_TOT_APPLI, 60).coerceIn(30, 150)) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Tr.t("lan.tot.titre"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("$secondes s", style = MaterialTheme.typography.labelLarge)
        }
        Text(Tr.t("lan.tot.texte"), style = MaterialTheme.typography.bodySmall)
        Slider(
            value = secondes.toFloat(), valueRange = 30f..150f, steps = 23,
            onValueChange = { secondes = (Math.round(it / 5f) * 5).coerceIn(30, 150) },
            onValueChangeFinished = { RigHub.setTotAppli(context, secondes) },
        )
    }
}
