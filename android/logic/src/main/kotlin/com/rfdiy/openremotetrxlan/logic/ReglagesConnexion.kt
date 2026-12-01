// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/** Réglages du poste vérifiés à la connexion (CAHIER-DES-CHARGES.md § 7). */
enum class Reglage {
    /** DATA OFF MOD : source de modulation en USB, LSB, AM, FM ; doit être LAN. */
    SOURCE_PHONIE,
    /** VOX : doit être coupé (sinon le son du réseau pourrait déclencher l'émission). */
    VOX,
    /** TOT du poste : seule protection si le téléphone meurt en pleine émission ; 3 min voulues. */
    TOT_POSTE,
    /** Niveau de modulation LAN (lot L5 ter) : préférence de l'opérateur, pas une condition d'émission. */
    NIVEAU_LAN,
    /** Squelch appliqué au son LAN (« AF SQL », lot L5 ter) : préférence de l'opérateur. */
    AF_SQL_LAN,
    ;

    companion object {
        /** Réglages vérifiés à la connexion pour pouvoir émettre (§ 7). */
        val CONFORMITE = listOf(SOURCE_PHONIE, VOX, TOT_POSTE)
    }
}

data class Ecart(val reglage: Reglage, val actuel: Int, val voulu: Int)

/** Valeurs d'origine gardées dans le téléphone, par poste, pour survivre à une coupure (§ 7). */
interface MemoireReglages {
    fun lire(): Map<Reglage, Int>
    fun ecrire(valeurs: Map<Reglage, Int>)
    fun effacer()
}

class MemoireEnRam : MemoireReglages {
    private var valeurs: Map<Reglage, Int> = emptyMap()
    override fun lire() = valeurs
    override fun ecrire(valeurs: Map<Reglage, Int>) { this.valeurs = valeurs }
    override fun effacer() { valeurs = emptyMap() }
}

/**
 * Compare les réglages relus aux réglages voulus, corrige d'un appui en gardant les valeurs d'origine,
 * et les remet en partant (RS-BA1 fait de même, docs/protocole-icom-lan.md § 9.1).
 */
class ReglagesConnexion(
    private val modele: ModelePoste,
    private val etat: EtatPoste,
    private val commandeur: Commandeur,
    private val memoire: MemoireReglages,
) {
    private fun actuel(r: Reglage): Int? = when (r) {
        Reglage.SOURCE_PHONIE -> etat.sourcePhonie?.valeur
        Reglage.VOX -> etat.vox?.valeur
        Reglage.TOT_POSTE -> etat.tot?.valeur
        Reglage.NIVEAU_LAN -> etat.menu(modele.menuNiveauLan)?.valeur
        Reglage.AF_SQL_LAN -> etat.menu(modele.menuAfSqlLan)?.valeur
    }

    private fun voulu(r: Reglage): Int = when (r) {
        Reglage.SOURCE_PHONIE -> modele.sourceLan
        Reglage.VOX -> 0
        Reglage.TOT_POSTE -> modele.totVoulu
        Reglage.NIVEAU_LAN, Reglage.AF_SQL_LAN -> actuel(r) ?: 0
    }

    /** Null tant que tout n'a pas été relu ; sinon la liste des écarts (vide = tout est bon). */
    fun ecarts(): List<Ecart>? {
        val liste = mutableListOf<Ecart>()
        for (r in Reglage.CONFORMITE) {
            val a = actuel(r) ?: return null
            if (!conforme(r, a)) liste += Ecart(r, a, voulu(r))
        }
        return liste
    }

    /** Un TOT plus court que voulu reste conforme ; OFF ne l'est jamais. */
    private fun conforme(r: Reglage, a: Int): Boolean = when (r) {
        Reglage.TOT_POSTE -> {
            val s = modele.totValeurs[a] ?: return false
            s in 1..(modele.totValeurs[modele.totVoulu] ?: 0)
        }
        else -> a == voulu(r)
    }

    /** Corrige les écarts (l'opérateur a appuyé sur « Corriger ») ; garde d'abord les valeurs d'origine. */
    fun corriger(ecarts: List<Ecart>) {
        val origine = memoire.lire().toMutableMap()
        for (e in ecarts) origine.putIfAbsent(e.reglage, e.actuel)
        memoire.ecrire(origine)
        for (e in ecarts) ecrire(e.reglage, e.voulu)
        // Relecture : le scrutateur relira ces menus ; on les redemande tout de suite.
        commandeur.lire(0x1A, 0x05, 0x00, modele.menuDataOffMod)
        commandeur.lire(0x16, 0x46)
        commandeur.lire(0x1A, 0x05, 0x00, modele.menuTot)
    }

    /**
     * Préférence audio de l'opérateur (niveau LAN, AF SQL) écrite au poste ; la valeur d'origine est gardée la
     * première fois et remise en partant, comme les réglages du § 7. Rien si la valeur d'origine n'est pas encore lue.
     */
    fun appliquerPreference(r: Reglage, v: Int): Boolean {
        val a = actuel(r) ?: return false
        if (a == v) return true
        val origine = memoire.lire().toMutableMap()
        origine.putIfAbsent(r, a)
        memoire.ecrire(origine)
        ecrire(r, v)
        when (r) {
            Reglage.NIVEAU_LAN -> commandeur.lire(0x1A, 0x05, 0x00, modele.menuNiveauLan)
            Reglage.AF_SQL_LAN -> commandeur.lire(0x1A, 0x05, 0x00, modele.menuAfSqlLan)
            else -> Unit
        }
        return true
    }

    /** Réglages modifiés par nous lors d'une session précédente et pas encore remis. */
    fun aRemettre(): Map<Reglage, Int> = memoire.lire()

    /**
     * Remet les valeurs d'origine (déconnexion). La source de modulation n'est JAMAIS laissée sur LAN : celle
     * d'origine si on la connaît (MIC + ACC, MIC + USB…), sinon MIC, pour que l'opérateur reprenne la main au micro de
     * la façade (demande de l'utilisateur du 2026-12-01 : poste déjà sur LAN à la connexion = origine inconnue).
     */
    fun remettre() {
        val origine = memoire.lire()
        for ((r, v) in origine) if (r != Reglage.SOURCE_PHONIE) ecrire(r, v)
        ecrire(Reglage.SOURCE_PHONIE, sourceEnPartant(origine[Reglage.SOURCE_PHONIE]))
        commandeur.lire(0x1A, 0x05, 0x00, modele.menuDataOffMod)
        memoire.effacer()
    }

    /** Source rendue en partant : celle d'origine, sauf inconnue, LAN ou hors des valeurs du poste -> MIC. */
    fun sourceEnPartant(origine: Int?): Int =
        origine?.takeIf { it != modele.sourceLan && it in 0..modele.sourceMax } ?: modele.sourceMic

    private fun ecrire(r: Reglage, v: Int) {
        when (r) {
            Reglage.SOURCE_PHONIE -> commandeur.ecrire(0x1A, 0x05, 0x00, modele.menuDataOffMod, v)
            Reglage.VOX -> commandeur.ecrire(0x16, 0x46, v)
            Reglage.TOT_POSTE -> commandeur.ecrire(0x1A, 0x05, 0x00, modele.menuTot, v)
            Reglage.NIVEAU_LAN -> commandeur.ecrire(byteArrayOf(0x1A, 0x05, 0x00, modele.menuNiveauLan.toByte()) +
                com.rfdiy.openremotetrxlan.icomlan.civ.Civ.niveauBcd(v.coerceIn(0, 255)))
            Reglage.AF_SQL_LAN -> commandeur.ecrire(0x1A, 0x05, 0x00, modele.menuAfSqlLan, v)
        }
    }
}
