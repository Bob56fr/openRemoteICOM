// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/** Réglages de la sécurité d'émission (CAHIER-DES-CHARGES.md § 6.2). */
data class ConfigSecurite(
    /** Bandes où l'émission est permise ; vide = réception seule. */
    val bandes: List<Bande>,
    /**
     * Contrôle des fréquences désactivé par l'opérateur (confirmé une fois, sous sa responsabilité : cibistes,
     * services hors bandes amateurs). Toutes les autres protections restent actives.
     */
    val horsBandes: Boolean = false,
    /** TOT de l'application : 60 s par défaut, réglable de 30 à 150 s (décidé le 2026-12-01). */
    val totAppliMs: Long = TOT_APPLI_DEFAUT_MS,
    val bipAvantMs: Long = 10_000,
    /** Chien de garde du son : plus de son d'émission pendant ce temps → PTT à 0 (règle 5). */
    val chienSonMs: Long = 500,
    /** Délai laissé au micro pour démarrer après le passage en émission. */
    val graceSonMs: Long = 500,
    /**
     * Même délai avec le micro d'un casque Bluetooth : Android met 1 à 3 s à passer le casque en mode appel
     * (constat du 2026-12-01 : « Plus de son du micro » avec 500 ms). Le chien de garde reprend ensuite à 500 ms.
     */
    val graceSonCasqueMs: Long = 4000,
    /** Silence du poste : arrêt du son d'émission, puis PTT à 0 (règle 7, seuils après l'essai P0). */
    val silenceArretSonMs: Long = 1000,
    val silencePttZeroMs: Long = 3000,
    /** Âge maximum des valeurs relues qui autorisent une émission. */
    val fraicheurMs: Long = 1500,
    val fraicheurMenusMs: Long = 10_000,
    val attenteEmissionMs: Long = 1000,
    val attentePuissanceMs: Long = 1500,
    val repetitionPttZeroMs: Long = 300,
) {
    val totEffectifMs get() = totAppliMs.coerceIn(1_000, TOT_APPLI_MAX_MS)

    companion object {
        const val TOT_APPLI_DEFAUT_MS = 60_000L
        const val TOT_APPLI_MIN_MS = 30_000L
        /** Toujours sous le TOT du poste (3 min au minimum sur l'IC-7300MK2) : l'application coupe la première. */
        const val TOT_APPLI_MAX_MS = 150_000L
    }
}

/** Ce que fait l'application Android, fourni par la couche Android (L3, L4). */
data class ContexteAppli(
    val premierPlan: Boolean = true,
    val sessionMediaActive: Boolean = false,
    val ecranVerrouille: Boolean = false,
    /** Mode où l'écran verrouillé est permis (Android Auto, mode conduite). */
    val ecranVerrouilleAutorise: Boolean = false,
    val appelEnCours: Boolean = false,
)

/** Pourquoi une émission est refusée. */
enum class Refus {
    NON_CONNECTE, EMISSION_NON_PERMISE_PAR_LE_POSTE, ARRIERE_PLAN, ECRAN_VERROUILLE, APPEL_EN_COURS,
    EMISSION_EXTERNE, ETAT_ILLISIBLE, MODE_INTERDIT, MODE_DATA, BANDES_VIDES, DUPLEX, FREQUENCE_ILLISIBLE,
    HORS_BANDE, TOT_POSTE_ILLISIBLE, TOT_POSTE_OFF, SOURCE_PAS_LAN, VOX_ACTIF, PUISSANCE_ILLISIBLE,
    PUISSANCE_NON_REDUITE, EMISSION_NON_CONFIRMEE,
    /** Retour en réception pas encore confirmé par le poste (connexion, STOP) : patienter. */
    RETOUR_EN_COURS,
    /** Coupleur désactivé pendant la dernière émission : message à valider avant de réémettre. */
    TUNER_A_VERIFIER,
}

/** Pourquoi on est revenu en réception. */
enum class Retour {
    BASCULE, STOP, TOT_APPLI, SON_ARRETE, LIAISON_PERDUE, ARRIERE_PLAN, ECRAN_VERROUILLE, RESEAU_CHANGE, APPEL,
    HORS_BANDE, FREQUENCE_ILLISIBLE, MODE_CHANGE, PUISSANCE_TROP_FORTE, COUPEE_PAR_LE_POSTE, CONNEXION,
    EMISSION_NON_CONFIRMEE,
    /** Le coupleur s'est désactivé pendant notre émission (accord impossible, TOS probablement trop élevé). */
    TUNER_DESACTIVE,
}

enum class Phase {
    RECEPTION,
    /** Puissance ramenée au plafond FM / AM, en attente de sa relecture. */
    PREPARATION,
    /** PTT à 1 envoyé, en attente de sa relecture. */
    DEMANDE,
    EMISSION,
    /**
     * Roger bip (lot L5 ter) : fin d'émission VOULUE, le bip part dans le son pendant [SecuriteEmission.rogerBipMs],
     * puis PTT à 0. Toujours surveillée comme une émission ; tout autre retour coupe tout de suite, sans bip.
     */
    ROGER,
    /** PTT à 0 envoyé (et répété), en attente de sa relecture. */
    RETOUR,
    /** Émission lancée hors de l'application (façade, USB, autre logiciel) : STOP disponible. */
    EMISSION_EXTERNE,
    /** Liaison perdue pendant une émission : le poste coupera à son TOT (mesuré au P0). */
    LIAISON_PERDUE_EN_EMISSION,
    /**
     * Liaison perdue alors que le « PTT à 0 » de la connexion n'a jamais été confirmé et que rien n'indiquait une
     * émission (demande de l'utilisateur du 2026-12-01) : état d'émission INCONNU, affiché comme tel (ni « TX » ni
     * « RX »). Émission refusée comme en [LIAISON_PERDUE_EN_EMISSION] ; la reconnexion passe par surConnexion.
     */
    ETAT_INCONNU,
}

data class VueEmission(
    val phase: Phase,
    /** Compte à rebours du TOT de l'application, en émission. */
    val resteMs: Long?,
    val dernierRetour: Retour?,
    val derniersRefus: List<Refus>,
)

/**
 * Sécurité d'émission (CAHIER-DES-CHARGES.md § 6.2). Pure et sans fil : la couche du dessus lui passe
 * l'heure, l'état de la liaison et le contexte de l'application. En cas de doute, pas d'émission.
 */
class SecuriteEmission(
    private val modele: ModelePoste,
    private val etat: EtatPoste,
    private val commandeur: Commandeur,
    config: ConfigSecurite,
    private val emissionPermiseParLePoste: () -> Boolean = { true },
) {
    /** Réglages en vigueur ; le plan de bandes peut changer en cours de session (Réglages). */
    var config = config

    var phase = Phase.RECEPTION
        private set
    var dernierRetour: Retour? = null
        private set
    /**
     * Le poste a pu rester en émission (liaison perdue en émission) et aucune relecture ne l'a démenti depuis : une
     * nouvelle perte pendant le « PTT à 0 » de la reconnexion reste une perte EN ÉMISSION, jamais un état inconnu.
     */
    private var emissionPossible = false

    /**
     * État d'émission inconnu : liaison perdue avant toute relecture ([Phase.ETAT_INCONNU]), ou « PTT à 0 » de la
     * connexion envoyé et pas encore confirmé sans rien qui laisse penser à une émission. Affichage seulement.
     */
    val etatInconnu: Boolean get() = phase == Phase.ETAT_INCONNU ||
        (phase == Phase.RETOUR && dernierRetour == Retour.CONNEXION && !emissionPossible)
    var derniersRefus: List<Refus> = emptyList()
        private set

    /** Durée du roger bip à la fin voulue d'une émission ; 0 = pas de bip (lot L5 ter). */
    var rogerBipMs = 0L

    /** Le son d'émission doit être le roger bip (et non le micro). */
    val enRoger get() = phase == Phase.ROGER

    /**
     * Coupleur désactivé pendant notre émission (2026-12-01) : retour en réception, puis plus d'émission tant que
     * l'opérateur n'a pas validé le message ([acquitterTuner]).
     */
    var alerteTuner = false
        private set
    private var tunerVu: Int? = null

    fun acquitterTuner() { alerteTuner = false }

    /** Micro du casque Bluetooth utilisé pour l'émission (fourni par la couche Android). */
    var micCasque = false

    /** Appelé une fois, 10 s avant la fin du TOT de l'application. */
    var surBip: () -> Unit = {}

    private var debutPhase = 0L
    private var debutEmission = 0L
    private var dernierSon = Long.MIN_VALUE / 2
    private var dernierPttZero = Long.MIN_VALUE / 2
    private var bipFait = false
    private var silence = 0L

    val enEmission get() = phase == Phase.DEMANDE || phase == Phase.EMISSION || phase == Phase.PREPARATION || phase == Phase.ROGER

    /** Le micro doit-il envoyer son son ? Non dès que le poste se tait plus d'une seconde (règle 7). */
    val doitEnvoyerSon get() = (phase == Phase.DEMANDE || phase == Phase.EMISSION || phase == Phase.ROGER) && silence < config.silenceArretSonMs

    fun vue(t: Long) = VueEmission(
        phase,
        if (phase == Phase.EMISSION || phase == Phase.ROGER) (config.totEffectifMs - (t - debutEmission)).coerceAtLeast(0) else null,
        dernierRetour,
        derniersRefus,
    )

    /** Ce qui empêcherait une émission maintenant (vide = permise). */
    fun verifier(t: Long, ctx: ContexteAppli, connecte: Boolean): List<Refus> {
        if (!connecte) return listOf(Refus.NON_CONNECTE)
        val r = mutableListOf<Refus>()
        if (!emissionPermiseParLePoste()) r += Refus.EMISSION_NON_PERMISE_PAR_LE_POSTE
        if (alerteTuner) r += Refus.TUNER_A_VERIFIER
        contexteInterdit(ctx)?.let { r += it.second }
        fun <T> frais(l: Lu<T>?) = l?.takeIf { it.fraiche(t, config.fraicheurMs) }
        fun <T> fraisMenu(l: Lu<T>?) = l?.takeIf { it.fraiche(t, config.fraicheurMenusMs) }

        val em = frais(etat.emission)
        // Notre propre émission n'est pas une émission « lancée ailleurs ».
        if (em == null) r += Refus.ETAT_ILLISIBLE else if (em.valeur && !enEmission && phase != Phase.RETOUR) r += Refus.EMISSION_EXTERNE
        val mode = frais(etat.mode)
        val data = frais(etat.modeData)
        when {
            mode == null || data == null -> r += Refus.ETAT_ILLISIBLE
            data.valeur -> r += Refus.MODE_DATA
            mode.valeur !in ModeCiv.PHONIE -> r += Refus.MODE_INTERDIT
        }
        val split = frais(etat.split)?.valeur
        when {
            config.horsBandes -> if (split == 0x11 || split == 0x12) r += Refus.DUPLEX
                else if (etat.frequenceEmission(t, config.fraicheurMs) == null) r += Refus.FREQUENCE_ILLISIBLE
            config.bandes.isEmpty() -> r += Refus.BANDES_VIDES
            split == 0x11 || split == 0x12 -> r += Refus.DUPLEX
            else -> {
                val f = etat.frequenceEmission(t, config.fraicheurMs)
                if (f == null) r += Refus.FREQUENCE_ILLISIBLE
                else if (config.bandes.none { f in it }) r += Refus.HORS_BANDE
            }
        }
        val tot = fraisMenu(etat.tot)?.let { modele.totValeurs[it.valeur] }
        if (tot == null) r += Refus.TOT_POSTE_ILLISIBLE else if (tot == 0) r += Refus.TOT_POSTE_OFF
        val source = fraisMenu(etat.sourcePhonie)?.valeur
        if (source == null) r += Refus.ETAT_ILLISIBLE else if (source != modele.sourceLan) r += Refus.SOURCE_PAS_LAN
        val vox = fraisMenu(etat.vox)?.valeur
        if (vox == null) r += Refus.ETAT_ILLISIBLE else if (vox != 0) r += Refus.VOX_ACTIF
        if (mode != null && mode.valeur in ModeCiv.PORTEUSE && fraisMenu(etat.puissance) == null) r += Refus.PUISSANCE_ILLISIBLE
        return r.distinct()
    }

    /** Appui sur le PTT, en bascule (règle 1) : émet si tout est permis, sinon revient en réception. */
    fun appuiPtt(t: Long, ctx: ContexteAppli, connecte: Boolean): List<Refus> {
        when (phase) {
            Phase.RECEPTION -> {
                val refus = verifier(t, ctx, connecte)
                derniersRefus = refus
                if (refus.isNotEmpty()) return refus
                dernierRetour = null
                val plafond = plafondValeur()
                if (plafond != null && (etat.puissance?.valeur ?: Int.MAX_VALUE) > plafond) {
                    commandeur.ecrire(byteArrayOf(0x14, 0x0A) + com.rfdiy.openremotetrxlan.icomlan.civ.Civ.niveauBcd(plafond))
                    commandeur.lire(0x14, 0x0A)
                    changer(Phase.PREPARATION, t)
                } else {
                    emettre(t)
                }
                return emptyList()
            }
            Phase.EMISSION -> if (rogerBipMs > 0) changer(Phase.ROGER, t) else retour(Retour.BASCULE, t)
            Phase.PREPARATION, Phase.DEMANDE, Phase.ROGER -> retour(Retour.BASCULE, t)
            Phase.EMISSION_EXTERNE -> retour(Retour.STOP, t)
            Phase.RETOUR -> {
                commandeur.pttZero()
                dernierPttZero = t
                derniersRefus = listOf(Refus.RETOUR_EN_COURS)
                return derniersRefus
            }
            Phase.LIAISON_PERDUE_EN_EMISSION, Phase.ETAT_INCONNU -> return listOf(Refus.NON_CONNECTE)
        }
        return emptyList()
    }

    /** STOP, toujours visible : PTT à 0 tout de suite, quelle que soit la phase (règle 10). */
    fun stop(t: Long) = retour(Retour.STOP, t)

    /** Une tranche de son d'émission vient de partir vers le poste. */
    fun surSonEmis(t: Long) {
        dernierSon = t
    }

    fun surChangementReseau(t: Long) {
        if (enEmission) retour(Retour.RESEAU_CHANGE, t)
    }

    /** Flux ouverts (connexion ou reconnexion) : la première commande est « PTT à 0 » (règle 2). */
    fun surConnexion(t: Long) {
        retour(Retour.CONNEXION, t)
    }

    fun tic(t: Long, ctx: ContexteAppli, connecte: Boolean, silenceMs: Long) {
        silence = silenceMs
        if (!connecte) {
            if (enEmission || (phase == Phase.RETOUR && (dernierRetour != Retour.CONNEXION || emissionPossible))) {
                phase = Phase.LIAISON_PERDUE_EN_EMISSION
                dernierRetour = Retour.LIAISON_PERDUE
                emissionPossible = true
            } else if (phase == Phase.RETOUR) {
                phase = Phase.ETAT_INCONNU                     // PTT à 0 de la connexion jamais confirmé
            } else if (phase != Phase.LIAISON_PERDUE_EN_EMISSION && phase != Phase.ETAT_INCONNU) {
                phase = Phase.RECEPTION
            }
            return
        }
        // Coupleur en service (ou en accord) qui retombe sur « arrêt » pendant notre émission : l'accord a échoué.
        val tv = etat.tuner?.valeur
        val avant = tunerVu
        tunerVu = tv
        if (enEmission && tv == 0 && avant != null && avant != 0) {
            alerteTuner = true
            return retour(Retour.TUNER_DESACTIVE, t)
        }
        if (enEmission) {
            contexteInterdit(ctx)?.let { return retour(it.first, t) }
            if (silenceMs >= config.silencePttZeroMs) return retour(Retour.LIAISON_PERDUE, t)
        }
        val em = etat.emission
        when (phase) {
            Phase.PREPARATION -> {
                val p = etat.puissance
                val plafond = plafondValeur()
                if (p != null && p.t > debutPhase && (plafond == null || p.valeur <= plafond)) {
                    if (verifier(t, ctx, connecte).isEmpty()) emettre(t) else retour(Retour.MODE_CHANGE, t)
                } else if (t - debutPhase > config.attentePuissanceMs) {
                    derniersRefus = listOf(Refus.PUISSANCE_NON_REDUITE)
                    changer(Phase.RECEPTION, t)
                }
            }
            Phase.DEMANDE -> when {
                em != null && em.t > debutPhase && em.valeur -> {
                    debutEmission = t
                    bipFait = false
                    changer(Phase.EMISSION, t)
                }
                t - debutPhase > config.attenteEmissionMs -> {
                    derniersRefus = listOf(Refus.EMISSION_NON_CONFIRMEE)
                    retour(Retour.EMISSION_NON_CONFIRMEE, t)
                }
            }
            Phase.EMISSION -> surveillerEmission(t)
            Phase.ROGER -> {
                val debut = debutPhase
                surveillerEmission(t)
                if (phase == Phase.ROGER && t - debut >= rogerBipMs) retour(Retour.BASCULE, t)
            }
            Phase.RETOUR -> when {
                em != null && em.t > debutPhase && !em.valeur -> changer(Phase.RECEPTION, t)
                t - dernierPttZero >= config.repetitionPttZeroMs -> {
                    commandeur.pttZero()
                    dernierPttZero = t
                }
            }
            Phase.RECEPTION -> if (em != null && em.t > debutPhase && em.valeur && em.fraiche(t, config.fraicheurMs)) {
                changer(Phase.EMISSION_EXTERNE, t)
            }
            Phase.EMISSION_EXTERNE -> if (em != null && em.t > debutPhase && !em.valeur) changer(Phase.RECEPTION, t)
            Phase.LIAISON_PERDUE_EN_EMISSION, Phase.ETAT_INCONNU -> Unit // la reconnexion passe par surConnexion
        }
    }

    private fun surveillerEmission(t: Long) {
        val dans = t - debutEmission
        if (dans >= config.totEffectifMs) return retour(Retour.TOT_APPLI, t)
        if (!bipFait && config.totEffectifMs - dans <= config.bipAvantMs) {
            bipFait = true
            surBip()
        }
        // Poste muet : plus rien n'est relu ; seule la règle du silence (PTT à 0 à 3 s) s'applique.
        if (silence >= config.silenceArretSonMs) return
        val grace = if (micCasque) config.graceSonCasqueMs else config.graceSonMs
        if (dans > grace && t - dernierSon > config.chienSonMs && (dernierSon > debutEmission || dans > grace + config.chienSonMs)) {
            return retour(Retour.SON_ARRETE, t)
        }
        val em = etat.emission
        if (em != null && em.t > debutEmission && !em.valeur) {
            // Coupée par le poste lui-même (son TOT, la façade) : rien à envoyer.
            dernierRetour = Retour.COUPEE_PAR_LE_POSTE
            return changer(Phase.RECEPTION, t)
        }
        val f = etat.frequenceEmission(t, config.fraicheurMs) ?: return retour(Retour.FREQUENCE_ILLISIBLE, t)
        if (!config.horsBandes && config.bandes.none { f in it }) return retour(Retour.HORS_BANDE, t)
        val mode = etat.mode?.valeur
        if (mode == null || mode !in ModeCiv.PHONIE || etat.modeData?.valeur == true) return retour(Retour.MODE_CHANGE, t)
        val plafond = plafondValeur()
        val p = etat.puissance?.valeur
        if (plafond != null && (p == null || p > plafond)) return retour(Retour.PUISSANCE_TROP_FORTE, t)
    }

    private fun emettre(t: Long) {
        if (commandeur.pttUn()) {
            dernierSon = t
            changer(Phase.DEMANDE, t)
        } else {
            derniersRefus = listOf(Refus.NON_CONNECTE)
            changer(Phase.RECEPTION, t)
        }
    }

    private fun retour(raison: Retour, t: Long) {
        commandeur.pttZero()
        dernierPttZero = t
        dernierRetour = raison
        changer(Phase.RETOUR, t)
    }

    private fun changer(p: Phase, t: Long) {
        if (p == Phase.RECEPTION) emissionPossible = false   // réception relue (ou jamais quittée)
        phase = p
        debutPhase = t
    }

    /** Valeur CI-V du plafond pour le mode relu, ou null s'il n'y en a pas (BLU). */
    private fun plafondValeur(): Int? = when (etat.mode?.valeur) {
        ModeCiv.FM -> modele.valeurPuissance(modele.plafondFmW)
        ModeCiv.AM -> modele.valeurPuissance(modele.plafondAmW)
        else -> null
    }

    private fun contexteInterdit(ctx: ContexteAppli): Pair<Retour, Refus>? = when {
        ctx.appelEnCours -> Retour.APPEL to Refus.APPEL_EN_COURS
        !ctx.premierPlan && !ctx.sessionMediaActive -> Retour.ARRIERE_PLAN to Refus.ARRIERE_PLAN
        ctx.ecranVerrouille && !ctx.ecranVerrouilleAutorise -> Retour.ECRAN_VERROUILLE to Refus.ECRAN_VERROUILLE
        else -> null
    }
}
