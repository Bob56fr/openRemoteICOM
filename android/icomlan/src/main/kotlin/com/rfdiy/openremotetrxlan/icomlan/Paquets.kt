// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan

/** Les trois flux UDP du poste (docs/protocole-icom-lan.md § 1). */
enum class Canal { CONTROLE, CIV, SON }

/** Longueurs des paquets : le type d'un paquet se reconnaît d'abord à sa longueur (§ 2). */
object Taille {
    const val CONTROLE = 0x10
    const val PING = 0x15
    const val OUVERTURE_CIV = 0x16
    const val EN_TETE_CIV = 0x15
    const val EN_TETE_SON = 0x18
    const val JETON = 0x40
    const val ETAT = 0x50
    const val REPONSE_IDENTIFICATION = 0x60
    const val IDENTIFICATION = 0x80
    const val FLUX = 0x90
    const val CAPACITES = 0xA8
}

/** Types des paquets de contrôle de 16 octets et du ping (§ 4.1, § 4.2). */
object TypePaquet {
    const val INACTIF = 0x00
    const val RENVOI = 0x01
    const val ES_TU_LA = 0x03
    const val JE_SUIS_LA = 0x04
    const val AU_REVOIR = 0x05
    const val PRET = 0x06
    const val PING = 0x07
}

/** Nature d'une demande de session, octet 0x15 (§ 5.4, § 9.1). */
object Nature {
    const val IDENTIFICATION = 0x00
    const val RENDRE_JETON = 0x01
    const val CONFIRMER_JETON = 0x02
    const val DEMANDE_FLUX = 0x03
    const val RENDRE_FLUX = 0x04
    const val RENOUVELER_JETON = 0x05
}

/** Codecs du son (§ 8.1). Les postes Icom n'ont ni Opus ni ADPCM. */
object Codec {
    const val ULAW_MONO = 0x01
    const val PCM8_MONO = 0x02
    const val PCM16_MONO = 0x04
    const val PCM8_STEREO = 0x08
    const val PCM16_STEREO = 0x10
    const val ULAW_STEREO = 0x20
}

/** En-tête commun de 16 octets (§ 3), le reste du paquet à zéro. */
fun nouveauPaquet(longueur: Int, type: Int, seq: Int, sidEmetteur: Int, sidDestinataire: Int): ByteArray {
    val d = ByteArray(longueur)
    d.ecrireLe32(0, longueur)
    d.ecrireLe16(4, type)
    d.ecrireLe16(6, seq)
    d.ecrireBe32(8, sidEmetteur)
    d.ecrireBe32(12, sidDestinataire)
    return d
}

internal fun ByteArray.typePaquet(): Int = le16(4)
internal fun ByteArray.seqPaquet(): Int = le16(6)
internal fun ByteArray.sidEmetteur(): Int = be32(8)
