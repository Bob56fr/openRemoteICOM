// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

/** Nettoyage du texte venu d'internet (serveurs de cluster, page des cibistes) et contrôle des indicatifs. */
object TexteCluster {
    /** Octets au plus par ligne reçue ; au-delà, la ligne est jetée. */
    const val LIGNE_MAX = 512
    const val INDICATIF_PERSO_MAX = 20

    private val INDICATIF = Regex("[A-Z0-9]+(?:/[A-Z0-9]+){0,2}")
    private val SUFFIXE = Regex("-(#|\\d{1,2})$")

    /** Ligne reçue -> texte : UTF-8, sinon Latin-1 ; tabulations en espaces ; contrôle et sens d'écriture retirés. */
    fun nettoyer(octets: ByteArray): String {
        val decodeur = Charsets.UTF_8.newDecoder()
        val texte = try {
            decodeur.decode(java.nio.ByteBuffer.wrap(octets)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            String(octets, Charsets.ISO_8859_1)
        }
        return garder(texte).trimEnd()
    }

    /** Retire les caractères de contrôle, de format (sens d'écriture) et les substituts isolés. */
    fun garder(texte: String): String {
        val sb = StringBuilder(texte.length)
        for (c in texte) {
            if (c == '\t') { sb.append(' '); continue }
            when (Character.getType(c).toByte()) {
                Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED -> Unit
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** « DK8NE-# » -> « DK8NE », « F5ABC-2 » -> « F5ABC ». */
    fun base(indicatif: String): String {
        var c = indicatif.uppercase().trim()
        while (true) {
            val coupe = c.replace(SUFFIXE, "")
            if (coupe == c) return c
            c = coupe
        }
    }

    /** Forme plausible d'un indicatif reçu : 3 à 15 caractères A-Z 0-9 /, au moins une lettre et un chiffre. */
    fun estIndicatif(c: String): Boolean =
        c.length in 3..15 && INDICATIF.matches(c) && c.any { it.isDigit() } && c.any { it.isLetter() }

    /**
     * Problème de l'indicatif de l'UTILISATEUR (clé de texte `lan.cluster.indicatif_<problème>`), null s'il est
     * envoyable. Aucun contrôle de forme (écouteurs, cibistes passent) : il part tel quel vers le serveur, donc ni
     * espace ni caractère de contrôle (un retour à la ligne y glisserait une commande), et 20 caractères au plus.
     */
    fun problemeIndicatif(c: String): String? {
        val t = c.trim()
        return when {
            t.isEmpty() -> "vide"
            t.length > INDICATIF_PERSO_MAX -> "long"
            t.any { it.isWhitespace() || it.isISOControl() || Character.getType(it).toByte() == Character.FORMAT } -> "caractere"
            else -> null
        }
    }

    /** Entités HTML courantes (&amp; &lt; &gt; &quot; &#039; &#NN; &#xNN;) ; une entité inconnue reste telle quelle. */
    fun entites(html: String): String {
        if ('&' !in html) return html
        return Regex("&(#x[0-9A-Fa-f]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,8});").replace(html) { m ->
            val e = m.groupValues[1]
            when {
                e.startsWith("#x") -> e.drop(2).toIntOrNull(16)?.let { cp(it) } ?: m.value
                e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { cp(it) } ?: m.value
                else -> NOMMEES[e] ?: m.value
            }
        }
    }

    /** Lit au plus [max] + 1 octets (au-delà : réponse trop grosse, à refuser par l'appelant). */
    fun lireBorne(entree: java.io.InputStream, max: Int): ByteArray {
        val sortie = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16_384)
        while (sortie.size() <= max) {
            val n = entree.read(buf, 0, minOf(buf.size, max + 1 - sortie.size()))
            if (n < 0) break
            sortie.write(buf, 0, n)
        }
        return sortie.toByteArray()
    }

    private fun cp(code: Int): String = if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else ""

    private val NOMMEES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")
}
