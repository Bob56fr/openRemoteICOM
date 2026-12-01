// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.logic.NiveauLiaison
import com.rfdiy.openremotetrxlan.logic.Tr
import com.rfdiy.openremotetrxlan.logic.VueLiaison
import java.util.Locale

/**
 * Pastille de qualité de la liaison avec le poste (2026-12-01) : verte, orange ou rouge, avec l'aller-retour ;
 * un toucher ouvre le détail et dit ce que l'opérateur peut entendre ou faire entendre.
 */
@Composable
internal fun LiaisonChip(vue: VueLiaison?) {
    if (vue == null) return
    var detail by remember { mutableStateOf(false) }
    val couleur = couleur(vue.niveau)
    Row(
        Modifier.clip8().background(couleur.copy(alpha = 0.15f)).clickable { detail = true }.padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(couleur, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(vue.rttMs?.let { "$it ms" } ?: Tr.t("lan.liaison." + vue.niveau.name.lowercase()), style = MaterialTheme.typography.labelMedium)
    }
    if (detail) AlertDialog(
        onDismissRequest = { detail = false },
        title = { Text(Tr.t("lan.liaison.titre") + " : " + Tr.t("lan.liaison." + vue.niveau.name.lowercase())) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(Tr.t("lan.liaison.sens_" + vue.niveau.name.lowercase()), style = MaterialTheme.typography.bodyMedium)
                Text(Tr.t("lan.liaison.rtt", "ms" to (vue.rttMs ?: "?")), style = MaterialTheme.typography.bodySmall)
                Text(Tr.t("lan.liaison.pertes", "pct" to String.format(Locale.ROOT, "%.1f", vue.pertesPct)), style = MaterialTheme.typography.bodySmall)
                Text(Tr.t("lan.liaison.coupures", "n" to String.format(Locale.ROOT, "%.0f", vue.coupuresParMinute)), style = MaterialTheme.typography.bodySmall)
                Text(Tr.t("lan.liaison.renvois", "n" to String.format(Locale.ROOT, "%.0f", vue.renvoisParMinute)), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { detail = false }) { Text("OK") } },
    )
}

private fun Modifier.clip8() = this.then(Modifier.background(Color.Transparent, RoundedCornerShape(8.dp)))

private fun couleur(n: NiveauLiaison) = when (n) {
    NiveauLiaison.BONNE -> Color(0xFF2E9E44)
    NiveauLiaison.MOYENNE -> Color(0xFFE08A00)
    NiveauLiaison.MAUVAISE -> Color(0xFFD32F2F)
    NiveauLiaison.INCONNUE -> Color(0xFF8A8F98)
}
