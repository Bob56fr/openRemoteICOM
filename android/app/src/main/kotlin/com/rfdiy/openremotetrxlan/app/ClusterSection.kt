// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import com.rfdiy.openremotetrxlan.core.ClusterVerif
import com.rfdiy.openremotetrxlan.logic.cluster.EtatServeurCluster
import com.rfdiy.openremotetrxlan.logic.cluster.TestServeur
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.logic.Tr
import com.rfdiy.openremotetrxlan.logic.cluster.Famille
import com.rfdiy.openremotetrxlan.logic.cluster.PlanCluster
import com.rfdiy.openremotetrxlan.logic.cluster.ReglagesCluster
import com.rfdiy.openremotetrxlan.logic.cluster.ServeurCluster
import com.rfdiy.openremotetrxlan.logic.cluster.TexteCluster
import com.rfdiy.openremotetrxlan.logic.cluster.TypeServeur

/**
 * Réglages > Cluster DX (lot L8) : indicatif radioamateur et indicatif cibiste (certains opérateurs ont les deux),
 * serveurs (tous actifs par défaut, serveurs ajoutés), filtres d'affichage, durée de vie des spots. Replié par défaut.
 */
/** Demande d'ouvrir Réglages > Cluster DX (pastille de santé du spectre HF) : compteur, chaque appui l'augmente. */
internal object NavCluster {
    val demande = mutableIntStateOf(0)
    fun ouvrir() { demande.intValue++ }
}

internal val PASTILLES = mapOf(
    "green" to Color(0xFF43A047), "orange" to Color(0xFFFB8C00), "red" to Color(0xFFE53935), "grey" to Color.Gray, "off" to Color.Gray,
)

@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ClusterSection() {
    val context = LocalContext.current
    val bandesCb by AffichageCb.etat(context)
    var r by remember(bandesCb) { mutableStateOf(RigHub.reglagesCluster(context)) }
    var ouvert by remember { mutableStateOf(false) }
    var ajout by remember { mutableStateOf(false) }
    fun changer(n: ReglagesCluster) { r = n; RigHub.setReglagesCluster(context, n) }
    val ui by RigHub.ui.collectAsState()
    val vivant = ui.rig.clusterServeurs
    val sante = ui.rig.clusterHealth
    val verif by ClusterVerif.etats.collectAsState()
    val voir = remember { BringIntoViewRequester() }
    // Pastille du spectre touchée : panneau ouvert et amené à l'écran
    val demande = NavCluster.demande.intValue
    var vue by remember { mutableIntStateOf(demande) }
    LaunchedEffect(demande) {
        if (demande != vue) { vue = demande; ouvert = true; kotlinx.coroutines.delay(300); voir.bringIntoView() }
    }
    // Ouverture du panneau : vérification des serveurs de secours (gardée 10 min)
    LaunchedEffect(ouvert) { if (ouvert) ClusterVerif.verifier(context, force = false) }

    Column(Modifier.bringIntoViewRequester(voir), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clickable { ouvert = !ouvert }, verticalAlignment = Alignment.CenterVertically) {
            if (sante != null && r.actif) {
                Box(Modifier.size(12.dp).background(PASTILLES[sante] ?: Color.Gray, CircleShape))
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(Tr.t("lan.cluster.titre"), style = MaterialTheme.typography.titleSmall)
                Text(resume(r) + (if (sante != null && r.actif) " · " + com.rfdiy.openremotetrxlan.logic.Spots.healthLabel(sante) else ""),
                    color = Page.TEXTE_2, style = MaterialTheme.typography.bodySmall)
            }
            Text(if (ouvert) "▴" else "▾", color = Page.MESURE)
        }
        if (ouvert) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppSwitch(checked = r.actif, onCheckedChange = { changer(r.copy(actif = it)) })
                Spacer(Modifier.width(8.dp))
                Text(Tr.t("lan.cluster.actif"), style = MaterialTheme.typography.bodyMedium)
            }
            Text(Tr.t("lan.cluster.texte"), color = Page.TEXTE_2, style = MaterialTheme.typography.bodySmall)

            // Indicatifs : enregistrés par le bouton (chaque frappe referait les connexions)
            var om by remember { mutableStateOf(r.indicatifOm) }
            var cb by remember { mutableStateOf(r.indicatifCb) }
            IndicatifChamp(Tr.t("lan.cluster.indicatif_om"), om) { om = it }
            IndicatifChamp(Tr.t("lan.cluster.indicatif_cb"), cb) { cb = it }
            Text(Tr.t("lan.cluster.indicatif_aide"), color = Page.TEXTE_2, style = MaterialTheme.typography.bodySmall)
            val problemes = listOf(om, cb).filter { it.isNotBlank() }.mapNotNull { TexteCluster.problemeIndicatif(it) }
            problemes.firstOrNull()?.let { Text(Tr.t("lan.cluster.indicatif_$it"), color = Page.TX, style = MaterialTheme.typography.bodySmall) }
            val modifie = om.trim().uppercase() != r.indicatifOm || cb.trim().uppercase() != r.indicatifCb
            OutlinedButton(onClick = { changer(r.copy(indicatifOm = om.trim().uppercase(), indicatifCb = cb.trim().uppercase())) },
                enabled = modifie && problemes.isEmpty()) { Text(Tr.t("lan.cluster.enregistrer")) }

            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Tr.t("lan.cluster.serveurs"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { ClusterVerif.verifier(context, force = true) }, enabled = !verif.enCours && r.actif) {
                    Text(Tr.t("lan.cluster.reverifier"))
                }
            }
            Text(Tr.t("lan.cluster.serveurs_aide"), color = Page.TEXTE_2, style = MaterialTheme.typography.bodySmall)
            if (verif.enCours) {
                // Avancement : au temps (tests en parallèle, 20 s au plus) ou au nombre de serveurs terminés
                var maintenant by remember { mutableStateOf(System.currentTimeMillis()) }
                LaunchedEffect(verif.debutMs) { while (true) { maintenant = System.currentTimeMillis(); kotlinx.coroutines.delay(250) } }
                val partTemps = ((maintenant - verif.debutMs).toFloat() / ClusterVerif.DUREE_MS).coerceIn(0f, 1f)
                val part = maxOf(partTemps, if (verif.total > 0) verif.faits.toFloat() / verif.total else 0f)
                Text(Tr.t("lan.cluster.verification", "f" to verif.faits, "t" to verif.total), style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { part }, modifier = Modifier.fillMaxWidth())
            }
            for (s in r.serveurs) {
                val etat = LigneServeur.de(s, r, vivant[s.id], verif.resultats[s.id], verif.enCours)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppSwitch(checked = s.actif, onCheckedChange = { on ->
                        changer(r.copy(serveurs = r.serveurs.map { if (it.id == s.id) it.copy(actif = on) else it }))
                    })
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(10.dp).background(PASTILLES[etat.pastille] ?: Color.Gray, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.nom, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            if (etat.role.isNotEmpty()) Text(etat.role, style = MaterialTheme.typography.labelSmall,
                                color = if (etat.enService) Page.MESURE else Page.TEXTE_2)
                        }
                        Text(s.adresse, color = Page.TEXTE_2, style = MaterialTheme.typography.bodySmall)
                        if (etat.texte.isNotEmpty()) Text(etat.texte, color = Page.TEXTE_2, style = MaterialTheme.typography.bodySmall)
                    }
                    if (s.perso) TextButton(onClick = { changer(r.copy(serveurs = r.serveurs.filter { it.id != s.id })) }) { Text("✕") }
                }
            }
            if (r.serveurs.count { it.perso } < ReglagesCluster.PERSO_MAX) {
                OutlinedButton(onClick = { ajout = true }) { Text(Tr.t("lan.cluster.ajouter")) }
            }

            HorizontalDivider()
            Text(Tr.t("lan.cluster.filtres"), style = MaterialTheme.typography.titleSmall)
            Text(Tr.t("lan.cluster.modes"), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (m in PlanCluster.MODES) {
                    val nom = if (m == "SSB") Tr.t("spots.mode_ssb") else if (m == "FREEDV") "FreeDV" else m
                    FilterChip(selected = r.modes.isEmpty() || m in r.modes, label = { Text(nom) }, onClick = {
                        val avant = r.modes.ifEmpty { PlanCluster.MODES.toSet() }
                        val apres = if (m in avant) avant - m else avant + m
                        if (apres.isNotEmpty()) changer(r.copy(modes = if (apres.size == PlanCluster.MODES.size) emptySet() else apres))
                    })
                }
            }
            Text(Tr.t("lan.cluster.numerique"), color = Page.TEXTE_2, style = MaterialTheme.typography.bodySmall)
            Choix(Tr.t("lan.cluster.bandes"), PlanCluster.BANDES.map { it.first }, r.bandes) { changer(r.copy(bandes = it)) }
            Choix(Tr.t("lan.cluster.continents"), PlanCluster.CONTINENTS, r.continents) { changer(r.copy(continents = it)) }
            Text(Tr.t("lan.cluster.continents_aide"), color = Page.TEXTE_2, style = MaterialTheme.typography.bodySmall)
            var duree by remember { mutableStateOf(r.dureeMin) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Tr.t("lan.cluster.duree"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text("$duree min", style = MaterialTheme.typography.labelLarge)
            }
            Slider(
                value = duree.toFloat(), valueRange = ReglagesCluster.DUREE_MIN.toFloat()..ReglagesCluster.DUREE_MAX.toFloat(), steps = 10,
                onValueChange = { duree = (Math.round(it / 5f) * 5).coerceIn(ReglagesCluster.DUREE_MIN, ReglagesCluster.DUREE_MAX) },
                onValueChangeFinished = { changer(r.copy(dureeMin = duree)) },
            )
        }
    }
    if (ajout) AjoutServeur(r, onDismiss = { ajout = false }) { s -> changer(r.copy(serveurs = r.serveurs + s)); ajout = false }
}

private fun resume(r: ReglagesCluster): String = when {
    !r.actif -> Tr.t("lan.cluster.resume_arret")
    else -> Tr.t("lan.cluster.resume", "om" to r.indicatifOm.ifEmpty { "—" }, "cb" to r.indicatifCb.ifEmpty { "—" },
        "n" to r.serveurs.count { it.actif })
}

@Composable
private fun IndicatifChamp(label: String, valeur: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        valeur, { onChange(it.take(TexteCluster.INDICATIF_PERSO_MAX)) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Puces à choix multiple ; rien de coché = tout (puce « Toutes »). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choix(titre: String, valeurs: List<String>, choisies: Set<String>, onChange: (Set<String>) -> Unit) {
    Text(titre, style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = choisies.isEmpty(), label = { Text(Tr.t("lan.cluster.toutes")) }, onClick = { onChange(emptySet()) })
        for (v in valeurs) {
            FilterChip(selected = v in choisies, label = { Text(v) }, onClick = {
                val n = if (v in choisies) choisies - v else choisies + v
                onChange(if (n.size == valeurs.size) emptySet() else n)
            })
        }
    }
}

/** Ajout d'un serveur telnet (DXSpider, AR-Cluster, CC Cluster…) : nom, adresse, port, indicatif envoyé. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AjoutServeur(r: ReglagesCluster, onDismiss: () -> Unit, onAjout: (ServeurCluster) -> Unit) {
    var nom by remember { mutableStateOf("") }
    var hote by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var famille by remember { mutableStateOf(Famille.OM) }
    val probleme = ReglagesCluster.problemeServeur(hote, port.toIntOrNull() ?: 0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(Tr.t("lan.cluster.ajouter")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(nom, { nom = it.take(ReglagesCluster.NOM_MAX) }, label = { Text(Tr.t("lan.cluster.nom")) }, singleLine = true)
                OutlinedTextField(hote, { hote = it.trim().take(253) }, label = { Text(Tr.t("lan.cluster.adresse")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text(Tr.t("lan.cluster.port")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(Tr.t("lan.cluster.indicatif_envoye"), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (f in Famille.entries) FilterChip(selected = famille == f, onClick = { famille = f },
                        label = { Text(Tr.t("lan.cluster.famille_" + f.name.lowercase())) })
                }
                if (hote.isNotEmpty() && port.isNotEmpty() && probleme != null) {
                    Text(Tr.t("lan.cluster.serveur_$probleme"), color = Page.TX, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = probleme == null, onClick = {
                val n = (1..99).first { i -> r.serveurs.none { it.id == "perso-$i" } }
                onAjout(ServeurCluster("perso-$n", nom.trim().ifEmpty { hote.trim() }, TypeServeur.TELNET, famille,
                    hote.trim(), port.toInt(), perso = true))
            }) { Text(Tr.t("lan.cluster.ajouter_ok")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(Tr.t("lan.cluster.annuler")) } },
    )
}

/** Ce qu'affiche la ligne d'un serveur : état réel s'il est en service, sinon résultat du dernier test. */
internal data class LigneServeur(val pastille: String, val enService: Boolean, val role: String, val texte: String) {
    companion object {
        fun de(s: ServeurCluster, r: ReglagesCluster, vivant: EtatServeurCluster?, test: TestServeur?, enCours: Boolean): LigneServeur {
            if (!r.actif || !s.actif) return LigneServeur("grey", false, "", "")
            if (s.type == TypeServeur.RBN && !r.rbnUtile) return LigneServeur("grey", false, "", Tr.t("lan.cluster.rbn_sans_cw"))
            if (s.famille == Famille.CB && !r.cbAffiche) return LigneServeur("grey", false, "", Tr.t("lan.cluster.cb_masquee"))
            if (vivant != null && vivant.enService) return LigneServeur(vivant.pastille, true, Tr.t("lan.cluster.en_service"), vivant.texte)
            val role = if (vivant != null) Tr.t("lan.cluster.secours") else ""
            return when {
                test != null -> {
                    val heure = java.time.Instant.ofEpochMilli(test.aMs).atZone(java.time.ZoneId.systemDefault())
                    LigneServeur(test.pastille, false, role, Tr.t("lan.cluster.teste", "h" to "%02d:%02d".format(heure.hour, heure.minute), "texte" to test.texte))
                }
                enCours -> LigneServeur("grey", false, role, Tr.t("lan.cluster.en_test"))
                vivant != null && vivant.pastille == "red" -> LigneServeur("red", false, role, vivant.texte)
                else -> LigneServeur("grey", false, role, Tr.t("lan.cluster.pas_teste"))
            }
        }
    }
}
