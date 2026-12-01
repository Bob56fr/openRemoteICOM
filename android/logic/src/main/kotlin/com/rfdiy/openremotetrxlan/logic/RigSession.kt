// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import com.rfdiy.openremotetrxlan.icomlan.EtatClient
import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.protocol.Capabilities
import com.rfdiy.openremotetrxlan.protocol.Command
import com.rfdiy.openremotetrxlan.protocol.Hello
import com.rfdiy.openremotetrxlan.protocol.Memory
import com.rfdiy.openremotetrxlan.protocol.PttStatus
import com.rfdiy.openremotetrxlan.protocol.RigSpecFilters
import com.rfdiy.openremotetrxlan.protocol.RigSpecInfo
import com.rfdiy.openremotetrxlan.protocol.RigStatus
import com.rfdiy.openremotetrxlan.protocol.SpectrumCapability
import com.rfdiy.openremotetrxlan.protocol.SquelchCalInfo
import com.rfdiy.openremotetrxlan.protocol.SpectrumFrame
import com.rfdiy.openremotetrxlan.protocol.State
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

/**
 * Session avec le POSTE, par le réseau Icom (lot L3) : remplace la session avec la station d'openRemoteTRX en
 * gardant la même sortie ([RigState]) pour les écrans repris. Les fonctions de la station restent nulles, donc cachées.
 *
 * Pure et sans fil : la couche Android ([com.rfdiy.openremotetrxlan.core.RigService]) l'appelle depuis le fil du
 * client Icom, avec l'heure de ce fil. Toute émission passe par [SecuriteEmission] ; tout le reste par la liste fermée.
 */
class RigSession(
    val modele: ModelePoste,
    config: ConfigSecurite,
    memoire: MemoireReglages,
    /** Envoie une trame CI-V complète au poste ; faux si la liaison n'est pas prête. */
    envoyerCiv: (ByteArray) -> Boolean,
    emissionPermiseParLePoste: () -> Boolean,
    memoires: List<Memory> = emptyList(),
    bandes: Map<String, BandSpot> = emptyMap(),
    private val horlogeMurale: () -> Long = System::currentTimeMillis,
) {
    val pilote = PilotePoste(modele, config, memoire, envoyerCiv, emissionPermiseParLePoste)

    var onChange: ((RigState) -> Unit)? = null
    /** Mémoires ou dernières fréquences par bande changées : à garder sur le téléphone. */
    var onMemoires: ((List<Memory>) -> Unit)? = null
    var onBandes: ((Map<String, BandSpot>) -> Unit)? = null
    /** Balayage du spectre du poste (lot L5), sur le fil du client. */
    var onSpectre: ((SpectrumFrame) -> Unit)? = null

    /** Préférences audio du poste (lot L5 ter), appliquées à chaque connexion ; null = ne pas toucher. */
    private var prefNiveauLan: Int? = null
    private var prefAfSqlLan: Boolean? = null
    private var prefsAppliquees = false

    /** Étalonnage du squelch gardé dans le téléphone pour ce poste (lot L5 bis), ou null. */
    private var squelchCal: List<Double>? = null

    private var spectreVoulu = false
    private var seqSpectre = 0L
    private var dernierSpectre = Long.MIN_VALUE / 2
    private var maintenant = 0L

    /** Son à jouer (liaison perdue, rétablie). */
    var onAlerte: ((LinkAlert) -> Unit)? = null

    private var status = LinkStatus.DISCONNECTED
    private var hello: Hello? = null
    private var armed = false
    private var memoriesList = memoires
    private var bandSpots = bandes
    private var notice = ""
    /** Cluster DX (moteur du téléphone, lot L8) : spots, santé, état des serveurs. */
    private var cluster = com.rfdiy.openremotetrxlan.logic.cluster.VueCluster.VIDE
    private var noticeBad = false
    private var reglagesFermes = false
    private var dejaPret = false
    private val journal = ArrayDeque<LogLine>()
    /** Rediffusion du son reçu (onglet Audio). */
    private val rediffusion = Rediffusion()
    /** Dernier état publié. */
    var snapshot: RigState = RigState()
        private set
    private var dernierRetour: Retour? = null
    private var derniereFrequence: Long? = null

    /** Bip 10 s avant la fin du TOT de l'application (§ 6.2, règle 3). */
    var onBip: (() -> Unit)? = null

    init {
        pilote.securite.surBip = { onBip?.invoke() }
    }

    // ------------------------------------------------------------------ liaison

    fun begin(now: Long) {
        status = LinkStatus.CONNECTING
        dejaPret = false
        log(Tr.t("lan.connecting"), LogLevel.INFO)
        publish(now)
    }

    /** État du client Icom (fil du client). */
    fun surEtatClient(now: Long, etat: EtatClient, detail: String) {
        when (etat) {
            EtatClient.PRET -> {
                qualite.vider()
                if (status == LinkStatus.RECONNECTING) notice = ""
                status = LinkStatus.CONNECTED
                if (dejaPret) onAlerte?.invoke(LinkAlert.RESTORED)
                dejaPret = true
                armed = false                                   // après une (re)connexion : réception, désarmé
                reglagesFermes = false
                hello = construireHello()
                pilote.surFluxOuverts(now)
                pilote.scrutateur.spectre = spectreVoulu
                prefsAppliquees = false
                if (spectreVoulu) appliquerSpectre()
                log(Tr.t("lan.ready"), LogLevel.INFO)
            }
            EtatClient.CONNEXION -> if (dejaPret) {
                status = LinkStatus.RECONNECTING
                pilote.surLiaisonPerdue()
                pilote.tic(now, Long.MAX_VALUE)                 // phase à jour avant de choisir le texte
                val enEmission = pilote.securite.phase == Phase.LIAISON_PERDUE_EN_EMISSION
                // CI-V muet (session précédente encore active sur le poste) : texte propre, même reprise
                val civMuet = detail == com.rfdiy.openremotetrxlan.icomlan.ClientIcom.DETAIL_CIV_MUET
                val texte = if (civMuet) Tr.t("lan.civ_muet") else Tr.t("lan.reconnexion")
                notice = if (enEmission) texte + "\n" + Tr.t("lan.reconnexion_tx") else texte
                noticeBad = true
                onAlerte?.invoke(LinkAlert.LOST)
                log(if (civMuet) Tr.t("lan.civ_muet") else Tr.t("lan.lost"), LogLevel.WARN)
            }
            EtatClient.ATTENTE_POSTE -> log(detail, LogLevel.INFO)
            EtatClient.REFUSE -> {
                status = LinkStatus.DISCONNECTED
                log(Tr.t("lan.refused"), LogLevel.BAD)
            }
            EtatClient.FERME -> {
                status = LinkStatus.DISCONNECTED
                pilote.surLiaisonPerdue()
            }
            else -> Unit
        }
        publish(now)
    }

    fun surCiv(now: Long, trame: ByteArray) {
        maintenant = now
        // Balayage du spectre (27 00) : grande trame, envoyée à l'écran sans passer par l'état du poste.
        if (trame.size > 8 && trame[4] == 0x27.toByte() && trame[5] == 0x00.toByte()) {
            val tr = Civ.lire(trame) ?: return
            if (tr.estEcho() || tr.source != modele.adresseCiv) return
            SpectreIcom.lire(tr.corps, ++seqSpectre)?.let { f ->
                val premier = now - dernierSpectre > ATTENTE_SPECTRE_MS
                dernierSpectre = now
                onSpectre?.invoke(f)
                if (premier) publish(now)
            }
            return
        }
        pilote.surCiv(trame, now)
        noterBande()
    }

    fun tick(now: Long, silenceMs: Long) {
        maintenant = now
        pilote.tic(now, silenceMs)
        rediffusion.suivre(pilote.securite.phase)
        val ph = pilote.securite.phase
        val tos = if (ph == Phase.EMISSION || ph == Phase.ROGER) pilote.etat.tos?.takeIf { it.fraiche(now, 1000) }?.let { Mesures.tos(it.valeur) } else null
        if (surveillanceTos.relever(now, tos)) onAlerte?.invoke(LinkAlert.SWR_HIGH)
        if (!prefsAppliquees && status == LinkStatus.CONNECTED) appliquerPrefsAudio()
        val r = pilote.securite.dernierRetour
        if (r != null && r != dernierRetour) {
            dernierRetour = r
            if (r == Retour.TUNER_DESACTIVE) armed = false            // émission reverrouillée
            if (r != Retour.CONNEXION && r != Retour.BASCULE) {
                notice = Tr.t("lan.retour." + r.name.lowercase())
                noticeBad = r != Retour.STOP
                log(notice, if (noticeBad) LogLevel.WARN else LogLevel.INFO)
            }
        } else if (r == null) dernierRetour = null
        publish(now)
    }

    /** Contexte de l'application (premier plan, session média, écran, appel) : règle 6 du § 6.2. */
    fun setContexte(now: Long, ctx: ContexteAppli) {
        pilote.contexte = ctx
        publish(now)
    }

    fun surChangementReseau(now: Long) {
        pilote.securite.surChangementReseau(now)
        publish(now)
    }

    /** Déconnexion : STOP, puis remise des réglages d'origine si demandé. La couche Android ferme ensuite le client. */
    fun disconnect(now: Long, remettreReglages: Boolean) {
        if (status == LinkStatus.CONNECTED) {
            pilote.stop(now)
            if (spectreVoulu) pilote.commandeur.ecrire(0x27, 0x11, 0x00)   // plus de spectre envoyé (comme RS-BA1)
            if (remettreReglages) pilote.reglages.remettre()
        }
        status = LinkStatus.DISCONNECTED
        hello = null
        armed = false
        pilote.surLiaisonPerdue()
        rediffusion.abandonner()
        rediffusion.arreterEnregistrement()
        publish(now)
    }

    // ------------------------------------------------------------------ émission

    fun setArmed(now: Long, on: Boolean) {
        armed = on && status == LinkStatus.CONNECTED
        publish(now)
    }

    /** PTT en bascule : la décision appartient à [SecuriteEmission] ; ses refus sont dits. */
    fun pressPtt(now: Long) {
        if (status != LinkStatus.CONNECTED) return
        val enCours = pilote.securite.phase != Phase.RECEPTION
        if (!enCours && !armed) {
            log(Tr.t("rigsession.arm_first"), LogLevel.WARN)
            return publish(now)
        }
        val refus = pilote.appuiPtt(now)
        if (refus.isNotEmpty()) {
            notice = refus.joinToString(" ") { Tr.t("lan.refus." + it.name.lowercase()) }
            noticeBad = true
            log(notice, LogLevel.WARN)
        }
        publish(now)
    }

    private val surveillanceTos = SurveillanceTos()

    /** Alerte TOS fermée ; [desactiver] : plus d'alerte TOS jusqu'à la prochaine connexion. */
    fun fermerAlerteTos(now: Long, desactiver: Boolean) {
        surveillanceTos.fermer(desactiver)
        publish(now)
    }

    /** Message du coupleur validé par l'opérateur : l'émission peut être réarmée. */
    fun acquitterTuner(now: Long) {
        pilote.securite.acquitterTuner()
        publish(now)
    }

    // ------------------------------------------------------------------ rediffusion du son reçu

    /** Son reçu du poste (fil du client) : gardé pendant un enregistrement, en réception seulement. */
    fun surSonRecu(echantillons: ByteArray) =
        rediffusion.ajouterRecu(echantillons, status == LinkStatus.CONNECTED && pilote.securite.phase == Phase.RECEPTION)

    /** Enregistrement du son reçu : en réception seulement, au plus le TOT de l'application moins 5 s. */
    fun enregistrerRediffusion(now: Long) {
        if (status != LinkStatus.CONNECTED) return
        if (pilote.securite.phase != Phase.RECEPTION) log(Tr.t("lan.rediffusion.pas_en_emission"), LogLevel.WARN)
        else rediffusion.enregistrer(pilote.securite.config.totEffectifMs - MARGE_REDIFFUSION_MS)
        publish(now)
    }

    fun arreterEnregistrement(now: Long) {
        rediffusion.arreterEnregistrement()
        publish(now)
    }

    fun effacerRediffusion(now: Long) {
        rediffusion.effacer()
        publish(now)
    }

    /**
     * Rediffuser : un appui PTT NORMAL (mêmes refus que le PTT), seulement depuis la réception — jamais une bascule
     * qui couperait ou relancerait une émission en cours. Le son de l'enregistrement part à l'émission confirmée.
     */
    fun rediffuser(now: Long) {
        if (status != LinkStatus.CONNECTED || rediffusion.etat != Rediffusion.Etat.PRETE) return publish(now)
        if (pilote.securite.phase != Phase.RECEPTION) {
            log(Tr.t("lan.rediffusion.pas_en_emission"), LogLevel.WARN)
            return publish(now)
        }
        if (!armed) {
            log(Tr.t("rigsession.arm_first"), LogLevel.WARN)
            return publish(now)
        }
        rediffusion.demander()
        val refus = pilote.appuiPtt(now)
        if (refus.isNotEmpty()) {
            rediffusion.abandonner()
            notice = refus.joinToString(" ") { Tr.t("lan.refus." + it.name.lowercase()) }
            noticeBad = true
            log(notice, LogLevel.WARN)
        }
        publish(now)
    }

    /** Demande de rediffusion ou rediffusion en cours : le micro reste fermé. */
    val rediffusionActive get() = rediffusion.active

    /** Le son d'émission doit être l'enregistrement (émission confirmée). */
    val enRediffusion get() = rediffusion.etat == Rediffusion.Etat.DIFFUSION && pilote.securite.phase == Phase.EMISSION

    /** 20 ms de l'enregistrement ; à la fin, STOP (jamais une bascule) et null. */
    fun trancheRediffusion(now: Long): ByteArray? {
        if (!enRediffusion) return null
        val tr = rediffusion.tranche()
        if (tr == null) {
            log(Tr.t("lan.rediffusion.terminee"), LogLevel.INFO)
            pilote.stop(now)
            publish(now)
        }
        return tr
    }

    /** STOP : toujours envoyé, armé ou non, connecté ou non. */
    fun stop(now: Long, why: String? = null) {
        why?.let { log(it, LogLevel.WARN) }
        pilote.stop(now)
        publish(now)
    }

    private val qualite = QualiteLiaison()

    /** Relevé des compteurs de la liaison (environ une fois par seconde, couche Android). */
    fun mesureLiaison(now: Long, m: MesureLiaison) {
        qualite.ajouter(m)
        publish(now)
    }

    /** Plan de bandes d'émission et contrôle des fréquences (Réglages), applicables en cours de session. */
    fun setBandes(now: Long, plan: PlanBandes, horsBandes: Boolean) {
        val s = pilote.securite
        s.config = s.config.copy(bandes = plan.bandes, horsBandes = horsBandes)
        publish(now)
    }

    /**
     * TOT de l'application en secondes (Réglages), borné de 30 à 150 s. Pris en compte tout de suite, même en
     * émission : allonger reste sous le TOT du poste, raccourcir peut couper aussitôt.
     */
    fun setTotAppli(now: Long, secondes: Int) {
        val ms = (secondes * 1000L).coerceIn(ConfigSecurite.TOT_APPLI_MIN_MS, ConfigSecurite.TOT_APPLI_MAX_MS)
        val s = pilote.securite
        s.config = s.config.copy(totAppliMs = ms)
        publish(now)
    }

    /** Roger bip (lot L5 ter) : durée en ms, 0 = aucun. */
    fun setRogerBip(ms: Long) {
        pilote.securite.rogerBipMs = ms.coerceIn(0, 500)
    }

    /** Le son d'émission doit être le roger bip (la couche Android le fabrique), pas le micro. */
    val enRoger get() = pilote.securite.enRoger

    /** Niveau de modulation LAN voulu (0 à 255) : écrit au poste, gardé, appliqué à chaque connexion. */
    fun setNiveauLan(now: Long, v: Int?) {
        prefNiveauLan = v?.coerceIn(0, 255)
        // Seule exception à « aucun réglage en émission » (demande du 2026-12-01) : le niveau de modulation se règle
        // EN PARLANT, en regardant l'ALC. C'est un niveau borné par la liste fermée, pas un état d'émission.
        val n = prefNiveauLan
        if (n != null && status == LinkStatus.CONNECTED) pilote.reglages.appliquerPreference(Reglage.NIVEAU_LAN, n)
        else prefsAppliquees = false
        publish(now)
    }

    /** Squelch appliqué au son LAN (« AF SQL ») voulu, ou null pour ne pas y toucher. */
    fun setAfSqlLan(now: Long, on: Boolean?) {
        prefAfSqlLan = on
        prefsAppliquees = false
        publish(now)
    }

    /** Applique les préférences dès que les valeurs d'origine sont relues (et jamais pendant une émission). */
    private fun appliquerPrefsAudio() {
        if (pilote.securite.phase != Phase.RECEPTION) return
        val r = pilote.reglages
        val ok1 = prefNiveauLan?.let { r.appliquerPreference(Reglage.NIVEAU_LAN, it) } ?: true
        val ok2 = prefAfSqlLan?.let { r.appliquerPreference(Reglage.AF_SQL_LAN, if (it) 1 else 0) } ?: true
        prefsAppliquees = ok1 && ok2
    }

    /** Une tranche de son d'émission vient de partir (chien de garde du son). */
    fun surSonEmis(now: Long) = pilote.securite.surSonEmis(now)

    val doitEnvoyerSon get() = pilote.securite.doitEnvoyerSon

    fun releaseLocal(now: Long) = publish(now)

    fun note(now: Long, text: String, warn: Boolean = false) {
        log(text, if (warn) LogLevel.WARN else LogLevel.INFO)
        publish(now)
    }

    // ------------------------------------------------------------------ réglages du poste à la connexion (§ 7)

    fun corrigerReglages(now: Long) {
        pilote.reglages.ecarts()?.takeIf { it.isNotEmpty() }?.let {
            pilote.reglages.corriger(it)
            log(Tr.t("lan.settings_fixed"), LogLevel.INFO)
        }
        reglagesFermes = true
        publish(now)
    }

    fun dismissRigTot(now: Long) {
        reglagesFermes = true
        publish(now)
    }

    fun dismissRigNotice(now: Long) {
        notice = ""
        publish(now)
    }

    fun setLang(now: Long, lang: String): Boolean = false

    /** Étalonnage du squelch (lot L5 bis) : table enregistrée (ou effacée), donnée aux écrans par `hello.squelchCal`. */
    fun setSquelchCal(now: Long, points: List<Double>?) {
        squelchCal = Radio.squelchCal(points)
        if (hello != null) hello = construireHello()
        publish(now)
    }

    /** Assistant d'étalonnage ouvert : le réglage SQL est relu toutes les 300 ms. */
    fun squelchCalibration(now: Long, on: Boolean) {
        pilote.scrutateur.squelchRapide = on
        publish(now)
    }

    // Fonctions des écrans repris que le poste n'offre pas (ou pas encore : spectre au lot L5) : sans effet.
    /** Vue du spectre ouverte ou fermée : le poste n'envoie ses balayages que pendant qu'on les regarde (4G). */
    fun watchSpectrum(now: Long, on: Boolean) {
        spectreVoulu = on
        pilote.scrutateur.spectre = on
        if (status == LinkStatus.CONNECTED) appliquerSpectre()
        publish(now)
    }

    private fun appliquerSpectre() {
        val c = pilote.commandeur
        if (spectreVoulu) {
            c.ecrire(0x27, 0x10, 0x01)
            c.ecrire(0x27, 0x11, 0x01)
            listOf(intArrayOf(0x27, 0x14, 0x00), intArrayOf(0x27, 0x15, 0x00), intArrayOf(0x27, 0x1A, 0x00), intArrayOf(0x27, 0x19, 0x00))
                .forEach { c.lire(*it) }
        } else {
            c.ecrire(0x27, 0x11, 0x00)
        }
    }
    /** Vue du Cluster DX publiée par le moteur (fil de la session). */
    fun majCluster(now: Long, vue: com.rfdiy.openremotetrxlan.logic.cluster.VueCluster) {
        if (vue == cluster) return
        cluster = vue
        publish(now)
    }

    /**
     * QSY sur un spot du Cluster DX : mode du spot (USB, LSB, AM, FM ou CW, jamais un mode DATA) puis fréquence.
     * Refusé pendant l'émission, comme tout réglage (control).
     */
    fun qsySpot(now: Long, id: Long) {
        val s = cluster.spots.firstOrNull { it.id == id } ?: cluster.recents.firstOrNull { it.id == id } ?: return
        if (s.hz !in Radio.MIN_HZ..Radio.MAX_HZ) return
        val mode = s.qsyMode.takeIf { it in MODES && !it.startsWith("PKT") && it != nomMode() }
        control(now, *listOfNotNull(mode?.let { Command.SetMode(it) }, Command.SetFrequency(s.hz)).toTypedArray())
    }
    fun hostInfo(now: Long) = Unit
    fun readFilterWidths(now: Long) = Unit
    fun setFilterWidth(now: Long, filter: Int?, hz: Int) = Unit
    /** Décalage du RIT (±150 Hz) ; le ΔTX n'est pas proposé. */
    fun setOffset(now: Long, name: String, hz: Int) {
        if (name == "RIT") control(now, Command.SetOffset("RIT", hz.coerceIn(-Radio.RIT_LIMIT_HZ, Radio.RIT_LIMIT_HZ)))
    }

    // ------------------------------------------------------------------ réglages de réception

    fun setFrequency(now: Long, hz: Long) = control(now, Command.SetFrequency(hz.coerceIn(Radio.MIN_HZ, Radio.MAX_HZ)))

    fun setMode(now: Long, mode: String) = control(now, Command.SetMode(mode))

    fun selectBand(now: Long, key: String) {
        val h = hello ?: return
        val (hz, mode) = Radio.bandTarget(bandSpots, key, h.txModes, h.capabilities?.modes.orEmpty()) ?: return
        val cmds = buildList {
            if (mode != null && mode != nomMode()) add(Command.SetMode(mode))
            add(Command.SetFrequency(hz))
        }
        control(now, *cmds.toTypedArray())
    }

    fun pressControl(now: Long, key: String) {
        val cmds = Controls.press(key, hello, etatAffiche())
        if (cmds.isNotEmpty()) control(now, *cmds.toTypedArray())
    }

    fun setSquelch(now: Long, value: Double) = control(now, Command.SetSquelch(value.coerceIn(0.0, 1.0)))

    fun setLevel(now: Long, name: String, value: Double) = control(now, Command.SetLevel(name, value))

    fun spectrumSet(now: Long, name: String, value: JsonPrimitive) = control(now, Command.SpectrumSet(name, value))

    fun recallMemory(now: Long, id: String) {
        val m = memoriesList.firstOrNull { it.id == id } ?: return
        control(now, Command.SetMode(m.mode), Command.SetFrequency(m.hz))
    }

    /** Mémoires gardées dans le téléphone (CAHIER-DES-CHARGES.md § 9). */
    fun saveMemory(now: Long, name: String, hz: Long, mode: String, favorite: Boolean, id: String? = null) {
        val m = Memory(id ?: UUID.randomUUID().toString(), name.trim().take(MEMORY_NAME_MAX), hz, mode, favorite)
        memoriesList = (memoriesList.filter { it.id != m.id } + m).sortedWith(compareBy({ !it.favorite }, { it.hz }))
        onMemoires?.invoke(memoriesList)
        publish(now)
    }

    fun deleteMemory(now: Long, id: String) {
        memoriesList = memoriesList.filter { it.id != id }
        onMemoires?.invoke(memoriesList)
        publish(now)
    }

    /** Réglage du poste : jamais pendant une émission. Chaque commande passe par la liste fermée. */
    private fun control(now: Long, vararg commandes: Command) {
        if (status != LinkStatus.CONNECTED) return
        if (pilote.securite.phase != Phase.RECEPTION) {
            log(Texts.refusal("tx_active"), LogLevel.WARN)
            return publish(now)
        }
        for (c in commandes) if (!executer(c)) log(Tr.t("lan.not_available"), LogLevel.WARN)
        publish(now)
    }

    /** Traduit une commande des écrans en CI-V (IC-7300MK2 et postes semblables). */
    private fun executer(c: Command): Boolean {
        val cmd = pilote.commandeur
        val e = pilote.etat
        return when (c) {
            is Command.SetFrequency -> cmd.ecrire(byteArrayOf(0x05) + Civ.frequenceBcd(c.hz)).also { cmd.lire(0x03) }
            is Command.SetMode -> {
                val m = MODES[c.mode] ?: return false
                val filtre = if (c.passband > 0) presetPour(c.mode, c.passband) else (e.filtre?.valeur ?: 1)
                if (e.modeData?.valeur == true) cmd.ecrire(0x1A, 0x06, 0x00, 0x00)
                cmd.ecrire(0x06, m, filtre).also { cmd.lire(0x04); cmd.lire(0x1A, 0x06) }
            }
            is Command.SetFunction -> when (c.function) {
                "NB" -> cmd.ecrire(0x16, 0x22, if (c.on) 1 else 0).also { cmd.lire(0x16, 0x22) }
                "NR" -> cmd.ecrire(0x16, 0x40, if (c.on) 1 else 0).also { cmd.lire(0x16, 0x40) }
                "TUNER" -> cmd.ecrire(0x1C, 0x01, if (c.on) 1 else 0).also { cmd.lire(0x1C, 0x01) }
                "RIT" -> cmd.ecrire(0x21, 0x01, if (c.on) 1 else 0).also { cmd.lire(0x21, 0x01) }
                else -> false
            }
            is Command.SetLevel -> when (c.level) {
                "RFPOWER" -> cmd.ecrire(byteArrayOf(0x14, 0x0A) + Civ.niveauBcd((c.value.toDouble() * modele.echellePuissance).toInt().coerceIn(0, modele.echellePuissance)))
                    .also { cmd.lire(0x14, 0x0A) }
                "ATT" -> cmd.ecrire(0x11, if (c.value.toDouble() > 0) 0x20 else 0x00).also { cmd.lire(0x11) }
                "PREAMP" -> cmd.ecrire(0x16, 0x02, c.value.toInt().coerceIn(0, 2)).also { cmd.lire(0x16, 0x02) }
                else -> false
            }
            is Command.SetOffset -> if (c.offset == "RIT") cmd.ecrire(byteArrayOf(0x21, 0x00) + Civ.decalageBcd(c.hz)).also { cmd.lire(0x21, 0x00) } else false
            is Command.SetSquelch -> cmd.ecrire(byteArrayOf(0x14, 0x03) + Civ.niveauBcd((c.value * 255).toInt().coerceIn(0, 255)))
                .also { cmd.lire(0x14, 0x03) }
            is Command.SpectrumSet -> {
                val v = c.value as? JsonPrimitive ?: return false
                when (c.setting) {
                    "filter" -> {
                        val n = v.intOrNull ?: return false
                        val m = e.mode?.valeur ?: return false
                        cmd.ecrire(0x06, m, n.coerceIn(1, 3)).also { cmd.lire(0x04) }
                    }
                    "mode" -> SpectreIcom.commandeMode(v.content)?.let { cmd.ecrire(it).also { cmd.lire(0x27, 0x14, 0x00) } } ?: false
                    "span" -> v.longOrNull?.let { SpectreIcom.commandeSpan(it) }?.let { cmd.ecrire(it).also { cmd.lire(0x27, 0x15, 0x00) } } ?: false
                    "speed" -> SpectreIcom.commandeVitesse(v.content)?.let { cmd.ecrire(it).also { cmd.lire(0x27, 0x1A, 0x00) } } ?: false
                    "ref" -> v.doubleOrNull?.let { SpectreIcom.commandeRef(it) }?.let { cmd.ecrire(it).also { cmd.lire(0x27, 0x19, 0x00) } } ?: false
                    else -> false
                }
            }
            else -> false
        }
    }

    // ------------------------------------------------------------------ état publié

    private fun nomMode(): String? {
        val m = pilote.etat.mode?.valeur ?: return null
        val data = pilote.etat.modeData?.valeur == true
        return MODES.entries.firstOrNull { it.value == m && it.key.startsWith("PKT") == data }?.key
            ?: MODES.entries.firstOrNull { it.value == m }?.key
    }

    private fun construireHello() = Hello(
        protocol = 1,
        clientId = CLIENT,
        version = "",
        capabilities = Capabilities(
            modelName = modele.nom, manufacturer = "Icom", modes = MODES_PHONIE,
            canGetPtt = true, hasSMeter = true, functions = listOf("NB", "NR"),
            levels = listOf("PREAMP", "ATT", "RFPOWER", "SQL"), complete = true,
            filters = LARGEURS, preamps = listOf(1, 2), attenuators = listOf(20), canGetSplit = true,
        ),
        txModes = MODES_PHONIE,
        maxPowerW = modele.puissanceMaxW,
        rigSpec = RigSpecInfo(name = modele.nom, filters = RigSpecFilters(kind = "presets", presets = 3)),
        // Spectre du poste par le CI-V (lot L5) ; « civ_port » : FIL agit sur FIL1/2/3 du poste (écrans repris).
        spectrum = SpectrumCapability(source = "civ_port", levelMax = SpectreIcom.NIVEAU_MAX),
        features = listOf("memories"),
        squelchCal = squelchCal?.let { SquelchCalInfo(it, Radio.SQUELCH_LEVELS_DB, "phone") },
    )

    private fun etatAffiche(): State? {
        // Sans liaison, rien n'est relu : aucun état du poste affiché (règle 8 : jamais supposé). Le bandeau dit le reste.
        if (status != LinkStatus.CONNECTED) return null
        val e = pilote.etat
        val s = pilote.securite
        val mode = nomMode()
        val filtre = e.filtre?.valeur
        val enEmission = s.phase == Phase.EMISSION || s.phase == Phase.DEMANDE || s.phase == Phase.ROGER || s.phase == Phase.EMISSION_EXTERNE
        val fonctions = buildMap {
            e.nb?.let { put("NB", it.valeur != 0) }
            e.nr?.let { put("NR", it.valeur != 0) }
            e.tuner?.let { put("TUNER", it.valeur != 0) }
            e.rit?.let { put("RIT", it.valeur) }
        }
        val niveaux = buildMap {
            e.preampli?.let { put("PREAMP", it.valeur.toDouble()) }
            e.attenuateur?.let { put("ATT", if (it.valeur != 0) 20.0 else 0.0) }
            e.puissance?.let { put("RFPOWER", it.valeur.toDouble() / modele.echellePuissance) }
            e.puissance?.let { put("RFPOWER_W", modele.watts(it.valeur)) }
            // Coupleur pour le voyant : 0 arrêt, 1 en service, 2 accord en cours, 3 échec du dernier accord
            e.tuner?.let { put("TUNER_STATE", if (it.valeur == 0 && e.tunerEchec) 3.0 else it.valeur.toDouble()) }
            e.squelch?.let { put("SQL", it.valeur / 255.0) }
            if (enEmission) {
                e.po?.let { put("RFPOWER_METER", Mesures.po(it.valeur)) }
                e.tos?.let { put("SWR", Mesures.tos(it.valeur)) }
                e.alc?.let { put("ALC", Mesures.alc(it.valeur)) }
            }
        }
        val split = e.split?.valeur
        val vue = s.vue(maintenant)                       // heure du fil du client (et non 0 : compte à rebours faux)
        val inconnu = s.etatInconnu
        val ptt = PttStatus(
            state = if (inconnu) "UNKNOWN" else when (s.phase) {
                Phase.RECEPTION -> "RX"
                Phase.PREPARATION, Phase.DEMANDE -> "KEYING"
                Phase.EMISSION, Phase.ROGER, Phase.EMISSION_EXTERNE, Phase.LIAISON_PERDUE_EN_EMISSION -> "TX"
                Phase.RETOUR -> "UNKEYING"
                Phase.ETAT_INCONNU -> "UNKNOWN"                   // ni TX ni RX : poste jamais relu
            },
            owner = if (inconnu) null else when (s.phase) {
                Phase.RECEPTION, Phase.ETAT_INCONNU -> null
                Phase.EMISSION_EXTERNE -> modele.nom
                else -> CLIENT
            },
            totRemainingS = vue.resteMs?.let { it / 1000.0 },
            totWarning = (vue.resteMs ?: Long.MAX_VALUE) <= 10_000,
            lastCutReason = s.dernierRetour?.takeIf { it != Retour.CONNEXION }?.let { Tr.t("lan.retour." + it.name.lowercase()) } ?: "",
            fault = when {
                inconnu -> Tr.t("lan.etat_inconnu")
                s.phase == Phase.LIAISON_PERDUE_EN_EMISSION -> Tr.t("lan.fault_link_lost_tx")
                else -> ""
            },
        )
        return State(
            ptt = ptt,
            rig = RigStatus(
                connected = status == LinkStatus.CONNECTED,
                frequencyHz = e.frequence?.valeur,
                mode = mode,
                passbandHz = if (mode != null && filtre != null) LARGEURS[mode]?.getOrNull(filtre - 1) else null,
                strengthDb = if (!enEmission) e.smetre?.let { Mesures.smetreDb(it.valeur) } else null,
                dcd = if (!enEmission) e.squelchOuvert?.valeur else null,
                functions = fonctions,
                levels = niveaux,
                split = split?.let { it == 0x01 },
                offsets = e.ritHz?.let { mapOf("RIT" to it.valeur) } ?: emptyMap(),
                txFrequencyHz = if (split == 0x01) e.autreVfo?.valeur else null,
            ),
            spectrum = buildJsonObject {
                put("state", if (spectreVoulu && maintenant - dernierSpectre <= ATTENTE_SPECTRE_MS) "ok" else "waiting")
                putJsonObject("settings") {
                    if (filtre != null) put("filter", filtre)
                    e.scopeMode?.let { m -> SpectreIcom.MODES.getOrNull(m.valeur)?.let { put("mode", it) } }
                    e.scopeSpan?.let { put("span", it.valeur) }
                    e.scopeVitesse?.let { v -> SpectreIcom.VITESSES.getOrNull(v.valeur)?.let { put("speed", it) } }
                    e.scopeRef?.let { put("ref", it.valeur) }
                }
            },
        )
    }

    private fun noterBande() {
        val hz = pilote.etat.frequence?.valeur ?: return
        if (hz == derniereFrequence) return
        derniereFrequence = hz
        val bande = Radio.bandOf(hz) ?: return
        val mode = nomMode() ?: return
        val spot = BandSpot(hz, mode)
        if (bandSpots[bande.key] != spot) {
            bandSpots = bandSpots + (bande.key to spot)
            onBandes?.invoke(bandSpots)
        }
    }

    private fun log(text: String, level: LogLevel) {
        if (text.isBlank()) return
        journal.addLast(LogLine(horlogeMurale(), text, level))
        while (journal.size > MAX_LOG) journal.removeFirst()
    }

    private fun publish(now: Long) {
        val state = etatAffiche()
        val t = now
        val ecarts = if (status == LinkStatus.CONNECTED && !reglagesFermes) pilote.reglages.ecarts().orEmpty() else emptyList()
        val next = RigState(
            status = status,
            hello = hello,
            state = state,
            ptt = state?.let { PttView.of(it.ptt, CLIENT) },
            armed = armed,
            log = journal.toList(),
            memories = memoriesList,
            bandSpots = bandSpots,
            spots = if (status == LinkStatus.CONNECTED) cluster.spots else emptyList(),
            clusterHealth = if (status == LinkStatus.CONNECTED) cluster.sante else null,
            clusterStatus = if (status == LinkStatus.CONNECTED) cluster.etat else null,
            clusterStatusAtMs = cluster.etatMs,
            recentSpots = if (status == LinkStatus.CONNECTED) cluster.recents else emptyList(),
            clusterServeurs = if (status == LinkStatus.CONNECTED) cluster.serveurs else emptyMap(),
            rigNotice = notice,
            rigNoticeBad = noticeBad,
            reglages = ecarts,
            liaison = when (status) {
                LinkStatus.CONNECTED -> qualite.vue()
                LinkStatus.RECONNECTING -> VueLiaison(NiveauLiaison.MAUVAISE, null, 0.0, 0.0, 0.0)
                else -> null
            },
            rttMs = if (status == LinkStatus.CONNECTED) qualite.vue().rttMs else null,
            niveauLan = if (status == LinkStatus.CONNECTED) pilote.etat.menu(modele.menuNiveauLan)?.valeur else null,
            alerteTuner = pilote.securite.alerteTuner,
            alerteTos = surveillanceTos.alerte,
            afSqlLan = if (status == LinkStatus.CONNECTED) pilote.etat.menu(modele.menuAfSqlLan)?.valeur?.let { it != 0 } else null,
            refus = if (status == LinkStatus.CONNECTED) pilote.refus(t) else emptyList(),
            rediffusion = rediffusion.vue(),
        )
        if (next != snapshot) {
            snapshot = next
            onChange?.invoke(next)
        }
    }

    companion object {
        const val CLIENT = "moi"
        /** Sans balayage depuis ce délai, le spectre est dit « en attente ». */
        const val ATTENTE_SPECTRE_MS = 2000L
        const val MAX_LOG = 60
        /** L'enregistrement dure au plus le TOT de l'application moins cette marge : la diffusion finit avant le TOT. */
        const val MARGE_REDIFFUSION_MS = 5000L
        const val MEMORY_NAME_MAX = 40

        /** Noms Hamlib des modes (ceux des écrans repris) -> mode CI-V. Les modes DATA ne sont pas proposés (§ 9). */
        val MODES = linkedMapOf(
            "LSB" to ModeCiv.LSB, "USB" to ModeCiv.USB, "AM" to ModeCiv.AM, "FM" to ModeCiv.FM,
            "CW" to ModeCiv.CW, "CWR" to ModeCiv.CW_R, "RTTY" to ModeCiv.RTTY, "RTTYR" to ModeCiv.RTTY_R,
            "PKTLSB" to ModeCiv.LSB, "PKTUSB" to ModeCiv.USB, "PKTAM" to ModeCiv.AM, "PKTFM" to ModeCiv.FM,
        )
        val MODES_PHONIE = listOf("LSB", "USB", "AM", "FM")

        /** Largeurs par défaut des filtres FIL1, FIL2, FIL3 de l'IC-7300 (Hz), pour l'affichage. */
        val LARGEURS = mapOf(
            "LSB" to listOf(3000, 2400, 1800), "USB" to listOf(3000, 2400, 1800),
            "AM" to listOf(9000, 6000, 3000), "FM" to listOf(15000, 10000, 7000),
        )

        fun presetPour(mode: String, largeur: Int): Int {
            val l = LARGEURS[mode] ?: return 1
            return l.indices.minByOrNull { kotlin.math.abs(l[it] - largeur) }!! + 1
        }
    }
}

/** Conversions des mesures CI-V de l'IC-7300 (manuel CI-V : points de repère des barres). */
object Mesures {
    private fun interpoler(v: Int, points: List<Pair<Int, Double>>): Double {
        if (v <= points.first().first) return points.first().second
        for (i in 1 until points.size) {
            val (x1, y1) = points[i]
            val (x0, y0) = points[i - 1]
            if (v <= x1) return y0 + (y1 - y0) * (v - x0) / (x1 - x0)
        }
        return points.last().second
    }

    /** S-mètre : 0 = S0, 120 = S9, 241 = S9 + 60 dB ; en dB par rapport à S9 (comme Hamlib). */
    fun smetreDb(v: Int) = interpoler(v, listOf(0 to -54.0, 120 to 0.0, 241 to 60.0))

    /** Po : 0 = 0 %, 143 = 50 %, 213 = 100 % ; en fraction de la puissance maximale. */
    fun po(v: Int) = interpoler(v, listOf(0 to 0.0, 143 to 0.5, 213 to 1.0))

    /** TOS : 0 = 1,0 ; 48 = 1,5 ; 80 = 2,0 ; 120 = 3,0. */
    fun tos(v: Int) = interpoler(v, listOf(0 to 1.0, 48 to 1.5, 80 to 2.0, 120 to 3.0, 255 to 6.0))

    /** ALC : 0 à 120 = zone de réglage ; en fraction. */
    fun alc(v: Int) = interpoler(v, listOf(0 to 0.0, 120 to 1.0))
}
