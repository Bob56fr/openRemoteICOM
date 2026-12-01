// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

import java.util.Properties

/**
 * Ce qui diffère d'un modèle de poste à l'autre, lu dans `modeles/<nom>.properties`
 * (CAHIER-DES-CHARGES.md § 2 : aucun code propre à un modèle dans la logique).
 */
class ModelePoste(
    val nom: String,
    val adresseCiv: Int,
    val menuDataOffMod: Int,
    val menuDataMod: Int,
    val menuNiveauLan: Int,
    val menuTot: Int,
    val menuAfSqlLan: Int,
    val sourceLan: Int,
    val sourceMax: Int,
    /** Source rendue à la déconnexion quand celle d'origine est inconnue ou LAN : le micro de la façade. */
    val sourceMic: Int,
    /** Valeur CI-V du TOT -> durée en secondes (0 = OFF). */
    val totValeurs: Map<Int, Int>,
    val totVoulu: Int,
    val echellePuissance: Int,
    val puissanceMaxW: Int,
    val plafondFmW: Int,
    val plafondAmW: Int,
) {
    /** Puissance en watts -> valeur CI-V (arrondie vers le bas : on ne dépasse jamais le plafond). */
    fun valeurPuissance(watts: Int): Int = (watts.toLong() * echellePuissance / puissanceMaxW).toInt()

    fun watts(valeur: Int): Double = valeur.toDouble() * puissanceMaxW / echellePuissance

    companion object {
        fun charger(nom: String): ModelePoste {
            val flux = ModelePoste::class.java.getResourceAsStream("/modeles/$nom.properties")
                ?: error("modèle inconnu : $nom")
            val p = Properties().apply { flux.use { load(it.reader(Charsets.UTF_8)) } }
            fun hexa(cle: String) = p.getProperty(cle)?.trim()?.toInt(16) ?: error("$nom : $cle manquant")
            fun entier(cle: String) = p.getProperty(cle)?.trim()?.toInt() ?: error("$nom : $cle manquant")
            val tot = p.getProperty("tot.valeurs").split(',').associate {
                val (v, s) = it.trim().split(':')
                v.toInt() to s.toInt()
            }
            return ModelePoste(
                nom = p.getProperty("nom"),
                adresseCiv = hexa("adresse_civ"),
                menuDataOffMod = hexa("menu.data_off_mod"),
                menuDataMod = hexa("menu.data_mod"),
                menuNiveauLan = hexa("menu.niveau_lan"),
                menuTot = hexa("menu.tot"),
                menuAfSqlLan = hexa("menu.lan_af_sql"),
                sourceLan = entier("source.lan"),
                sourceMax = entier("source.max"),
                sourceMic = entier("source.mic"),
                totValeurs = tot,
                totVoulu = entier("tot.voulu"),
                echellePuissance = entier("puissance.echelle"),
                puissanceMaxW = entier("puissance.max_w"),
                plafondFmW = entier("plafond.fm_w"),
                plafondAmW = entier("plafond.am_w"),
            )
        }
    }
}

/** Modes CI-V (commande 04 / 06). */
object ModeCiv {
    const val LSB = 0x00
    const val USB = 0x01
    const val AM = 0x02
    const val CW = 0x03
    const val RTTY = 0x04
    const val FM = 0x05
    const val CW_R = 0x07
    const val RTTY_R = 0x08

    /** Modes de phonie proposés en v1 (CAHIER-DES-CHARGES.md § 9). */
    val PHONIE = setOf(LSB, USB, AM, FM)

    /** Modes à porteuse : puissance plafonnée (§ 6.2, règle 4 bis). */
    val PORTEUSE = setOf(AM, FM)

    fun nom(m: Int) = when (m) {
        LSB -> "LSB"; USB -> "USB"; AM -> "AM"; CW -> "CW"; RTTY -> "RTTY"; FM -> "FM"; CW_R -> "CW-R"; RTTY_R -> "RTTY-R"
        else -> "mode %02x".format(m)
    }
}

/** Plage de fréquences où l'émission est permise, en hertz, bornes comprises. */
data class Bande(val debutHz: Long, val finHz: Long) {
    operator fun contains(hz: Long) = hz in debutHz..finHz

    companion object {
        /**
         * Proposition par défaut, bandes radioamateurs HF et 50 MHz en France (à faire valider et régler par
         * l'opérateur : c'est sa licence). Liste vide = réception seule.
         */
        val FRANCE_HF_50 = listOf(
            Bande(1_810_000, 2_000_000), Bande(3_500_000, 3_800_000), Bande(5_351_500, 5_366_500),
            Bande(7_000_000, 7_200_000), Bande(10_100_000, 10_150_000), Bande(14_000_000, 14_350_000),
            Bande(18_068_000, 18_168_000), Bande(21_000_000, 21_450_000), Bande(24_890_000, 24_990_000),
            Bande(28_000_000, 29_700_000), Bande(50_000_000, 52_000_000),
        )
    }
}
