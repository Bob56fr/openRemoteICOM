// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.rfdiy.openremotetrxlan.icomlan.ConfigClient
import com.rfdiy.openremotetrxlan.icomlan.EcouteurClient
import com.rfdiy.openremotetrxlan.icomlan.EtatClient
import com.rfdiy.openremotetrxlan.icomlan.ParametresSon
import com.rfdiy.openremotetrxlan.icomlan.reseau.LienUdp
import com.rfdiy.openremotetrxlan.logic.Bande
import com.rfdiy.openremotetrxlan.logic.ConfigSecurite
import com.rfdiy.openremotetrxlan.logic.Format
import com.rfdiy.openremotetrxlan.logic.HeadsetMic
import com.rfdiy.openremotetrxlan.logic.HeadsetMicStep
import com.rfdiy.openremotetrxlan.logic.LinkAlert
import com.rfdiy.openremotetrxlan.logic.LinkStatus
import com.rfdiy.openremotetrxlan.logic.MediaAction
import com.rfdiy.openremotetrxlan.logic.MediaKey
import com.rfdiy.openremotetrxlan.logic.MediaKeys
import com.rfdiy.openremotetrxlan.logic.MemoireEnRam
import com.rfdiy.openremotetrxlan.logic.ModelePoste
import com.rfdiy.openremotetrxlan.logic.RigSession
import com.rfdiy.openremotetrxlan.logic.RigState
import com.rfdiy.openremotetrxlan.logic.Tr
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Service au premier plan, SEUL propriétaire de la connexion avec le POSTE (protocole réseau Icom, :icomlan).
 *
 * Fils : le client Icom et la session ([RigSession]) vivent sur le fil du lien UDP ([LienUdp]) ; les vues passent
 * par [onRig]. Sans liaison, le fil « rig » sert de file d'attente. Toutes les heures : `SystemClock.elapsedRealtime`.
 *
 * Garde la réception écran éteint (verrous de veille et Wi-Fi), affiche une notification permanente avec STOP,
 * et applique la sécurité d'émission (CAHIER-DES-CHARGES.md § 6) par [RigSession] et sa [com.rfdiy.openremotetrxlan.logic.SecuriteEmission].
 * Son (lot L4) : [SonReception] joue le son reçu ; [SonEmission] n'ouvre le micro que pendant l'émission. Si le micro se
 * tait, plus rien ne part et le chien de garde de la sécurité d'émission remet le poste en réception en 500 ms.
 */
class RigService : Service() {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "rig") }
    private val scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
    private val modele = ModelePoste.charger("IC-7300MK2")
    private lateinit var session: RigSession
    private lateinit var sounds: LinkSounds
    @Volatile private var lien: LienUdp? = null
    private var request: RigHub.Request? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var focus: AudioFocusRequest? = null
    private var userMuted = false
    private var focusLost = false
    private var wasMine = false
    private var lastNotification = ""
    private var foreground = false
    private var commListener: Any? = null                         // AudioManager.OnCommunicationDeviceChangedListener (Android 12+)
    private var deviceAddedAt: Long? = null
    private var lastMediaKeyAt: Long? = null
    private var headsetMic = false
    private val headsetCall = HeadsetMic()
    private var headsetName = ""
    private var reseau: ConnectivityManager.NetworkCallback? = null
    private var reception: SonReception? = null
    private var prise: AudioTap? = null
    /** Micro : chaque tranche part sur le fil du lien, seulement si la sécurité veut encore du son. */
    private val emission = SonEmission { tranche ->
        lien?.executer { c, t ->
            if (session.doitEnvoyerSon && c.envoyerSon(tranche, t)) session.surSonEmis(t)
        }
    }
    private var micVoulu = false                                  // fil du lien
    private var micOuverture: Job? = null                         // fil « rig »
    private var prochainCasque = 0L                               // fil du lien
    /** Le micro de l'émission en cours est celui du casque (réglage pris ET casque connecté). */
    @Volatile private var casqueActif = false
    private var roger: com.rfdiy.openremotetrxlan.logic.GenerateurRoger? = null   // fil du lien
    private var dernierRoger = 0L                                 // fil du lien
    private var debutRediffusion = -1L                            // fil du lien
    private var tranchesRediffusion = 0L                          // fil du lien
    private var dernierRelevé = 0L                                // fil du lien
    private var dernierContexte = 0L                              // fil du lien
    private var dernierAuto = 0L                                  // fil du lien
    @Volatile private var projection = false
    /** Cluster DX (lot L8) : connecté aux serveurs pendant la liaison avec le poste seulement. */
    private var cluster: ClusterAndroid? = null

    /**
     * Android Auto projette-t-il vraiment l'écran de la voiture ? Android Auto reste lié au lecteur même sans voiture
     * (constat du 2026-12-01) : on lit son état de connexion (fournisseur « androidx.car.app.connection », 2 =
     * projection). Illisible = pas de voiture (en cas de doute, réception).
     */
    private fun lireProjection(): Boolean = runCatching {
        contentResolver.query(android.net.Uri.parse("content://androidx.car.app.connection"), arrayOf("CarConnectionState"), null, null, null)
            ?.use { c -> c.moveToFirst() && c.getInt(0) == 2 }
    }.getOrNull() ?: false

    /**
     * Relevé de la règle 6 (lot L6) : application visible, voiture, boutons, mode conduite, écran, appel. Le cœur
     * (SecuriteEmission) décide ; ici, seulement lire Android.
     */
    private fun capteurs(): com.rfdiy.openremotetrxlan.logic.CapteursAppli {
        val pm = getSystemService(PowerManager::class.java)
        val kg = getSystemService(android.app.KeyguardManager::class.java)
        val mode = getSystemService(AudioManager::class.java)?.mode
        return com.rfdiy.openremotetrxlan.logic.CapteursAppli(
            premierPlan = RigHub.premierPlan,
            voiture = RigMedia.voiture && projection,
            boutonsPtt = RigMedia.boutons,
            conduiteManuelle = getSharedPreferences(RigHub.PREFS, MODE_PRIVATE).getBoolean(RigHub.PREF_DRIVING, false),
            ecranVerrouille = pm?.isInteractive == false || kg?.isKeyguardLocked == true,
            appelTelephone = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE,
            sonPrisPourUnMoment = focusLost,
        )
    }
    private var reseauActuel: Network? = null
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) {
            onRig { _, t -> deviceAddedAt = t }                     // casque ou voiture arrivé : « lecture » automatique ignorée
        }
    }

    private fun now(): Long = SystemClock.elapsedRealtime()

    /** Exécute [block] sur le fil de la session : celui du lien s'il existe, sinon le fil « rig ». */
    internal fun onRig(block: (RigSession, Long) -> Unit) {
        val l = lien
        if (l != null) l.executer { _, t -> block(session, t) } else executor.execute { block(session, now()) }
    }

    override fun onCreate() {
        super.onCreate()
        AppLang.apply(this)
        sounds = LinkSounds(this)
        headsetMic = getSharedPreferences(RigHub.PREFS, MODE_PRIVATE).getBoolean(RigHub.PREF_HEADSET_MIC, false)
        session = nouvelleSession(null)
        RigHub.service = this
        createChannel()
        SondeGel.demarrer()
    }

    private fun nouvelleSession(compte: StationAccount?): RigSession {
        val s = RigSession(
            modele,
            ConfigSecurite(Bande.FRANCE_HF_50),
            if (compte != null) MemoireReglagesPrefs(this, compte.id) else MemoireEnRam(),
            { trame -> lien?.let { it.client.envoyerCiv(trame, now()) } ?: false },
            { lien?.client?.capacites?.emissionPermise == true },
            memoires = if (compte != null) MemoryStore(this).load(compte.id) else emptyList(),
            bandes = if (compte != null) BandStore(this).load(compte.id) else emptyMap(),
        )
        s.onChange = { state -> onState(state) }
        s.onSpectre = { frame -> RigHub.publishSpectrum(frame) }
        s.onAlerte = { kind -> sounds.play(kind) }
        s.onBip = { sounds.play(LinkAlert.SWR_HIGH) }
        val prefs = getSharedPreferences(RigHub.PREFS, MODE_PRIVATE)
        s.setBandes(now(), RigHub.planBandes(this), prefs.getBoolean(RigHub.PREF_HORS_BANDES, false))
        s.setRogerBip(com.rfdiy.openremotetrxlan.logic.TypeRoger.deCle(prefs.getString(RigHub.PREF_ROGER, null)).dureeMs)
        s.setTotAppli(now(), prefs.getInt(RigHub.PREF_TOT_APPLI, 60))
        if (compte != null) {
            val audio = AudioPosteStore(this)
            s.setNiveauLan(now(), audio.niveauLan(compte.id))
            s.setAfSqlLan(now(), audio.afSqlLan(compte.id))
            SquelchStore(this).load(compte.id)?.let { s.setSquelchCal(now(), it) }
            s.onMemoires = { m -> MemoryStore(this).save(compte.id, m) }
            s.onBandes = { b -> BandStore(this).save(compte.id, b) }
        }
        return s
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val asked = RigHub.pending
                RigHub.pending = null
                if (asked == null) {
                    if (!foreground) stopSelf()
                    return START_NOT_STICKY
                }
                val req = goForeground(asked) ?: return START_NOT_STICKY   // micro refusé par Android : réception seule
                executor.execute {
                    request = req
                    session = nouvelleSession(req.account)
                    RigHub.resetSpectrum()
                    RigHub.publish { it.copy(station = req.account, micAllowed = req.useMic) }
                    applyMute()
                    session.begin(now())
                    ouvrirLien(req)
                }
            }
            ACTION_STOP -> onRig { s, t -> s.stop(t) }
            ACTION_DISCONNECT -> userDisconnect()
            else -> if (!foreground) stopSelf()
        }
        return START_NOT_STICKY                                   // jamais relancé seul par Android : réception par défaut
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Application retirée des récentes : on se déconnecte proprement (PTT à 0, réglages remis, jeton rendu). */
    override fun onTaskRemoved(rootIntent: Intent?) {
        userDisconnect()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        RigHub.service = null
        releaseMedia()
        lien?.let { l ->
            l.executer { _, t -> session.onChange = null; session.disconnect(t, remettreReglages = true) }
            runCatching { l.fermer(1500) }
        }
        lien = null
        arreterCluster()
        closeMic()
        reception?.arreter()
        reception = null
        scope.cancel()
        executor.shutdown()
        releaseLocks()
        abandonFocus()
        RigHub.publish { it.copy(rig = it.rig.copy(status = LinkStatus.DISCONNECTED, ptt = null, state = null, armed = false)) }
        super.onDestroy()
    }

    /** Déconnexion voulue : STOP, réglages d'origine remis, puis fermeture propre (jeton rendu au poste). */
    internal fun userDisconnect() {
        val l = lien
        if (l == null) {
            executor.execute { session.disconnect(now(), remettreReglages = false); request = null; finish() }
            return
        }
        l.executer { _, t -> session.disconnect(t, remettreReglages = true) }
        executor.execute {
            Thread.sleep(400)                                      // le temps que STOP et les réglages partent
            runCatching { l.fermer(1500) }
            lien = null
            request = null
            finish()
        }
    }

    /** Waterfall audio affiché (prise) ou non (null). */
    internal fun setAudioSink(sink: AudioTap?) {
        executor.execute {
            prise = sink
            reception?.prise = sink
        }
    }

    internal fun setGainRx(db: Int) {
        executor.execute { reception?.gainDb = db.toFloat() }
    }

    internal fun setNiveauLan(v: Int) {
        executor.execute { request?.let { AudioPosteStore(this).saveNiveauLan(it.account.id, v) } }
        onRig { s, t -> s.setNiveauLan(t, v) }
    }

    internal fun setAfSqlLan(on: Boolean) {
        executor.execute { request?.let { AudioPosteStore(this).saveAfSqlLan(it.account.id, on) } }
        onRig { s, t -> s.setAfSqlLan(t, on) }
    }

    /** Étalonnage du squelch enregistré (ou effacé, null) pour le poste connecté. */
    internal fun saveSquelchCal(points: List<Double>?) {
        executor.execute { request?.let { SquelchStore(this).save(it.account.id, points) } }
        onRig { s, t -> s.setSquelchCal(t, points) }
    }

    internal fun setMuted(on: Boolean) {
        executor.execute {
            userMuted = on
            applyMute()
        }
    }

    // ------------------------------------------------------------------ connexion

    private fun ouvrirLien(req: RigHub.Request) {
        val ecouteur = object : EcouteurClient {
            override fun surEtat(etat: EtatClient, detail: String) {
                session.surEtatClient(now(), etat, detail)
                if (etat == EtatClient.REFUSE) executor.execute { lien = null; request = null; finish() }
            }
            override fun surCiv(trame: ByteArray) = session.surCiv(now(), trame)
            override fun surSon(echantillons: ByteArray) {
                reception?.ajouter(echantillons)
                session.surSonRecu(echantillons)                   // rediffusion : enregistrement en réception seulement
            }
        }
        val config = ConfigClient(req.account.user, req.password, "openRemoteTRXlan", ParametresSon(emission = req.useMic))
        val l = try {
            LienUdp(req.account.url.trim(), config, ecouteur, horloge = ::now)
        } catch (e: Exception) {
            session.note(now(), e.message ?: e.toString(), warn = true)
            return
        }
        l.apresTic = { c, t ->
            if (t - dernierRelevé >= 1000) {
                dernierRelevé = t
                session.mesureLiaison(t, com.rfdiy.openremotetrxlan.logic.MesureLiaison(
                    t, c.controle.allerRetourMs, c.son.paquetsRecus, c.son.paquetsPerdus,
                    c.controle.renvoisDemandes + c.civ.renvoisDemandes + c.son.renvoisDemandes,
                    reception?.trous ?: 0, c.silenceMs(t),
                ))
            }
            session.pilote.securite.micCasque = casqueActif
            if (t - dernierAuto >= 2000) {                              // Android Auto vraiment projeté ?
                dernierAuto = t
                val p = lireProjection()
                if (p != projection) Log.i("ORTRXlan", "Projection Android Auto : $p")
                projection = p
                if (!p && RigHub.ui.value.carConnected) RigHub.carConnected(false)
            }
            if (t - dernierContexte >= 250) {                           // règle 6 : relu 4 fois par seconde
                dernierContexte = t
                val ctx = capteurs().contexte()
                if (ctx != session.pilote.contexte) session.setContexte(t, ctx)
            }
            SondeGel.ticLiaison()
            session.tick(t, c.silenceMs(t))
            // Roger bip : le son d'émission est le bip (fabriqué ici), le micro se ferme.
            if (session.enRoger) {
                val g = roger ?: com.rfdiy.openremotetrxlan.logic.GenerateurRoger(
                    com.rfdiy.openremotetrxlan.logic.TypeRoger.deCle(getSharedPreferences(RigHub.PREFS, MODE_PRIVATE).getString(RigHub.PREF_ROGER, null)),
                ).also { roger = it }
                if (t - dernierRoger >= 20 && session.doitEnvoyerSon) {
                    if (c.envoyerSon(g.tranche(), t)) session.surSonEmis(t)
                    dernierRoger = t
                }
            } else roger = null
            // Rediffusion du son reçu : l'enregistrement remplace le micro (émission confirmée), 20 ms par tranche,
            // sans prendre de retard (au plus 3 tranches par tic). À la fin, la session envoie STOP.
            if (session.enRediffusion) {
                if (debutRediffusion < 0) { debutRediffusion = t; tranchesRediffusion = 0L }
                var n = 0
                while (n < 3 && tranchesRediffusion * 20 <= t - debutRediffusion && session.doitEnvoyerSon) {
                    val tr = session.trancheRediffusion(t) ?: break
                    if (c.envoyerSon(tr, t)) session.surSonEmis(t)
                    tranchesRediffusion++
                    n++
                }
            } else debutRediffusion = -1L
            val voulu = session.doitEnvoyerSon && req.useMic && !session.enRoger && !session.rediffusionActive
            if (voulu != micVoulu) {
                micVoulu = voulu
                executor.execute { setMicOpen(voulu) }
            }
            if (casqueActif && t >= prochainCasque) {
                prochainCasque = t + 400
                executor.execute { if (foreground) headsetStep(headsetCall.tick(now())) }
            }
        }
        reception = SonReception().also {
            it.muet = userMuted || focusLost
            it.gainDb = getSharedPreferences(RigHub.PREFS, MODE_PRIVATE).getInt(RigHub.PREF_GAIN_RX, 0).toFloat()
            it.prise = prise
            it.demarrer()
        }
        lien = l
        l.demarrer()
        surveillerReseau()
        arreterCluster()
        cluster = ClusterAndroid(this) { vue -> onRig { s, t -> s.majCluster(t, vue) } }.also { it.demarrer() }
    }

    /** Réglages > Cluster DX changés : appliqués aussitôt (filtres) ou connexions refaites (serveurs, indicatifs). */
    internal fun reglerCluster(r: com.rfdiy.openremotetrxlan.logic.cluster.ReglagesCluster) {
        executor.execute { cluster?.regler(r) }
    }

    private fun arreterCluster() {
        cluster?.arreter()
        cluster = null
    }

    /** Changement de réseau (Wi-Fi <-> 4G) : retour en réception (§ 6.2, règle 6). */
    private fun surveillerReseau() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        reseauActuel = cm.activeNetwork
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (reseauActuel != null && network != reseauActuel) onRig { s, t -> s.surChangementReseau(t) }
                reseauActuel = network
                lien?.executer { c, t -> c.reseauRevenu(t) }       // reprise rapide après une coupure
            }
            override fun onLost(network: Network) {
                if (network == reseauActuel) onRig { s, t -> s.surChangementReseau(t) }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }.onSuccess { reseau = cb }
    }

    private fun oublierReseau() {
        val cb = reseau ?: return
        runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
        reseau = null
    }

    /** Publie l'état, bips d'émission, notification ; fin du service si déconnecté. */
    private var dernierPtt = ""

    private fun onState(state: RigState) {
        RigHub.publish { it.copy(rig = state) }
        // Diagnostic : chaque changement de l'état d'émission affiché, dans le journal
        val p = state.ptt?.let { "état=${state.state?.ptt?.state} mine=${it.mine} tx=${it.transmitting} armé=${state.armed} liaison=${state.status}" } ?: "aucun (${state.status})"
        if (p != dernierPtt) { dernierPtt = p; Log.i("ORTRXlan", "PTT : $p") }
        val mine = state.ptt?.let { it.mine && it.transmitting } ?: false
        if (mine != wasMine && !(mine && headsetMic)) sounds.txBeep(mine)
        wasMine = mine
        updateNotification(state)
    }

    private fun finish() {
        SondeGel.finLiaison()
        arreterCluster()
        oublierReseau()
        closeMic()
        reception?.arreter()
        reception = null
        releaseLocks()
        abandonFocus()
        releaseHeadsetMic()
        runCatching { getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(devices) }
        Handler(mainLooper).post { releaseMedia() }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        RigHub.publish { it.copy(rig = it.rig.copy(status = LinkStatus.DISCONNECTED, ptt = null, state = null, armed = false)) }
        stopSelf()
    }

    // ------------------------------------------------------------------ premier plan, veille, focus audio

    /**
     * Premier plan. Lancé depuis la voiture, application en arrière-plan : Android peut refuser le micro (Android 14+)
     * => réception seule (le PTT reste impossible, jamais d'émission sans micro) ; tout refusé => rien (null).
     */
    private fun goForeground(request: RigHub.Request): RigHub.Request? {
        var req = request
        val note = buildNotification(req.account.name, Tr.t("rigservice.connecting"), "", false)
        val media = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        val withMic = if (Build.VERSION.SDK_INT >= 30) media or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else media
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, note, if (req.useMic) withMic else media)
        } catch (e: RuntimeException) {                           // SecurityException, ForegroundServiceStartNotAllowedException
            if (!req.useMic) return refuseStart()
            try {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, note, media)
            } catch (e2: RuntimeException) {
                return refuseStart()
            }
            req = req.copy(useMic = false)
            RigHub.carNotice(Tr.t("rigservice.car_rx_only"))
        }
        foreground = true
        acquireLocks()
        requestFocus()
        getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(devices, Handler(mainLooper))
        refreshMediaSession()
        if (headsetMic) useHeadsetMic()
        return req
    }

    private fun refuseStart(): RigHub.Request? {
        RigHub.carNotice(Tr.t("rigservice.car_start_refused"))
        if (!foreground) stopSelf()
        return null
    }

    /** Fil « rig » : micro voulu par la sécurité d'émission (casque Bluetooth en mode appel si ce réglage est pris). */
    private fun setMicOpen(open: Boolean) {
        // Réglage « micro du casque » pris mais aucun casque connecté : micro du TÉLÉPHONE (constat du 2026-12-01 :
        // refuser l'émission faisait se comporter le PTT comme un poussoir). Le choix est fait à l'ouverture.
        if (open) {
            val am = getSystemService(AudioManager::class.java)
            casqueActif = headsetMic && am != null && headsetDevice(am) != null
            if (headsetMic && !casqueActif) onRig { s, t -> s.note(t, Tr.t("lan.micro_repli_telephone")) }
        }
        Log.i(TAG, "micro voulu : $open (réglage casque : $headsetMic, casque connecté : $casqueActif)")
        if (casqueActif) headsetStep(headsetCall.micWanted(open, now())) else if (open) openMicAfterBeep() else closeMic()
    }

    /**
     * Fil « rig ». Le bip de prise sort du haut-parleur au début de l'émission : le micro ne s'ouvre que
     * MIC_AFTER_BEEP_MS plus tard (sinon on l'entendrait sur l'air). Bien avant la fin de la grâce du chien de
     * garde (500 + 500 ms). Fermeture toujours immédiate.
     */
    private fun openMicAfterBeep() {
        if (emission.ouvert || micOuverture?.isActive == true) return
        micOuverture = scope.launch {
            delay(MIC_AFTER_BEEP_MS)
            micOuverture = null
            val am = getSystemService(AudioManager::class.java)
            Log.i(TAG, "micro ouvert ; appareil de communication : ${am?.communicationDevice?.productName} (type ${am?.communicationDevice?.type}), mode ${am?.mode}")
            emission.ouvrir()
        }
    }

    private fun closeMic() {
        micOuverture?.cancel()
        micOuverture = null
        emission.fermer()
    }

    // ------------------------------------------------------------------ casque et volant

    /**
     * Session média commune (RigMedia, partagée avec la voiture) : prise pour les touches selon le réglage (fil
     * principal). Sans réglage ni voiture, fermée : les touches restent aux autres applications.
     */
    internal fun refreshMediaSession() {
        Handler(mainLooper).post {
            val want = foreground && getSharedPreferences(RigHub.PREFS, MODE_PRIVATE).getBoolean(RigHub.PREF_MEDIA_PTT, false)
            if (want) RigMedia.acquire(this, RigMedia.USER_BUTTONS) else RigMedia.release(RigMedia.USER_BUTTONS)
        }
    }

    private fun releaseMedia() = RigMedia.release(RigMedia.USER_BUTTONS)

    /** Touche du casque ou du volant avec « PTT par le bouton » (fil principal) : vrai si consommée. */
    internal fun mediaButton(intent: Intent): Boolean {
        val event = keyEvent(intent) ?: return false
        val key = keyOf(event.keyCode)
        if (key == MediaKey.OTHER) return false
        if (event.action == KeyEvent.ACTION_DOWN) executor.execute { onMediaKey(key, event.repeatCount) }
        return true                                                 // appui et relâchement consommés : rien d'autre ne démarre
    }

    private fun keyEvent(intent: Intent): KeyEvent? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }

    private fun keyOf(code: Int): MediaKey = when (code) {
        KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> MediaKey.TOGGLE
        KeyEvent.KEYCODE_MEDIA_PLAY -> MediaKey.PLAY
        KeyEvent.KEYCODE_MEDIA_PAUSE -> MediaKey.PAUSE
        KeyEvent.KEYCODE_MEDIA_STOP -> MediaKey.STOP
        else -> MediaKey.OTHER
    }

    /** Sur le fil « rig » : même chemin que le bouton PTT de l'écran (« Émission autorisée » exigée). */
    private fun onMediaKey(key: MediaKey, repeat: Int) {
        Log.i(TAG, "touche média : $key (répétition $repeat)")
        val t = now()
        val snap = session.snapshot
        val mine = snap.ptt?.mine == true
        val sinceDevice = deviceAddedAt?.let { t - it }
        val sinceLast = lastMediaKeyAt?.let { t - it }
        val action = MediaKeys.decide(key, repeat, mine, sinceDevice, sinceLast)
        val name = key.name.lowercase()
        if (action != MediaAction.TOGGLE) {
            if (repeat == 0) session.note(t, Tr.t("rigservice.media_key_ignored", "name" to name, "why" to MediaKeys.ignoredWhy(key, repeat, mine, sinceDevice, sinceLast)))
            return
        }
        lastMediaKeyAt = t
        session.note(t, if (mine) Tr.t("rigservice.media_key_end", "name" to name) else Tr.t("rigservice.media_key_request", "name" to name))
        if (!mine && (!snap.armed || request?.useMic != true || snap.ptt?.transmitting == true)) {
            sounds.refused()                                       // refus audible : l'écran n'est peut-être pas visible
        }
        session.pressPtt(t)                                        // journal : motif du refus éventuel
    }

    /**
     * Micro du casque Bluetooth (Android 12+), à la connexion : rien n'est basculé, la réception reste en mode musique
     * (le bouton du casque y arrive comme Lecture/Pause). On suit seulement l'appareil de communication.
     */
    private fun useHeadsetMic() {
        val am = getSystemService(AudioManager::class.java) ?: return
        val text = if (Build.VERSION.SDK_INT < 31) {
            Tr.t("rigservice.headset_needs_android12")
        } else {
            watchCommunicationDevice(am)
            headsetDevice(am)?.let { Tr.t("rigservice.headset_ready", "device" to it.productName) }
                ?: Tr.t("rigservice.no_headset")
        }
        RigHub.publish { it.copy(headsetMic = text) }
    }

    @androidx.annotation.RequiresApi(31)
    private fun headsetDevice(am: AudioManager): AudioDeviceInfo? = am.availableCommunicationDevices.firstOrNull { isHeadset(it) }

    private fun isHeadset(device: AudioDeviceInfo?): Boolean =
        device?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || device?.type == AudioDeviceInfo.TYPE_BLE_HEADSET

    /**
     * Appareil de communication changé. Pendant l'émission, le casque qui sort du mode appel (son bouton « raccroche »
     * l'appel virtuel : Android le termine lui-même, relevé sur le S25 le 2026-11-01) = fin d'émission (HeadsetMic).
     */
    @androidx.annotation.RequiresApi(31)
    private fun watchCommunicationDevice(am: AudioManager) {
        if (commListener != null) return
        val listener = AudioManager.OnCommunicationDeviceChangedListener { current ->
            executor.execute { if (headsetMic && foreground) headsetStep(headsetCall.routed(isHeadset(current))) }
        }
        am.addOnCommunicationDeviceChangedListener(mainExecutor, listener)
        commListener = listener
    }

    /** Sur le fil « rig » : applique une décision de HeadsetMic (logic, testée). */
    private fun headsetStep(step: HeadsetMicStep) {
        if (step != HeadsetMicStep.None) Log.i(TAG, "casque : $step")
        when (step) {
            HeadsetMicStep.None -> Unit
            HeadsetMicStep.Route -> routeToHeadset()
            HeadsetMicStep.OpenMic -> {
                sounds.txBeep(true)                                    // « parlez après le bip »
                openMicAfterBeep()                                     // micro ouvert une fois le bip fini
                RigHub.publish { it.copy(headsetMic = Tr.t("rigservice.headset_mic_tx", "device" to headsetName)) }
            }
            HeadsetMicStep.Release -> {
                closeMic()
                releaseRoute()
            }
            is HeadsetMicStep.Stop -> {
                closeMic()
                releaseRoute()
                if (step.failure) sounds.refused()
                executor.execute { session.stop(now(), step.why) }   // hors du rappel de la session en cours
            }
        }
    }

    /** Casque en mode appel pour l'émission ; le micro ne s'ouvre qu'à la confirmation (headsetStep, OpenMic). */
    private fun routeToHeadset() {
        val am = getSystemService(AudioManager::class.java)
        if (am == null || Build.VERSION.SDK_INT < 31) {
            headsetStep(headsetCall.routeFailed(Tr.t("rigservice.route_needs_android12")))
            return
        }
        val device = headsetDevice(am)
        if (device == null) {
            headsetStep(headsetCall.routeFailed(Tr.t("rigservice.route_no_headset")))
            return
        }
        headsetName = device.productName.toString()
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        if (!am.setCommunicationDevice(device)) {
            headsetStep(headsetCall.routeFailed(Tr.t("rigservice.route_refused")))
        } else if (isHeadset(am.communicationDevice)) {
            headsetStep(headsetCall.routed(true))                  // déjà en place : aucun changement ne sera signalé
        }
    }

    /** Casque rendu à la musique (réception). */
    private fun releaseRoute() {
        val am = getSystemService(AudioManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
            am.mode = AudioManager.MODE_NORMAL
        }
        if (headsetMic && foreground) useHeadsetMic()             // texte des réglages : prêt ou absent
    }

    private fun releaseHeadsetMic() {
        if (!headsetMic) return
        headsetCall.reset()
        val am = getSystemService(AudioManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 31) (commListener as? AudioManager.OnCommunicationDeviceChangedListener)?.let {
            runCatching { am.removeOnCommunicationDeviceChangedListener(it) }
        }
        commListener = null
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
            am.mode = AudioManager.MODE_NORMAL
        }
        RigHub.publish { it.copy(headsetMic = "") }
    }

    private fun acquireLocks() {
        if (wakeLock == null) {
            // Sans limite de durée : l'écoute écran éteint dure toute la connexion ; relâché par finish().
            wakeLock = getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "openRemoteTRX:rig")
                ?.apply { setReferenceCounted(false); acquire() }
        }
        if (wifiLock == null) {
            wifiLock = applicationContext.getSystemService(WifiManager::class.java)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "openRemoteTRX:rig")
                ?.apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun releaseLocks() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        wifiLock?.let { if (it.isHeld) it.release() }
        wifiLock = null
    }

    /** Vrai si le focus est tenu (déjà, ou accordé à l'instant). */
    private fun requestFocus(): Boolean {
        if (focus != null) return true
        val am = getSystemService(AudioManager::class.java) ?: return false
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change -> executor.execute { onFocus(change) } }
            .build()
        if (am.requestAudioFocus(req) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false   // appel en cours : plus tard
        focus = req
        return true
    }

    private fun abandonFocus() {
        val req = focus ?: return
        getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(req)
        focus = null
    }

    /**
     * Lecture demandée (écran de la voiture, Lecture / Pause) ou voiture connectée : reprendre le son. Sans cela, une perte
     * du focus jamais rendue par Android (assistant, guidage, appel par la voiture) laissait la réception muette jusqu'à
     * la relance de l'application (essai Android Auto du 2026-11-05).
     */
    internal fun regainAudio() {
        executor.execute {
            if (!foreground) return@execute
            if (!focusLost && focus != null) return@execute
            abandonFocus()
            if (!requestFocus()) {
                session.note(now(), Tr.t("rigservice.focus_busy"))
                return@execute
            }
            if (focusLost) session.note(now(), Tr.t("rigservice.focus_back"), false)
            focusLost = false
            applyMute()
        }
    }

    /** E5 : focus perdu (appel entrant, autre application) pendant SON émission => STOP ; réception muette. */
    private fun onFocus(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (change == AudioManager.AUDIOFOCUS_LOSS) focus = null     // demande morte : la prochaine lecture la refait
                if (session.snapshot.ptt?.let { it.mine && it.transmitting } == true) session.stop(now(), Tr.t("rigservice.focus_lost_tx"))
                // Appel (perte passagère) : réception muette jusqu'au retour du son. Perte définitive (autre application de
                // musique) : la réception continue, sinon elle resterait muette sans raison visible (essai du 2026-10-29).
                if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    focusLost = true
                    session.note(now(), Tr.t("rigservice.focus_lost_muted"))
                } else {
                    session.note(now(), Tr.t("rigservice.focus_lost_continue"))
                }
                applyMute()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                focusLost = false
                applyMute()
            }
        }
    }

    private fun applyMute() {
        val muted = userMuted || focusLost
        reception?.muet = muted
        RigHub.publish { it.copy(muted = userMuted) }
    }

    // ------------------------------------------------------------------ notification

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL, Tr.t("rigservice.channel_name"), NotificationManager.IMPORTANCE_LOW).apply {
            description = Tr.t("rigservice.channel_description")
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun updateNotification(state: RigState) {
        if (!foreground) return
        val name = request?.account?.name ?: Tr.t("rigservice.station")
        val ptt = state.ptt
        val status = when (state.status) {
            LinkStatus.CONNECTED -> when {
                ptt == null -> Tr.t("rigservice.connected")
                ptt.mine && ptt.transmitting -> ptt.totSeconds?.let { Tr.t("rigservice.tx_in_progress_time", "time" to Format.duration(it)) } ?: Tr.t("rigservice.tx_in_progress")
                ptt.transmitting -> Tr.t("rigservice.other_client", "label" to ptt.label)
                else -> ptt.label
            }
            LinkStatus.RECONNECTING -> Tr.t("rigservice.reconnecting")
            LinkStatus.CONNECTING -> Tr.t("rigservice.connecting")
            LinkStatus.DISCONNECTED -> Tr.t("rigservice.disconnected")
        }
        val rig = state.state?.rig
        val detail = if (rig != null && state.status == LinkStatus.CONNECTED) "${Format.frequency(rig.frequencyHz)} ${rig.mode ?: ""}".trim() else "" // i18n-ok
        val key = "$name|$status|$detail"
        if (key == lastNotification) return
        lastNotification = key
        val canStop = state.status == LinkStatus.CONNECTED
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification(name, status, detail, canStop))
    }

    private fun buildNotification(name: String, status: String, detail: String, canStop: Boolean): Notification {
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_rig)
            .setContentTitle("$name — $status")
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
        if (canStop) builder.addAction(0, "STOP", servicePending(ACTION_STOP, 1))
        builder.addAction(0, Tr.t("common.disconnect"), servicePending(ACTION_DISCONNECT, 2))
        return builder.build()
    }

    private fun servicePending(action: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, RigService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val ACTION_CONNECT = "com.rfdiy.openremotetrxlan.CONNECT"
        const val ACTION_STOP = "com.rfdiy.openremotetrxlan.STOP"
        const val ACTION_DISCONNECT = "com.rfdiy.openremotetrxlan.DISCONNECT"
        private const val CHANNEL = "rig"
        private const val NOTIFICATION_ID = 1
        /** Bip de prise 90 ms + latence de sortie et écho du haut-parleur : marge large, à peine perceptible. */
        private const val MIC_AFTER_BEEP_MS = 300L
        private const val TAG = "ORTRXlan"
    }
}
