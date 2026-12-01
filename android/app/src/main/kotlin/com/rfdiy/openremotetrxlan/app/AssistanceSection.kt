// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.logic.Tr

/** Site du projet et discussions GitHub (assistance, conseils de traduction), code source (AGPL). */
internal const val URL_SITE = "https://rf-diy.com"
internal const val URL_DISCUSSIONS = "https://github.com/Bob56fr/openRemoteTRXLan/discussions"
internal const val URL_SOURCE = "https://github.com/Bob56fr/openRemoteTRXLan"

/** Ouvre un lien dans le navigateur ; aucun navigateur = message, jamais d'arrêt de l'application. */
internal fun openLink(context: Context, url: String) {
    val ok = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (!ok) Toast.makeText(context, Tr.t("lan.assistance.impossible"), Toast.LENGTH_SHORT).show()
}

/**
 * Réglages > Assistance : site et discussions GitHub, code source, version et mentions de la licence AGPL.
 * Liens désactivés pendant l'émission : le navigateur mettrait l'application en arrière-plan (retour en réception).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistanceSection(transmitting: Boolean) {
    val context = LocalContext.current
    Text(Tr.t("lan.assistance.titre"), style = MaterialTheme.typography.titleSmall)
    Text(Tr.t("lan.assistance.texte"), style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = { openLink(context, URL_SITE) }, enabled = !transmitting) {
            Text("🌐 " + Tr.t("lan.assistance.site"), maxLines = 1)
        }
        OutlinedButton(onClick = { openLink(context, URL_DISCUSSIONS) }, enabled = !transmitting) {
            Text("💬 " + Tr.t("lan.assistance.github"), maxLines = 1)
        }
    }
    if (transmitting) Text(Tr.t("lan.assistance.emission"), style = MaterialTheme.typography.bodySmall, color = Page.ALERTE)
    Text(
        Tr.t("lan.assistance.mentions", "version" to BuildConfig.VERSION_NAME),
        style = MaterialTheme.typography.bodySmall, color = Page.TEXTE_2,
    )
    TextButton(onClick = { openLink(context, URL_SOURCE) }, enabled = !transmitting) {
        Text(Tr.t("lan.assistance.source"), style = MaterialTheme.typography.bodySmall)
    }
}
