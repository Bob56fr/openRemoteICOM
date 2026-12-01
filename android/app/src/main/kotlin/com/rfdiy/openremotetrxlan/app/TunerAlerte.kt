// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.logic.RigState
import com.rfdiy.openremotetrxlan.logic.Tr

/**
 * Coupleur désactivé pendant la dernière émission (2026-12-01) : grand message plein écran, qui ne se ferme que par
 * son bouton (ni retour, ni toucher à côté). L'émission est déjà revenue en réception et reverrouillée.
 */
@Composable
internal fun TunerAlerte(rig: RigState) {
    if (!rig.alerteTuner) return
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Surface(
            Modifier.fillMaxWidth().padding(16.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Column(
                Modifier.padding(24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(Tr.t("lan.tuner.titre"), fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer, textAlign = TextAlign.Center)
                Text(Tr.t("lan.tuner.texte"), fontSize = 19.sp, lineHeight = 26.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer)
                Button(
                    onClick = { RigHub.acquitterTuner() },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(Tr.t("lan.tuner.ok"), fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
