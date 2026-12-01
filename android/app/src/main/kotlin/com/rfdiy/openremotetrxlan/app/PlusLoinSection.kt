// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.logic.Tr

/** Fiche Google Play d'openRemoteTRX (application avec station, gratuite). */
internal const val URL_OPENREMOTETRX = "https://play.google.com/store/apps/details?id=com.rfdiy.openremotetrx"

/** Lignes du tableau : (sujet, ici, avec openRemoteTRX) ; clés `lan.plusloin.<ligne>_sujet|_ici|_ortrx`. */
private val LIGNES = listOf("securite", "materiel", "postes", "visiteurs", "fonctions")

/**
 * Réglages > Aller plus loin avec openRemoteTRX (CAHIER-DES-CHARGES.md § 11) : tableau comparatif court, factuel, et
 * le lien vers la fiche Google Play. Un simple lien : aucune dépendance technique entre les deux applications.
 */
@Composable
internal fun PlusLoinSection(transmitting: Boolean) {
    val context = LocalContext.current
    Text(Tr.t("lan.plusloin.titre"), style = MaterialTheme.typography.titleSmall)
    Text(Tr.t("lan.plusloin.message"), style = MaterialTheme.typography.bodySmall)
    Row(Modifier.padding(top = 6.dp)) {
        Text("", Modifier.weight(1f))
        Text(Tr.t("lan.plusloin.col_ici"), Modifier.weight(1.2f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Text("openRemoteTRX", Modifier.weight(1.2f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) // i18n-ok
    }
    for (l in LIGNES) {
        Row(Modifier.padding(vertical = 3.dp)) {
            Text(Tr.t("lan.plusloin.${l}_sujet"), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Page.TEXTE_2)
            Text(Tr.t("lan.plusloin.${l}_ici"), Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall)
            Text(Tr.t("lan.plusloin.${l}_ortrx"), Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall, color = Page.SUCCES)
        }
    }
    OutlinedButton(onClick = { openLink(context, URL_OPENREMOTETRX) }, enabled = !transmitting) {
        Text(Tr.t("lan.plusloin.lien"))
    }
}
