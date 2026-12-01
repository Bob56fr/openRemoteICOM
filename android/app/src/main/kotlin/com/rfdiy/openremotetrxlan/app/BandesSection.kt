// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.logic.PlanBandes
import com.rfdiy.openremotetrxlan.logic.Tr

/**
 * Réglages > Bandes d'émission (2026-12-01) : plan de la région IARU (par défaut celui du pays du téléphone),
 * et désactivation du contrôle des fréquences, confirmée une seule fois (cibistes, autres services).
 */
@Composable
internal fun BandesSection() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(RigHub.PREFS, android.content.Context.MODE_PRIVATE) }
    val pays = remember { RigHub.paysDuTelephone(context)?.uppercase() ?: "?" }
    var choix by remember { mutableStateOf(PlanBandes.deCle(prefs.getString(RigHub.PREF_PLAN_BANDES, null))) }
    var horsBandes by remember { mutableStateOf(prefs.getBoolean(RigHub.PREF_HORS_BANDES, false)) }
    var confirmer by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(Tr.t("lan.bandes.titre"), style = MaterialTheme.typography.titleSmall)
        Text(Tr.t("lan.bandes.texte"), style = MaterialTheme.typography.bodySmall)
        val parDefaut = PlanBandes.duPays(RigHub.paysDuTelephone(context))
        FilterChip(
            selected = choix == null, onClick = { choix = null; RigHub.setBandes(context, null, horsBandes) },
            label = { Text(Tr.t("lan.bandes.pays", "pays" to pays) + " : " + Tr.t("lan.bandes." + parDefaut.cle).substringBefore(" :")) },
        )
        for (p in PlanBandes.entries) {
            FilterChip(
                selected = choix == p, onClick = { choix = p; RigHub.setBandes(context, p, horsBandes) },
                label = { Text(Tr.t("lan.bandes." + p.cle)) },
            )
        }
        // Bandes CB & 45/85 m : affichées ou non (onglet Station, choix des bandes, Cluster DX CB)
        var cb by AffichageCb.etat(context)
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppSwitch(checked = cb, onCheckedChange = { on -> cb = on; RigHub.setBandesCb(context, on) })
            Spacer(Modifier.width(8.dp))
            Column {
                Text(Tr.t("lan.bandes.cb"), style = MaterialTheme.typography.bodyMedium)
                Text(Tr.t("lan.bandes.cb_texte"), style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppSwitch(checked = horsBandes, onCheckedChange = { on ->
                if (on) confirmer = true
                else { horsBandes = false; RigHub.setBandes(context, choix, false) }
            })
            Spacer(Modifier.width(8.dp))
            Text(Tr.t("lan.bandes.hors"), style = MaterialTheme.typography.bodyMedium)
        }
        if (horsBandes) Text(Tr.t("lan.bandes.hors_actif"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }

    if (confirmer) AlertDialog(
        onDismissRequest = { confirmer = false },
        title = { Text(Tr.t("lan.bandes.confirmer_titre")) },
        text = { Text(Tr.t("lan.bandes.confirmer_texte")) },
        confirmButton = {
            Button(onClick = { confirmer = false; horsBandes = true; RigHub.setBandes(context, choix, true) }) {
                Text(Tr.t("lan.bandes.confirmer"))
            }
        },
        dismissButton = { OutlinedButton(onClick = { confirmer = false }) { Text(Tr.t("lan.bandes.annuler")) } },
    )
}

/** « Afficher les bandes CB & 45/85 m », partagé par les écrans (Réglages, onglet Station, choix des bandes). */
internal object AffichageCb {
    private var etat: androidx.compose.runtime.MutableState<Boolean>? = null

    fun etat(context: android.content.Context): androidx.compose.runtime.MutableState<Boolean> =
        etat ?: mutableStateOf(RigHub.bandesCb(context)).also { etat = it }
}
