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
    }

    private fun voulu(r: Reglage): Int = when (r) {
        Reglage.SOURCE_PHONIE -> modele.sourceLan
        Reglage.VOX -> 0
        Reglage.TOT_POSTE -> modele.totVoulu
    }

    /** Null tant que tout n'a pas été relu ; sinon la liste des écarts (vide = tout est bon). */
    fun ecarts(): List<Ecart>? {
        val liste = mutableListOf<Ecart>()
        for (r in Reglage.entries) {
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

    /** Réglages modifiés par nous lors d'une session précédente et pas encore remis. */
    fun aRemettre(): Map<Reglage, Int> = memoire.lire()

    /** Remet les valeurs d'origine (déconnexion avec « remettre mes réglages en partant »). */
    fun remettre() {
        val origine = memoire.lire()
        for ((r, v) in origine) ecrire(r, v)
        memoire.effacer()
    }

    private fun ecrire(r: Reglage, v: Int) {
        when (r) {
            Reglage.SOURCE_PHONIE -> commandeur.ecrire(0x1A, 0x05, 0x00, modele.menuDataOffMod, v)
            Reglage.VOX -> commandeur.ecrire(0x16, 0x46, v)
            Reglage.TOT_POSTE -> commandeur.ecrire(0x1A, 0x05, 0x00, modele.menuTot, v)
        }
    }
}
