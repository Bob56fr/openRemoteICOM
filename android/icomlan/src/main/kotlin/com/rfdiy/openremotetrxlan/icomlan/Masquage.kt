// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
//
// Table de masquage du compte et du mot de passe : donnée du protocole, reprise de kappanhang.
// kappanhang : MIT License, Copyright (c) 2020 Norbert Varga HA2NON, Akos Marton ES1AKOS.
// Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
// associated documentation files (the "Software"), to deal in the Software without restriction,
// subject to the following conditions: the above copyright notice and this permission notice shall be
// included in all copies or substantial portions of the Software. THE SOFTWARE IS PROVIDED "AS IS",
// WITHOUT WARRANTY OF ANY KIND.
package com.rfdiy.openremotetrxlan.icomlan

/**
 * Masquage du compte et du mot de passe (docs/protocole-icom-lan.md § 6).
 * Ce n'est PAS un chiffrement : la table est publique et la transformation s'inverse immédiatement.
 */
object Masquage {
    // Index = code du caractère - 32, pour les codes 32 à 126.
    private val TABLE = intArrayOf(
        0x47, 0x5d, 0x4c, 0x42, 0x66, 0x20, 0x23, 0x46, 0x4e, 0x57, 0x45, 0x3d, 0x67, 0x76, 0x60, 0x41,
        0x62, 0x39, 0x59, 0x2d, 0x68, 0x7e, 0x7c, 0x65, 0x7d, 0x49, 0x29, 0x72, 0x73, 0x78, 0x21, 0x6e,
        0x5a, 0x5e, 0x4a, 0x3e, 0x71, 0x2c, 0x2a, 0x54, 0x3c, 0x3a, 0x63, 0x4f, 0x43, 0x75, 0x27, 0x79,
        0x5b, 0x35, 0x70, 0x48, 0x6b, 0x56, 0x6f, 0x34, 0x32, 0x6c, 0x30, 0x61, 0x6d, 0x7b, 0x2f, 0x4b,
        0x64, 0x38, 0x2b, 0x2e, 0x50, 0x40, 0x3f, 0x55, 0x33, 0x37, 0x25, 0x77, 0x24, 0x26, 0x74, 0x6a,
        0x28, 0x53, 0x4d, 0x69, 0x22, 0x5c, 0x44, 0x31, 0x36, 0x58, 0x3b, 0x7a, 0x51, 0x5f, 0x52,
    )

    const val LONGUEUR = 16

    /** Texte ASCII imprimable de 16 caractères au plus, sinon [IllegalArgumentException]. */
    fun masquer(texte: String): ByteArray {
        require(texte.length <= LONGUEUR) { "16 caractères au plus" }
        require(texte.all { it.code in 32..126 }) { "caractères ASCII imprimables seulement" }
        val sortie = ByteArray(LONGUEUR)
        texte.forEachIndexed { i, c ->
            var p = c.code + i
            if (p > 126) p = 32 + p % 127
            sortie[i] = TABLE[p - 32].toByte()
        }
        return sortie
    }
}
