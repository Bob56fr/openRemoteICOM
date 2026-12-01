// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.VisualTransformation
import com.rfdiy.openremotetrxlan.logic.LogLevel
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.core.AccountStore
import com.rfdiy.openremotetrxlan.core.RigUi
import com.rfdiy.openremotetrxlan.core.StationAccount
import com.rfdiy.openremotetrxlan.logic.Tr

/** Adresse du poste : IP ou nom d'hôte seul (ni « https:// », ni chemin, ni espace) ; null si invalide. */
private fun radioAddress(text: String): String? =
    text.trim().takeIf { it.isNotEmpty() && Regex("[A-Za-z0-9.:\\-]+").matches(it) }

/**
 * Choix ou saisie d'un poste Icom sur le réseau : nom, adresse IP (ou nom d'hôte), utilisateur réseau du poste et mot
 * de passe (mémorisé chiffré au choix). La dernière cause de déconnexion reste affichée.
 */
@Composable
fun StationScreen(
    store: AccountStore,
    ui: RigUi,
    modifier: Modifier,
    typedPassword: String,
    onTyped: (String) -> Unit,
    onConnect: (StationAccount, String) -> Unit,
) {
    var accounts by remember { mutableStateOf(store.list()) }
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }
    val initial = accounts.firstOrNull { it.id == store.lastId } ?: accounts.firstOrNull()
    var editing by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var address by remember { mutableStateOf(initial?.url ?: "") }
    var user by remember { mutableStateOf(initial?.user ?: "") }
    // Mot de passe non mémorisé : gardé en mémoire tant que l'application est ouverte (comme la page), pour réessayer.
    var password by remember { mutableStateOf(initial?.let { store.password(it) } ?: typedPassword) }
    var keepPassword by remember { mutableStateOf(initial?.secret?.isNotEmpty() ?: false) }
    var error by remember { mutableStateOf("") }

    fun select(a: StationAccount?) {
        editing = a
        name = a?.name ?: ""; address = a?.url ?: ""; user = a?.user ?: ""
        password = a?.let { store.password(it) } ?: ""; keepPassword = a?.secret?.isNotEmpty() ?: false
        error = ""
    }

    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Nom de l'application : « LAN » en jaune, plus petit, sur la même ligne de base (logo du 2026-12-01).
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append("openRemoteTRX")
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = androidx.compose.ui.graphics.Color(0xFFFFEB00), fontSize = androidx.compose.ui.unit.TextUnit(0.62f, androidx.compose.ui.unit.TextUnitType.Em)))
                    append("LAN")
                    pop()
                },
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(Tr.t("stationscreen.version", "version" to version), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (accounts.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(Tr.t("stationscreen.stations"), style = MaterialTheme.typography.titleSmall)
                for (a in accounts) FilterChip(selected = editing?.id == a.id, onClick = { select(a) }, label = { Text(a.name) })
                FilterChip(selected = editing == null, onClick = { select(null) }, label = { Text(Tr.t("stationscreen.new")) })
            }
        }
        // Champs compacts (demande de l'utilisateur, étape 297) : « Connecter » et le message d'erreur restent visibles
        // sans défilement sur un téléphone
        CompactField(name, { name = it }, Tr.t("stationscreen.name"))
        CompactField(address, { address = it }, "Adresse du poste (IP)",                       // i18n-ok : à traduire plus tard
                     keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
        CompactField(user, { user = it }, Tr.t("stationscreen.user"))
        CompactField(password, { password = it; onTyped(it) }, Tr.t("stationscreen.password"), password = true,
                     keyboard = KeyboardOptions(keyboardType = KeyboardType.Password))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(keepPassword, { keepPassword = it }, modifier = Modifier.size(32.dp))
            Text(Tr.t("stationscreen.keep_password"), style = MaterialTheme.typography.bodySmall)
        }
        // Erreur de saisie et dernier message de la connexion AU-DESSUS du bouton : toujours vus après un échec
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        val last = ui.rig.log.lastOrNull()
        if (last != null && error.isEmpty()) {
            Text(Tr.t("stationscreen.last_message", "message" to last.text), style = MaterialTheme.typography.bodyMedium,
                 color = if (last.level == LogLevel.BAD) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val host = radioAddress(address)
                error = when {
                    name.isBlank() -> Tr.t("stationscreen.err_name")
                    host == null -> "Adresse invalide : IP ou nom du poste seul (ex. 192.168.1.20)."   // i18n-ok : à traduire plus tard
                    user.isBlank() -> Tr.t("stationscreen.err_user")
                    password.isEmpty() -> Tr.t("stationscreen.err_password")
                    else -> ""
                }
                if (error.isEmpty()) {
                    val base = editing ?: StationAccount(name = name.trim(), url = host!!, user = user.trim())
                    val account = store.save(
                        base.copy(name = name.trim(), url = host!!, user = user.trim()),
                        if (keepPassword) password else "",
                    )
                    store.lastId = account.id
                    accounts = store.list()
                    editing = account
                    onConnect(account, password)
                }
            }) { Text(Tr.t("stationscreen.connect")) }
            val current = editing
            if (current != null) OutlinedButton(border = Frames.BUTTON, onClick = {
                store.delete(current.id)
                accounts = store.list()
                select(accounts.firstOrNull())
            }) { Text(Tr.t("common.delete")) }
        }
    }
}

/**
 * Champ de saisie compact (environ 40 dp au lieu des 56 dp d'un OutlinedTextField) : même apparence Material,
 * étiquette flottante sur le cadre, marges intérieures réduites.
 */
@Composable
internal fun CompactField(
    value: String, onChange: (String) -> Unit, label: String,
    password: Boolean = false, singleLine: Boolean = true, keyboard: KeyboardOptions = KeyboardOptions.Default,
) {
    val interaction = remember { MutableInteractionSource() }
    val visual = if (password) PasswordVisualTransformation() else VisualTransformation.None
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value, onChange, singleLine = singleLine, maxLines = if (singleLine) 1 else 3,
        visualTransformation = visual, keyboardOptions = keyboard, interactionSource = interaction,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) { inner ->
        OutlinedTextFieldDefaults.DecorationBox(
            value = value, innerTextField = inner, enabled = true, singleLine = singleLine,
            visualTransformation = visual, interactionSource = interaction,
            label = { Text(label) },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

