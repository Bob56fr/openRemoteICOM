// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.logic.Reglage
import com.rfdiy.openremotetrxlan.logic.Tr

/** Réglages du poste à corriger avant d'émettre par le réseau (source de modulation, VOX, TOT ; CAHIER-DES-CHARGES.md
 *  § 7) : une ligne par écart. « Corriger » les met comme il faut (valeurs d'origine gardées, remises en partant) ;
 *  « Plus tard » ferme la fenêtre (réception seule). Cette fenêtre vit dans l'écran normal : en mode conduite (écran
 *  réduit), elle attend le retour à l'écran du téléphone. */
@Composable
internal fun RigScope.RigTotDialog() {
    if (rig.reglages.isEmpty()) return
    AlertDialog(
        onDismissRequest = {},                                 // un choix explicite est demandé
        title = { Text(Tr.t("lan.reglages.titre")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(Tr.t("lan.reglages.texte"))
                for (ecart in rig.reglages) {
                    val cle = when (ecart.reglage) {
                        Reglage.SOURCE_PHONIE -> "lan.reglages.source_phonie"
                        Reglage.VOX -> "lan.reglages.vox"
                        Reglage.TOT_POSTE -> "lan.reglages.tot_poste"
                        Reglage.NIVEAU_LAN, Reglage.AF_SQL_LAN -> continue   // préférences audio : jamais un écart
                    }
                    Text("• " + Tr.t(cle), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = { RigHub.corrigerReglages() }) { Text(Tr.t("lan.reglages.corriger")) }
        },
        dismissButton = {
            OutlinedButton(onClick = { RigHub.dismissRigTot() }) { Text(Tr.t("lan.reglages.plus_tard")) }
        },
    )
}
