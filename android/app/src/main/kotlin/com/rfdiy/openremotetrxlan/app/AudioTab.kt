// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.core.RigHub
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import com.rfdiy.openremotetrxlan.logic.LinkStatus
import com.rfdiy.openremotetrxlan.logic.Rediffusion
import com.rfdiy.openremotetrxlan.logic.Tr
import com.rfdiy.openremotetrxlan.logic.TypeRoger

/**
 * Onglet Audio (lot L5 ter) : roger bip, niveau du son reçu (gain du téléphone, le poste n'en a pas pour le LAN),
 * niveau de modulation LAN du poste, squelch sur le son LAN.
 */
@Composable
internal fun RigScope.AudioTab() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(RigHub.PREFS, android.content.Context.MODE_PRIVATE) }
    val connecte = rig.status == LinkStatus.CONNECTED
    val enEmission = rig.ptt?.transmitting == true

    Panel {
        Text(Tr.t("lan.audio.roger"), style = MaterialTheme.typography.titleSmall)
        Text(Tr.t("lan.audio.roger_texte"), style = MaterialTheme.typography.bodySmall)
        var roger by remember { mutableStateOf(TypeRoger.deCle(prefs.getString(RigHub.PREF_ROGER, null))) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (t in TypeRoger.entries) {
                FilterChip(
                    selected = roger == t,
                    onClick = { roger = t; RigHub.setRoger(context, t) },
                    label = { Text(Tr.t("lan.audio.roger_" + t.cle)) },
                )
            }
        }
    }

    Panel {
        var gain by remember { mutableIntStateOf(prefs.getInt(RigHub.PREF_GAIN_RX, 0)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Tr.t("lan.audio.rx"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text((if (gain > 0) "+" else "") + "$gain dB", style = MaterialTheme.typography.labelLarge)
        }
        Text(Tr.t("lan.audio.rx_texte"), style = MaterialTheme.typography.bodySmall)
        Slider(
            value = gain.toFloat(), onValueChange = { gain = Math.round(it) }, valueRange = -12f..12f, steps = 23,
            onValueChangeFinished = { RigHub.setGainRx(context, gain) },
        )
    }

    Panel {
        Text(Tr.t("lan.audio.tx"), style = MaterialTheme.typography.titleSmall)
        Text(Tr.t("lan.audio.tx_texte"), style = MaterialTheme.typography.bodySmall)
        if (!connecte) {
            Text(Tr.t("lan.audio.deconnecte"), style = MaterialTheme.typography.bodySmall)
        } else {
            val lu = rig.niveauLan
            var niveau by remember { mutableFloatStateOf((lu ?: 255).toFloat()) }
            var touche by remember { mutableStateOf(false) }
            LaunchedEffect(lu) { if (!touche && lu != null) niveau = lu.toFloat() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Tr.t("lan.audio.tx_lu", "valeur" to (lu?.let { Math.round(it * 100 / 255.0) } ?: "?")),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text("${Math.round(niveau * 100 / 255)} %", style = MaterialTheme.typography.labelLarge)
            }
            var dernierEnvoi by remember { mutableStateOf(0L) }
            Slider(
                value = niveau, valueRange = 0f..255f,
                onValueChange = {
                    niveau = it; touche = true
                    // Réglable en émission : la valeur part environ 5 fois par seconde pendant le geste.
                    val t = android.os.SystemClock.elapsedRealtime()
                    if (t - dernierEnvoi >= 200) { dernierEnvoi = t; RigHub.setNiveauLan(Math.round(it)) }
                },
                onValueChangeFinished = { RigHub.setNiveauLan(Math.round(niveau)); touche = false },
            )
            // ALC relu sur le poste pendant l'émission : la modulation se règle en le regardant.
            val alc = rig.state?.rig?.levels?.get("ALC")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ALC", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(40.dp))
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { (alc ?: 0.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.weight(1f).height(10.dp),
                    color = if ((alc ?: 0.0) > 0.9) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(if (enEmission && alc != null) "${Math.round(alc * 100)} %" else "—", style = MaterialTheme.typography.labelLarge)
            }
            Text(Tr.t(if (enEmission) "lan.audio.alc_tx" else "lan.audio.alc_rx"), style = MaterialTheme.typography.bodySmall)
        }
    }

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppSwitch(
                checked = rig.afSqlLan == true, enabled = connecte && !enEmission && rig.afSqlLan != null,
                onCheckedChange = { RigHub.setAfSqlLan(it) },
            )
            Spacer(Modifier.width(8.dp))
            Text(Tr.t("lan.audio.afsql"), style = MaterialTheme.typography.titleSmall)
        }
        Text(Tr.t("lan.audio.afsql_texte"), style = MaterialTheme.typography.bodySmall)
    }

    RediffusionPanel(connecte, enEmission)
}

/**
 * Rediffusion du son reçu (2026-12-01) : enregistrer en réception, puis renvoyer en émission par un appui PTT normal
 * (armement, bandes, TOT : les mêmes refus). STOP, toujours visible, arrête tout.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RigScope.RediffusionPanel(connecte: Boolean, enEmission: Boolean) {
    val r = rig.rediffusion
    fun s(ms: Long) = (ms / 1000).toString()
    Panel {
        Text(Tr.t("lan.rediffusion.titre"), style = MaterialTheme.typography.titleSmall)
        Text(Tr.t("lan.rediffusion.texte"), style = MaterialTheme.typography.bodySmall)
        val etat = when (r.etat) {
            Rediffusion.Etat.VIDE -> Tr.t("lan.rediffusion.vide")
            Rediffusion.Etat.ENREGISTREMENT -> Tr.t("lan.rediffusion.enregistrement", "s" to s(r.dureeMs), "max" to s(r.maxMs))
            Rediffusion.Etat.PRETE -> Tr.t("lan.rediffusion.prete", "s" to s(r.dureeMs))
            Rediffusion.Etat.DEMANDEE -> Tr.t("lan.rediffusion.demandee")
            Rediffusion.Etat.DIFFUSION -> Tr.t("lan.rediffusion.diffusion", "pos" to s(r.positionMs), "s" to s(r.dureeMs))
        }
        val couleur = when (r.etat) {
            Rediffusion.Etat.ENREGISTREMENT -> Page.ALERTE
            Rediffusion.Etat.DEMANDEE, Rediffusion.Etat.DIFFUSION -> Page.TX
            else -> Page.TEXTE
        }
        Text(etat, style = MaterialTheme.typography.bodyMedium, color = couleur)
        if (r.etat == Rediffusion.Etat.DIFFUSION && r.dureeMs > 0) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { (r.positionMs.toFloat() / r.dureeMs).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp), color = Page.TX,
            )
        }
        val libre = connecte && !enEmission && r.etat != Rediffusion.Etat.DEMANDEE && r.etat != Rediffusion.Etat.DIFFUSION
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (r.etat == Rediffusion.Etat.ENREGISTREMENT) {
                OutlinedButton(onClick = { RigHub.arreterEnregistrement() }) { Text("■ " + Tr.t("lan.rediffusion.arreter")) }
            } else {
                OutlinedButton(onClick = { RigHub.enregistrerRediffusion() }, enabled = libre) {
                    Text("● " + Tr.t("lan.rediffusion.enregistrer"))
                }
            }
            OutlinedButton(
                onClick = { RigHub.rediffuser() },
                enabled = libre && r.etat == Rediffusion.Etat.PRETE && rig.armed && ui.micAllowed,
            ) { Text("▶ " + Tr.t("lan.rediffusion.rediffuser")) }
            OutlinedButton(onClick = { RigHub.effacerRediffusion() }, enabled = libre && r.etat == Rediffusion.Etat.PRETE) {
                Text(Tr.t("lan.rediffusion.effacer"))
            }
        }
        if (r.etat == Rediffusion.Etat.PRETE && !rig.armed) {
            Text(Tr.t("lan.rediffusion.armer"), style = MaterialTheme.typography.bodySmall, color = Page.TEXTE_2)
        }
    }
}
