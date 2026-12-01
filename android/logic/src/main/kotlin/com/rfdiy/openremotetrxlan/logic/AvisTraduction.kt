// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic

/**
 * Fenêtre « clin d'œil » de la traduction japonaise : nous avons fait de notre mieux, vos conseils sont les
 * bienvenus (discussion GitHub). Montrée en japonais à la première utilisation, puis seulement quand les textes
 * japonais ont changé (mise à jour) ; jamais pendant une émission (elle cacherait le STOP).
 */
object AvisTraduction {
    /** Langues dont la traduction attend des relecteurs. */
    val LANGUES = setOf("ja")

    /** Discussion GitHub des conseils de traduction. */
    const val URL = "https://github.com/Bob56fr/openRemoteTRXLan/discussions/1"

    /** [vu] : empreinte des textes ([Tr.signature]) mémorisée à la dernière fermeture, null = jamais vue. */
    fun aMontrer(lang: String, vu: String?, emission: Boolean): Boolean =
        lang in LANGUES && !emission && vu != Tr.signature(lang)
}
