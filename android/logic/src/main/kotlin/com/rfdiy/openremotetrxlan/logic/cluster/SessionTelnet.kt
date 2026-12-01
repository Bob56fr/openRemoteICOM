// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException

/** Découpe le flux en lignes bornées, retire les négociations telnet, garde la ligne en cours (invites). */
class DecoupeLignes(private val max: Int = TexteCluster.LIGNE_MAX) {
    private val tampon = java.io.ByteArrayOutputStream()
    private var iac = 0                 // octets de la séquence IAC en cours (0 = aucune)
    private var dansSb = false
    private var sbIac = false
    private var tropLongue = false

    fun nourrir(donnees: ByteArray, n: Int = donnees.size): List<String> {
        val lignes = mutableListOf<String>()
        for (i in 0 until n) {
            val b = donnees[i].toInt() and 0xFF
            if (dansSb) {                                              // sous-négociation : jusqu'à IAC SE
                if (sbIac && b == SE) dansSb = false
                sbIac = b == IAC && !sbIac
                continue
            }
            when (iac) {
                1 -> {
                    iac = when {
                        b == IAC -> { octet(IAC, lignes); 0 }          // IAC IAC = l'octet 255
                        b == SB -> { dansSb = true; sbIac = false; 0 }
                        b >= 251 -> 2                                  // WILL / WONT / DO / DONT + option
                        else -> 0
                    }
                    continue
                }
                2 -> { iac = 0; continue }
            }
            if (b == IAC) { iac = 1; continue }
            octet(b, lignes)
        }
        return lignes
    }

    private fun octet(b: Int, lignes: MutableList<String>) {
        if (b == 10 || b == 13) {
            if (tropLongue) tropLongue = false
            else if (tampon.size() > 0) TexteCluster.nettoyer(tampon.toByteArray()).takeIf { it.isNotEmpty() }?.let { lignes += it }
            tampon.reset()
            return
        }
        if (tropLongue) return
        tampon.write(b)
        if (tampon.size() > max) { tampon.reset(); tropLongue = true }
    }

    fun enCours(): String = TexteCluster.nettoyer(tampon.toByteArray())
    fun oublierEnCours() = tampon.reset()

    private companion object {
        const val IAC = 255; const val SB = 250; const val SE = 240
    }
}

/** Fin d'une session telnet. */
enum class FinSession(val fatale: Boolean) {
    FERMEE(false), INJOIGNABLE(false), MUETTE(false), ARRET(false),
    /** Insister mène au bannissement : la source n'est plus réessayée avant la prochaine connexion au poste. */
    INDICATIF_REFUSE(true), MOT_DE_PASSE(true),
}

data class ResultatSession(val fin: FinSession, val identifie: Boolean, val spots: Int, val dureeMs: Long, val detail: String = "")

/**
 * Une connexion à un cluster ou au RBN, en LECTURE SEULE : le seul envoi est l'indicatif, à l'invite (ou après 10 s
 * de silence). Aucune commande, aucun spot, aucune réponse aux négociations telnet (retirées du flux). Un serveur
 * qui demande un mot de passe n'est pas pris en charge (fin « mot de passe », fatale).
 *
 * Lecture bloquante avec délai court ([lire] rend -2 quand rien n'arrive) : la session regarde [arret] au moins
 * une fois par seconde.
 */
class SessionTelnet(
    private val indicatif: String,
    private val horloge: () -> Long,
    private val silenceLoginMs: Long = 10_000,
    private val muetteMs: Long = 300_000,
    private val attenteRefusMs: Long = 5_000,
) {
    private val invite = Regex("(login|call(sign)?|indicatif)\\s*[:>]?\\s*$", RegexOption.IGNORE_CASE)
    private val motDePasse = Regex("(password|passwd|mot de passe)\\s*[:>]?\\s*$", RegexOption.IGNORE_CASE)
    private val refus = Regex("invalid|not a valid|not allowed|not permitted|refused|denied|sorry|bad call|unknown call|incorrect|wrong", RegexOption.IGNORE_CASE)

    fun executer(entree: InputStream, sortie: OutputStream, arret: () -> Boolean, surLigne: (String) -> Unit, surIdentifie: () -> Unit): ResultatSession {
        require(TexteCluster.problemeIndicatif(indicatif) == null) { "indicatif inenvoyable" }
        val debut = horloge()
        val decoupe = DecoupeLignes()
        val buf = ByteArray(4096)
        var envoye = false
        var envoyeA = 0L
        var identifie = false
        var spots = 0
        var derniere = debut
        fun fin(f: FinSession, detail: String = "") = ResultatSession(f, identifie, spots, horloge() - debut, detail)
        fun identifier() { if (!identifie) { identifie = true; surIdentifie() } }
        while (true) {
            if (arret()) return fin(FinSession.ARRET)
            val n = try {
                entree.read(buf)
            } catch (e: SocketTimeoutException) {
                -2
            } catch (e: java.io.IOException) {
                return fin(if (identifie) FinSession.FERMEE else FinSession.INJOIGNABLE, e.javaClass.simpleName)
            }
            val t = horloge()
            if (n == -1) {
                // Fermé juste après l'indicatif, sans identification : le serveur l'a refusé.
                return if (envoye && !identifie) fin(FinSession.INDICATIF_REFUSE, "connexion fermée après l'indicatif")
                else fin(if (identifie) FinSession.FERMEE else FinSession.INJOIGNABLE)
            }
            val lignes = if (n > 0) { derniere = t; decoupe.nourrir(buf, n) } else emptyList()
            if (n <= 0 && t - derniere >= muetteMs) return fin(FinSession.MUETTE)
            for (l in lignes) {
                if (!identifie && envoye && refus.containsMatchIn(l)) return fin(FinSession.INDICATIF_REFUSE, l.take(120))
                if (LigneDx.estLigneDx(l)) { spots++; if (envoye) identifier() }
                if (identifie) surLigne(l)
            }
            if (!identifie) {
                val texte = decoupe.enCours().ifEmpty { lignes.lastOrNull().orEmpty() }
                when {
                    !envoye && (invite.containsMatchIn(texte) || t - debut >= silenceLoginMs) -> {
                        sortie.write((indicatif + "\r\n").toByteArray(Charsets.UTF_8)); sortie.flush()
                        envoye = true; envoyeA = t; decoupe.oublierEnCours()
                    }
                    envoye && motDePasse.containsMatchIn(texte) -> return fin(FinSession.MOT_DE_PASSE)
                    envoye && t - envoyeA >= attenteRefusMs -> identifier()  // aucun refus en 5 s : accepté
                }
            }
        }
    }
}
