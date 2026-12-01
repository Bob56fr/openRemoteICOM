// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.core.RigUi
import com.rfdiy.openremotetrxlan.logic.EtalonnageSquelch
import com.rfdiy.openremotetrxlan.logic.LinkStatus
import com.rfdiy.openremotetrxlan.logic.Radio
import com.rfdiy.openremotetrxlan.logic.Tr

/**
 * Étalonnage du squelch (lot L5 bis, même principe qu'openRemoteTRX) : section des Réglages et assistant.
 * L'opérateur règle le squelch DU POSTE ; l'application relit le réglage SQL (lecture seule, aucune émission).
 */
@Composable
internal fun SquelchCalSection(ui: RigUi) {
    var ouvert by remember { mutableStateOf(false) }
    val connecte = ui.rig.status == LinkStatus.CONNECTED
    val etalonne = Radio.squelchCal(ui.rig.hello?.squelchCal?.points) != null
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(Tr.t("lan.sqlcal.titre"), style = MaterialTheme.typography.titleSmall)
        Text(
            if (!connecte) Tr.t("lan.sqlcal.connecte") else if (etalonne) Tr.t("lan.sqlcal.etat_oui") else Tr.t("lan.sqlcal.etat_non"),
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { ouvert = true }, enabled = connecte) { Text(Tr.t("lan.sqlcal.etalonner")) }
            if (etalonne) OutlinedButton(onClick = { RigHub.saveSquelchCal(null) }) { Text(Tr.t("lan.sqlcal.effacer")) }
        }
    }
    if (ouvert) SquelchCalDialog(ui, onClose = { ouvert = false })
}

@Composable
private fun SquelchCalDialog(ui: RigUi, onClose: () -> Unit) {
    val assistant = remember { EtalonnageSquelch() }
    var etape by remember { mutableIntStateOf(0) }                       // relu à chaque changement de l'assistant
    DisposableEffect(Unit) {
        RigHub.squelchCalibration(true)
        onDispose { RigHub.squelchCalibration(false) }
    }
    val sql = ui.rig.state?.rig?.levels?.get("SQL")
    val pourcent = sql?.let { Math.round(it * 100) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(Tr.t("lan.sqlcal.titre")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(Tr.t("lan.sqlcal.explication"), style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { etape / 10f }, modifier = Modifier.fillMaxWidth())
                if (assistant.termine) {
                    Text(Tr.t("lan.sqlcal.termine"), style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(Tr.t("lan.sqlcal.etape", "n" to etape + 1, "cible" to assistant.cible), style = MaterialTheme.typography.bodyMedium)
                    Text(Tr.t("lan.sqlcal.lu", "valeur" to (pourcent ?: "?")), style = MaterialTheme.typography.titleMedium)
                    if (sql != null && etape > 0 && !assistant.acceptable(sql)) {
                        Text(Tr.t("lan.sqlcal.trop_bas"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (etape > 0) TextButton(onClick = { assistant.annulerDernier(); etape = assistant.etape }) { Text(Tr.t("lan.sqlcal.precedent")) }
            }
        },
        confirmButton = {
            if (assistant.termine) {
                Button(onClick = { RigHub.saveSquelchCal(assistant.resultat()); onClose() }) { Text(Tr.t("lan.sqlcal.enregistrer")) }
            } else {
                Button(onClick = { if (assistant.capter(sql)) etape = assistant.etape }, enabled = assistant.acceptable(sql)) {
                    Text(Tr.t("lan.sqlcal.valider"))
                }
            }
        },
        dismissButton = { OutlinedButton(onClick = onClose) { Text(Tr.t("lan.sqlcal.annuler")) } },
    )
}
