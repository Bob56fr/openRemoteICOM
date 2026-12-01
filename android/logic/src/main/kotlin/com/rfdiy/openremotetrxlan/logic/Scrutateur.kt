// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/**
 * Relit le poste en continu, pour que [EtatPoste] reste frais (CAHIER-DES-CHARGES.md § 6.2, règle 8 :
 * l'état d'émission est toujours relu). Au plus [parTic] commandes par tic, pour ne pas saturer le CI-V.
 */
class Scrutateur(private val modele: ModelePoste, private val commandeur: Commandeur, private val parTic: Int = 2) {
    private class Lecture(val corps: IntArray, val periodeRx: Long, val periodeTx: Long) {
        var derniere = Long.MIN_VALUE / 2
    }

    private val lectures = listOf(
        Lecture(intArrayOf(0x1C, 0x00), 200, 200),
        Lecture(intArrayOf(0x03), 1000, 400),
        Lecture(intArrayOf(0x0F), 1000, 400),
        Lecture(intArrayOf(0x25, 0x01), 1000, 400),
        Lecture(intArrayOf(0x04), 1000, 500),
        Lecture(intArrayOf(0x1A, 0x06), 1000, 500),
        Lecture(intArrayOf(0x14, 0x0A), 2000, 1000),
        Lecture(intArrayOf(0x1A, 0x05, 0x00, modele.menuTot), 5000, 5000),
        Lecture(intArrayOf(0x1A, 0x05, 0x00, modele.menuDataOffMod), 3000, 3000),
        Lecture(intArrayOf(0x16, 0x46), 3000, 3000),
        Lecture(intArrayOf(0x1A, 0x05, 0x00, modele.menuNiveauLan), 5000, 10_000),
        Lecture(intArrayOf(0x1A, 0x05, 0x00, modele.menuAfSqlLan), 5000, 10_000),
        // Affichage : S-mètre en réception, Po / TOS / ALC en émission, réglages de réception.
        Lecture(intArrayOf(0x15, 0x02), 250, 60_000),
        Lecture(intArrayOf(0x15, 0x01), 250, 60_000),
        // Coupleur : l'accord émet, donc relu souvent en émission pour voir « accord en cours » puis le résultat.
        Lecture(intArrayOf(0x1C, 0x01), 1000, 250),
        Lecture(intArrayOf(0x21, 0x01), 1000, 10_000),
        Lecture(intArrayOf(0x21, 0x00), 1000, 10_000),
        Lecture(intArrayOf(0x15, 0x11), 60_000, 300),
        Lecture(intArrayOf(0x15, 0x12), 60_000, 300),
        Lecture(intArrayOf(0x15, 0x13), 60_000, 300),
        Lecture(intArrayOf(0x16, 0x02), 2000, 10_000),
        Lecture(intArrayOf(0x11), 2000, 10_000),
        Lecture(intArrayOf(0x16, 0x22), 2000, 10_000),
        Lecture(intArrayOf(0x16, 0x40), 2000, 10_000),
        Lecture(intArrayOf(0x14, 0x03), 2000, 10_000),
    )

    /** Étalonnage du squelch en cours : réglage SQL relu toutes les 300 ms (lot L5 bis). */
    var squelchRapide = false

    /** Spectre affiché : ses réglages sont relus (lot L5). */
    var spectre = false

    private val lecturesSpectre = listOf(
        Lecture(intArrayOf(0x27, 0x14, 0x00), 3000, 10_000),
        Lecture(intArrayOf(0x27, 0x15, 0x00), 3000, 10_000),
        Lecture(intArrayOf(0x27, 0x1A, 0x00), 3000, 10_000),
        Lecture(intArrayOf(0x27, 0x19, 0x00), 3000, 10_000),
        Lecture(intArrayOf(0x27, 0x11), 5000, 10_000),
    )

    /** Tout relire au prochain tic (connexion, retour au premier plan). */
    fun toutRelire() = (lectures + lecturesSpectre).forEach { it.derniere = Long.MIN_VALUE / 2 }

    fun tic(t: Long, enEmission: Boolean) {
        var n = 0
        // La lecture de l'état d'émission passe toujours en premier quand elle est due (sécurité).
        val toutes = if (spectre) lectures + lecturesSpectre else lectures
        for (l in toutes.sortedWith(compareBy({ !(it.corps[0] == 0x1C && it.corps.getOrNull(1) == 0x00) }, { it.derniere }))) {
            if (n >= parTic) break
            val periode = if (squelchRapide && l.corps.contentEquals(intArrayOf(0x14, 0x03))) 300L
                else if (enEmission) l.periodeTx else l.periodeRx
            if (t - l.derniere >= periode) {
                commandeur.lire(*l.corps)
                l.derniere = t
                n++
            }
        }
    }
}
