// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import kotlinx.coroutines.launch
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import com.rfdiy.openremotetrxlan.logic.FreqHistory
import com.rfdiy.openremotetrxlan.logic.BigPtt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.core.RigUi
import com.rfdiy.openremotetrxlan.logic.Band
import com.rfdiy.openremotetrxlan.logic.Controls
import com.rfdiy.openremotetrxlan.logic.Driving
import com.rfdiy.openremotetrxlan.logic.DrivingReason
import com.rfdiy.openremotetrxlan.logic.Format
import com.rfdiy.openremotetrxlan.logic.HfScope
import com.rfdiy.openremotetrxlan.logic.Indicators
import com.rfdiy.openremotetrxlan.logic.bandDots
import com.rfdiy.openremotetrxlan.logic.clusterView
import com.rfdiy.openremotetrxlan.logic.LinkStatus
import com.rfdiy.openremotetrxlan.logic.LogLevel
import com.rfdiy.openremotetrxlan.logic.Meter
import com.rfdiy.openremotetrxlan.logic.Radio
import com.rfdiy.openremotetrxlan.logic.RigSession
import com.rfdiy.openremotetrxlan.logic.RigState
import com.rfdiy.openremotetrxlan.logic.Tr
import com.rfdiy.openremotetrxlan.protocol.Hello
import java.util.Locale
import kotlin.math.roundToInt
import android.content.SharedPreferences
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState

private val TX_RED = Page.TX                     // couleurs de la page web (client.css)
private val WARN = Page.ALERTE
private val SQL_OPEN = Page.SUCCES
private val HEALTH = mapOf("green" to Page.SUCCES, "orange" to Page.ALERTE, "red" to Page.TX, "off" to Page.TEXTE_2)
private val DOT_COLORS = mapOf(1 to Page.TEXTE_2, 2 to Page.ALERTE, 3 to Page.TX)    // pastilles des bandes (page : lvl1..3)

// Parties communes au téléphone et à la tablette (sorties de RigScreen.kt, étape 149 : mêmes corps).

/** En-tête (poste, liaison, sourdine) et bandeaux d'alerte (liaison, émission, poste sur place, conduite). */
@Composable
internal fun RigScope.HeaderAndBanners(driving: DrivingReason) {
            // En-tête : poste, liaison, sourdine
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ui.station?.name ?: Tr.t("rigparts.station"), style = MaterialTheme.typography.titleLarge)
                    Text(
                        when (rig.status) {
                            LinkStatus.CONNECTED -> rig.rttMs?.let { Tr.t("rigparts.connected_rtt", "ms" to it) } ?: Tr.t("rigparts.connected")
                            LinkStatus.CONNECTING -> Tr.t("rigparts.connecting")
                            LinkStatus.RECONNECTING -> Tr.t("rigparts.reconnecting")
                            LinkStatus.DISCONNECTED -> Tr.t("rigparts.disconnected")
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                LiaisonChip(rig.liaison)
                Spacer(Modifier.width(8.dp))
                Text(Tr.t("rigparts.mute"), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(6.dp))
                AppSwitch(checked = ui.muted, onCheckedChange = { RigHub.setMuted(it) })
            }
            if (listener) Banner(Tr.t("rigparts.visitor"), Page.SELECTION, textColor = Page.TEXTE)
            RigNoticeBanner()

            rig.reconnect?.let { r ->
                Banner(
                    Tr.t("rigparts.link_lost", "seconds" to r.remainingS, "attempts" to r.attempts) +
                        (if (r.lastError.isNotEmpty()) "\n${r.lastError}" else "") + "\n" + Tr.t("rigparts.link_lost_tx_cut"),
                    TX_RED,
                )
            }
            if (!rig.protocolOk) Banner(Tr.t("rigparts.protocol_unknown"), WARN)

            // Avertissements de l'émission (l'état lui-même est dans l'afficheur)
            if (ptt != null) {
                if (ptt.totWarning) Banner(Tr.t("rigparts.tot_warning"), WARN)
                ptt.local?.let { local ->
                    Banner(local, WARN)
                    if (ptt.canReleaseLocal) OutlinedButton(onClick = { RigHub.releaseLocal() }) { Text(Tr.t("rigparts.release_local")) }
                }
                when (ptt.tempAlert) {
                    "hot" -> Banner(Tr.t("rigparts.too_hot"), TX_RED)
                    "warn" -> Banner(Tr.t("rigparts.hot"), WARN)
                }
                if (ptt.fault.isNotEmpty()) Banner(Tr.t("rigparts.fault", "fault" to ptt.fault), TX_RED)
                if (ptt.lastCut.isNotEmpty() && !ptt.transmitting) Text(Tr.t("rigparts.last_cut", "cut" to ptt.lastCut), style = MaterialTheme.typography.bodySmall)
            }

            if (driving == DrivingReason.PASSENGER) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Tr.t("rigparts.passenger"), color = WARN, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { RigHub.setPassenger(false) }) { Text(Tr.t("rigparts.driving_mode")) }
            }
}

/** Gros PTT rond au milieu de l'écran (appui long sur le PTT ; STOP le masque ; jamais en conduite). */
@Composable
internal fun RigScope.BigPttLayer(pttEnabled: Boolean, debounce: Debounce) {
        if (BigPtt.visible(bigPttRequested, connected, driving = false)) {      // conduite : écran à part, sans PTT tactile
            BigPttOverlay(BigPtt.look(ptt, rig.armed, pttEnabled), ptt?.totSeconds, pttEnabled) {
                if (debounce.pass()) RigHub.toggle()
            }
        }
}

/**
 * Toujours visibles : armement, bouton du petit waterfall, PTT (appui simple ; appui long = gros PTT) et STOP.
 * `wfChip` : bouton du petit waterfall (absent sur tablette, où le spectre HF est toujours affiché).
 */
@Composable
internal fun RigScope.ControlBar(pttEnabled: Boolean, debounce: Debounce, wfChip: Boolean = true,
                                 compact: Boolean = false, onStop: () -> Unit = {}) {
        // Toujours visibles : armement, PTT (appui simple ; appui long = gros PTT au milieu de l'écran), STOP
        Surface(tonalElevation = 6.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!compact) Row(verticalAlignment = Alignment.CenterVertically) {
                    AppSwitch(checked = rig.armed, onCheckedChange = { RigHub.setArmed(it) }, enabled = connected && rig.protocolOk && !listener)
                    Spacer(Modifier.width(8.dp))
                    Text(if (!ui.micAllowed) Tr.t("rigparts.armed_no_mic") else Tr.t("rigparts.armed"), modifier = Modifier.weight(1f))
                }
                val showWf = wfChip && HfScope.configured(hello)
                if (compact || showWf) Row(verticalAlignment = Alignment.CenterVertically) {
                    // Tablette (compact) : l'armement sur cette ligne, place gagnée pour l'afficheur
                    if (compact) {
                        AppSwitch(checked = rig.armed, onCheckedChange = { RigHub.setArmed(it) }, enabled = connected && rig.protocolOk && !listener)
                        Spacer(Modifier.width(6.dp))
                        Text(if (!ui.micAllowed) Tr.t("rigparts.rx_only") else Tr.t("rigparts.armed_short"), style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(10.dp))
                    }
                    // Petit waterfall de l'onglet Station : affiché ou masqué (poste avec spectre HF)
                    if (showWf) {
                        CompactChip(if (miniWf) "WF ●" else "WF", onClick = { setMiniWf(!miniWf) }, selected = miniWf, help = com.rfdiy.openremotetrxlan.logic.Help.client("WF"))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val canShowBig = !listener && BigPtt.canShow(connected, rig.protocolOk, ui.micAllowed, driving = false)
                    val pttColors = if (mineTx) ButtonDefaults.buttonColors(containerColor = TX_RED, contentColor = Color.White) else ButtonDefaults.buttonColors()
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (pttEnabled) pttColors.containerColor else pttColors.disabledContainerColor,
                        contentColor = if (pttEnabled) pttColors.contentColor else pttColors.disabledContentColor,
                        modifier = Modifier.weight(2f).height(if (compact) 52.dp else 64.dp).combinedClickable(
                            enabled = pttEnabled || canShowBig,
                            onClick = { if (pttEnabled && debounce.pass()) RigHub.toggle() },
                            onLongClick = { if (canShowBig) bigPttRequested = true },
                        ),
                    ) {
                      Box(contentAlignment = Alignment.Center) {
                        Text(
                            when {
                                mineTx -> Tr.t("rigparts.ptt_end")
                                ptt?.mine == true -> Tr.t("rigparts.ptt_cutting")
                                ptt?.other == true -> Tr.t("rigparts.ptt_other")
                                !rig.armed -> Tr.t("rigparts.ptt_arm_first")
                                else -> Tr.t("rigparts.ptt_transmit")
                            },
                            fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        )
                      }
                    }
                    // STOP coupe à l'APPUI (avant le relâcher), toujours actif : connecté ou non, armé ou non ; masque le gros PTT
                    // (tablette : replie le bloc)
                    // STOP maintenu (2026-12-01) : après 0,5 s, grand compte à rebours 3-2-1 puis déconnexion ; relâcher annule.
                    val stopScope = androidx.compose.runtime.rememberCoroutineScope()
                    var restant by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
                    Surface(
                        shape = RoundedCornerShape(16.dp), color = TX_RED, contentColor = Color.White,
                        modifier = Modifier.weight(1f).height(if (compact) 52.dp else 64.dp).pointerInput(Unit) {
                            detectTapGestures(onPress = {
                                RigHub.stop(); bigPttRequested = false; onStop()
                                val decompte = stopScope.launch {
                                    kotlinx.coroutines.delay(500)
                                    for (n in 3 downTo 1) { restant = n; kotlinx.coroutines.delay(1000) }
                                    restant = null
                                    onDisconnect()
                                }
                                tryAwaitRelease()
                                decompte.cancel()
                                restant = null
                            })
                        },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("STOP", fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        }
                    }
                    restant?.let { StopDecompte(it) }
                }
            }
        }
}

/**
 * Dernières fréquences (étape 410) : le poste est resté 10 s sur la même fréquence et le même mode = fréquence
 * « utilisée », gardée sur le téléphone pour cette station (quelle que soit l'origine du changement).
 */
@Composable
internal fun RigScope.RecentFreqTracker() {
    val hz = radio?.frequencyHz
    val mode = radio?.mode.orEmpty()
    val stationId = ui.station?.id
    LaunchedEffect(stationId, hz, mode, connected) {
        if (!connected || hz == null || stationId == null) return@LaunchedEffect
        delay(FreqHistory.DWELL_MS)
        val key = FreqHistory.prefKey(stationId)
        val list = FreqHistory.add(FreqHistory.decode(prefs.getString(key, null)), hz, mode)
        prefs.edit().putString(key, FreqHistory.encode(list)).apply()
    }
}

/** Fenêtres de l'écran du poste (réglages à corriger, aide, fréquence, niveaux, bandes, mémoire). */
@Composable
internal fun RigScope.RigDialogsHost() {
    RigTotDialog()                                                     // réglages du poste à corriger (VOX, source, TOT)
    TunerAlerte(rig)                                                   // coupleur désactivé pendant l'émission
    TosAlerte(rig)                                                     // TOS > 2 (silencieuse) ou > 3 (sonore)
    HelpDialog()                                                      // aide courte par appui long
    if (entry) {
        val recents = remember { FreqHistory.decode(prefs.getString(FreqHistory.prefKey(ui.station?.id), null)) }
        FrequencyDialog(shownHz, recents, canSet, onDismiss = { entry = false }, onRecent = { r ->
            entry = false
            go(r.hz)
            if (r.mode.isNotEmpty() && r.mode != radio?.mode) RigHub.setMode(r.mode)
        }) { hz ->
            entry = false
            go(hz)
        }
    }
    if (levelsDialog) LevelsDialog(levelRanges(hello, radio?.levels), radio?.levels.orEmpty(), canSet) { levelsDialog = false }
    if (bandsDialog) BandsDialog(Radio.favoriteBands(bandsPref), onDismiss = { bandsDialog = false }) { chosen ->
        bandsPref = Radio.favoriteBandsText(chosen)
        prefs.edit().putString("bands", bandsPref).apply()
        bandsDialog = false
    }
    memoryDialog?.let { edit ->
        MemoryDialog(edit, Radio.orderModes(hello?.capabilities?.modes.orEmpty()), onDismiss = { memoryDialog = null })
    }
}

/** Avis de la station sur le poste (VOX coupé, coupleur, TOS élevé) : bandeau rouge ou orange, toucher = fermer. */
@Composable
internal fun RigScope.RigNoticeBanner() {
    rig.rigNotice.takeIf { it.isNotEmpty() }?.let { text ->
        Box(Modifier.clickable { RigHub.dismissRigNotice() }) { Banner(Tr.t("rigparts.notice_tap_close", "text" to text), if (rig.rigNoticeBad) TX_RED else WARN) }
    }
}

/**
 * Grand compte à rebours du STOP maintenu. Fenêtre NON focalisable : le doigt reste sur STOP, le relâcher annule.
 */
@Composable
private fun StopDecompte(n: Int) {
    androidx.compose.ui.window.Popup(
        alignment = Alignment.Center,
        properties = androidx.compose.ui.window.PopupProperties(focusable = false),
    ) {
        Surface(shape = RoundedCornerShape(24.dp), color = TX_RED, contentColor = Color.White) {
            androidx.compose.foundation.layout.Column(
                Modifier.padding(horizontal = 40.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(Tr.t("lan.stop.deconnexion"), fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text("$n", fontSize = 120.sp, fontWeight = FontWeight.Bold, lineHeight = 130.sp)
                Text(Tr.t("powerviews.hold_release"), fontSize = 18.sp, textAlign = TextAlign.Center)
            }
        }
    }
}
