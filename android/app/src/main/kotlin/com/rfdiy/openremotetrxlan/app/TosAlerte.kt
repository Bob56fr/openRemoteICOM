// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.logic.RigState
import com.rfdiy.openremotetrxlan.logic.Tr
import java.util.Locale

private val ROUGE = Color(0xFFC62828)

/**
 * Alerte TOS (2026-12-01) : fenêtre rouge, silencieuse au-delà de 2, avec un son au-delà de 3 (joué par le service).
 * L'émission continue. « Désactiver » coupe les alertes TOS jusqu'à la prochaine connexion.
 */
@Composable
internal fun TosAlerte(rig: RigState) {
    val a = rig.alerteTos ?: return
    Dialog(
        onDismissRequest = { RigHub.fermerAlerteTos(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxWidth().padding(16.dp), shape = RoundedCornerShape(16.dp), color = ROUGE) {
            Column(
                Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(Tr.t("lan.tos.titre", "tos" to String.format(Locale.ROOT, "%.1f", a.tosMax)),
                    fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                Text(Tr.t(if (a.sonore) "lan.tos.texte_3" else "lan.tos.texte_2"), fontSize = 18.sp, lineHeight = 25.sp, color = Color.White)
                Button(
                    onClick = { RigHub.fermerAlerteTos(false) },
                    modifier = Modifier.fillMaxWidth().height(60.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = ROUGE),
                ) { Text(Tr.t("lan.tos.ok"), fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = { RigHub.fermerAlerteTos(true) }, modifier = Modifier.fillMaxWidth()) {
                    Text(Tr.t("lan.tos.desactiver"), color = Color.White, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
