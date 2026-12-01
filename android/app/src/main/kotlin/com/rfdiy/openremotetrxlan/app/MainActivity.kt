// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.app

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rfdiy.openremotetrxlan.core.AccountStore
import com.rfdiy.openremotetrxlan.core.AppLang
import com.rfdiy.openremotetrxlan.core.RigHub
import com.rfdiy.openremotetrxlan.logic.LinkStatus

/**
 * Police plus petite que celle de Material (environ 85 %), proche de la page web : il faut placer beaucoup
 * d'informations sur un écran de téléphone (demande de l'utilisateur).
 */
private fun compactTypography(factor: Float = 0.85f): Typography {
    val t = Typography()
    // Japonais : glyphes japonais des kanji (sinon Android peut prendre la forme chinoise si le téléphone n'est pas
    // réglé en japonais)
    val locales = if (com.rfdiy.openremotetrxlan.logic.Tr.lang == "ja") androidx.compose.ui.text.intl.LocaleList("ja-JP") else null
    fun TextStyle.small() = copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor, localeList = locales)
    return Typography(
        displayLarge = t.displayLarge.small(), displayMedium = t.displayMedium.small(), displaySmall = t.displaySmall.small(),
        headlineLarge = t.headlineLarge.small(), headlineMedium = t.headlineMedium.small(), headlineSmall = t.headlineSmall.small(),
        titleLarge = t.titleLarge.small(), titleMedium = t.titleMedium.small(), titleSmall = t.titleSmall.small(),
        bodyLarge = t.bodyLarge.small(), bodyMedium = t.bodyMedium.small(), bodySmall = t.bodySmall.small(),
        labelLarge = t.labelLarge.small(), labelMedium = t.labelMedium.small(), labelSmall = t.labelSmall.small(),
    )
}

class MainActivity : ComponentActivity() {
    /**
     * Clavier physique (tablette, housse-clavier, ChromeOS ; lot A5) : Échap = STOP, comme le bouton (couper est toujours
     * permis ; la session n'envoie rien sans liaison). AUCUNE touche ne fait émettre (décision de l'utilisateur, 2026-11-09).
     */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) {
            RigHub.stop()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLang.apply(this)                                       // langue choisie, sinon celle du téléphone
        enableEdgeToEdge()
        volumeControlStream = AudioManager.STREAM_MUSIC          // touches de volume = volume de la réception
        val store = AccountStore(this)
        setContent {
            MaterialTheme(
                colorScheme = Page.scheme,                         // couleurs de la page web (thème par défaut)
                typography = compactTypography(),
            ) {
                Box(Modifier.fillMaxSize()) {
                    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
                        App(store, Modifier.padding(padding))
                    }
                    Splash()
                    AvisTraductionDialog()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        RigHub.premierPlan = true
    }

    /**
     * Sortie de l'application (autre application, écran verrouillé), hors simple rotation : le service le voit et le
     * cœur de sécurité repasse en réception, sauf session média (Android Auto, PTT par les boutons) : règle 6, lot L6.
     */
    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        RigHub.premierPlan = false
    }

    /**
     * Image de lancement (docs/images/logo-openremotetrx-lan.png en `splash.webp`, 3 s, un toucher la passe) ;
     * pas à chaque rotation de l'écran. Rien n'est bloqué derrière : la connexion se prépare pendant ce temps.
     */
    @Composable
    private fun Splash() {
        var shown by rememberSaveable { mutableStateOf(true) }
        LaunchedEffect(Unit) { delay(3000); shown = false }
        AnimatedVisibility(visible = shown, exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Page.FOND_ACCUEIL).clickable { shown = false },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painterResource(R.drawable.splash), contentDescription = "openRemoteTRXlan",
                    contentScale = ContentScale.Fit, modifier = Modifier.padding(12.dp).clip(RoundedCornerShape(16.dp)),
                )
            }
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    @Composable
    private fun App(store: AccountStore, modifier: Modifier) {
        val ui by RigHub.ui.collectAsStateWithLifecycle()
        // Autorisations demandées à la connexion : micro (sinon réception seule), notifications (Android 13+).
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { pending?.invoke() }
        if (ui.rig.status == LinkStatus.DISCONNECTED) {
            StationScreen(store, ui, modifier, typedPassword, { typedPassword = it }) { account, password ->
                val connect = {
                    pending = null
                    RigHub.connect(this, account, password, useMic = granted(Manifest.permission.RECORD_AUDIO))
                }
                val missing = buildList {
                    if (!granted(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (missing.isEmpty()) connect() else {
                    pending = connect
                    ask.launch(missing.toTypedArray())
                }
            }
        } else {
            RigScreen(ui, modifier, onDisconnect = { RigHub.disconnect(this) })
        }
    }

    private var pending: (() -> Unit)? = null

    /** Dernier mot de passe saisi (jamais écrit sur le téléphone s'il n'est pas « mémorisé »). */
    private var typedPassword = ""
}
