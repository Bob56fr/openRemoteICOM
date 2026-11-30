// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/**
 * Tampon anti-gigue du son reçu (lot L4) : les tranches de 20 ms arrivent par paquets irréguliers (Wi-Fi, 4G),
 * le haut-parleur les veut régulières. Pur et sans fil : le fil réseau [ajouter], le fil de lecture [prendre]
 * (appels synchronisés par l'appelant).
 *
 * - Au démarrage et après un trou, on attend [amorceTranches] tranches avant de jouer (latence de départ).
 * - Au-delà de [maxTranches] en attente, les plus anciennes sont jetées : la latence ne grimpe jamais.
 */
class TamponGigue(
    private val amorceTranches: Int = 4,
    private val maxTranches: Int = 15,
) {
    private val file = ArrayDeque<ByteArray>()
    private var amorce = true

    var jetees = 0L
        private set
    var trous = 0L
        private set

    val enAttente get() = file.size

    fun ajouter(tranche: ByteArray) {
        file.addLast(tranche)
        while (file.size > maxTranches) {
            file.removeFirst()
            jetees++
        }
    }

    /** Tranche suivante à jouer, ou null (amorce en cours ou tampon vide : jouer du silence). */
    fun prendre(): ByteArray? {
        if (amorce) {
            if (file.size < amorceTranches) return null
            amorce = false
        }
        val t = file.removeFirstOrNull()
        if (t == null) {
            amorce = true
            trous++
        }
        return t
    }

    fun vider() {
        file.clear()
        amorce = true
    }
}
