// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan

/** De quel côté du protocole joue ce flux : client (téléphone) ou poste (faux poste des tests). */
enum class Cote { CLIENT, POSTE }

enum class EtatFlux { FERME, APPEL, ATTENTE_PRET, OUVERT, CLOS }

/**
 * Transport d'un flux UDP (docs/protocole-icom-lan.md § 4) : ouverture, pings, inactifs, séquences,
 * renvois des paquets perdus, fermeture.
 *
 * Aucun réseau ni horloge ici : on lui donne les paquets reçus et l'heure ([recevoir], [tic]), il rend
 * les paquets à envoyer par [sortie]. Les tests de panne tournent ainsi en temps simulé.
 * Non thread-safe : un seul fil l'utilise.
 */
class TransportFlux(
    val nom: String,
    sidLocal: Int,
    private val cote: Cote,
    private val sortie: (ByteArray) -> Unit,
    /** Inactifs suivis toutes les 100 ms quand rien d'autre ne part (pas sur le flux son). */
    private val inactifs: Boolean = true,
    /** RS-BA1 et le poste envoient un ping toutes les 100 ms sur chaque flux (§ 9.1). */
    private val periodePingMs: Long = 100,
) {
    /** Identifiant de session de ce côté ; changé à chaque reprise de zéro (client neuf, mesures du 2026-12-01). */
    var sidLocal = sidLocal
        private set
    var sidDistant = 0
        private set
    var etat = EtatFlux.FERME
        private set

    /** Heure du dernier paquet reçu, quel qu'il soit (-1 : rien reçu). */
    var dernierRecu = -1L
        private set

    // Statistiques
    var paquetsRecus = 0L
        private set
    var paquetsPerdus = 0L
        private set
    var renvoisFaits = 0L
        private set
    var renvoisDemandes = 0L
        private set
    var allerRetourMs = -1.0
        private set

    private var seq = 1
    private var seqPing = 1
    private val historique = object : LinkedHashMap<Int, ByteArray>(HISTORIQUE, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?) = size > HISTORIQUE
    }
    private var dernierEnvoiSuivi = Long.MIN_VALUE / 2
    private var dernierPing = Long.MIN_VALUE / 2
    private var dernierAppel = Long.MIN_VALUE / 2
    private var dernierControleManquants = Long.MIN_VALUE / 2
    private var attendu = -1
    private val manquants = LinkedHashMap<Int, Int>()
    private val pingsEnVol = HashMap<Int, Long>()

    /** Repart de zéro (reconnexion) : rien de l'ancienne session n'est gardé. */
    fun reinitialiser(nouveauSid: Int = sidLocal) {
        sidLocal = nouveauSid
        etat = EtatFlux.FERME
        sidDistant = 0
        seq = 1
        historique.clear()
        attendu = -1
        manquants.clear()
        pingsEnVol.clear()
        dernierRecu = -1L
    }

    /** Client : commence l'ouverture (« es-tu là ? » toutes les 500 ms jusqu'à la réponse). */
    fun ouvrir(t: Long) {
        check(cote == Cote.CLIENT) { "seul le client ouvre un flux" }
        etat = EtatFlux.APPEL
        appel(t)
    }

    /** Paquet de [longueur] octets avec l'en-tête de ce flux ; la séquence est posée à l'envoi. */
    fun paquet(longueur: Int, type: Int = TypePaquet.INACTIF): ByteArray =
        nouveauPaquet(longueur, type, 0, sidLocal, sidDistant)

    /** Envoie un paquet suivi : pose sa séquence et le garde pour un éventuel renvoi. */
    fun envoyerSuivi(d: ByteArray, t: Long) {
        d.ecrireLe16(6, seq)
        historique[seq] = d.copyOf()
        seq = (seq + 1) and 0xFFFF
        sortie(d)
        dernierEnvoiSuivi = t
    }

    /**
     * Traite un paquet reçu. Ping, renvoi, ouverture et inactif sont traités ici ; tout autre paquet
     * est rendu à la couche du dessus. Rend null si le paquet est consommé.
     */
    fun recevoir(d: ByteArray, t: Long): ByteArray? {
        if (d.size < Taille.CONTROLE) return null
        dernierRecu = t
        paquetsRecus++
        val type = d.typePaquet()
        val s = d.seqPaquet()
        if (d.size == Taille.PING && type == TypePaquet.PING) {
            if (d[0x10].toInt() == 0) {
                val r = nouveauPaquet(Taille.PING, TypePaquet.PING, s, sidLocal, sidDistant)
                r[0x10] = 1
                d.copyInto(r, 0x11, 0x11, 0x15)
                sortie(r)
            } else {
                pingsEnVol.remove(s)?.let { envoi ->
                    val rtt = (t - envoi).toDouble()
                    allerRetourMs = if (allerRetourMs < 0) rtt else (allerRetourMs * 7 + rtt) / 8
                }
            }
            return null
        }
        if (type == TypePaquet.RENVOI && d.size == Taille.CONTROLE) {
            renvoyer(s, s)
            return null
        }
        if (type == TypePaquet.RENVOI && d.size > Taille.CONTROLE && (d.size - Taille.CONTROLE) % 4 == 0) {
            var i = Taille.CONTROLE
            while (i + 4 <= d.size) {
                renvoyer(d.le16(i), d.le16(i + 2))
                i += 4
            }
            return null
        }
        if (d.size == Taille.CONTROLE) {
            when (type) {
                TypePaquet.ES_TU_LA -> {
                    if (cote == Cote.POSTE) {
                        sidDistant = d.sidEmetteur()
                        if (etat == EtatFlux.FERME || etat == EtatFlux.CLOS) etat = EtatFlux.ATTENTE_PRET
                        sortie(paquet(Taille.CONTROLE, TypePaquet.JE_SUIS_LA))
                    }
                    return null
                }
                TypePaquet.JE_SUIS_LA -> {
                    if (cote == Cote.CLIENT && etat == EtatFlux.APPEL) {
                        sidDistant = d.sidEmetteur()
                        etat = EtatFlux.ATTENTE_PRET
                        sortie(nouveauPaquet(Taille.CONTROLE, TypePaquet.PRET, 1, sidLocal, sidDistant))
                        dernierAppel = t
                    }
                    return null
                }
                TypePaquet.PRET -> {
                    if (cote == Cote.POSTE) {
                        sortie(nouveauPaquet(Taille.CONTROLE, TypePaquet.PRET, 1, sidLocal, sidDistant))
                        ouvert() // nouvelle ouverture (reconnexion d'un client) : séquences remises à zéro
                    } else if (etat == EtatFlux.ATTENTE_PRET) {
                        ouvert()
                    }
                    return null
                }
                TypePaquet.AU_REVOIR -> {
                    etat = EtatFlux.CLOS
                    return null
                }
            }
        }
        suivreSequence(s)
        if (d.size == Taille.CONTROLE && type == TypePaquet.INACTIF) return null
        return d
    }

    /** À appeler souvent (toutes les 5 à 20 ms) : appels, pings, inactifs, demandes de renvoi. */
    fun tic(t: Long) {
        when (etat) {
            EtatFlux.APPEL -> if (t - dernierAppel >= PERIODE_APPEL_MS) appel(t)
            EtatFlux.ATTENTE_PRET -> if (cote == Cote.CLIENT && t - dernierAppel >= PERIODE_APPEL_MS) {
                sortie(nouveauPaquet(Taille.CONTROLE, TypePaquet.PRET, 1, sidLocal, sidDistant))
                dernierAppel = t
            }
            EtatFlux.OUVERT -> {
                if (t - dernierPing >= periodePingMs) ping(t)
                if (inactifs && t - dernierEnvoiSuivi >= PERIODE_INACTIF_MS) {
                    envoyerSuivi(paquet(Taille.CONTROLE), t)
                }
                if (manquants.isNotEmpty() && t - dernierControleManquants >= PERIODE_RENVOI_MS) {
                    demanderRenvois()
                    dernierControleManquants = t
                }
            }
            else -> Unit
        }
    }

    /** Ferme le flux : « au revoir » envoyé deux fois. */
    fun fermer() {
        if (sidDistant != 0 && etat != EtatFlux.FERME) {
            repeat(2) { sortie(paquet(Taille.CONTROLE, TypePaquet.AU_REVOIR)) }
        }
        etat = EtatFlux.CLOS
    }

    private fun ouvert() {
        etat = EtatFlux.OUVERT
        seq = 1
        historique.clear()
        attendu = -1
        manquants.clear()
    }

    private fun appel(t: Long) {
        sortie(nouveauPaquet(Taille.CONTROLE, TypePaquet.ES_TU_LA, 0, sidLocal, 0))
        dernierAppel = t
    }

    private fun ping(t: Long) {
        val p = nouveauPaquet(Taille.PING, TypePaquet.PING, seqPing, sidLocal, sidDistant)
        p.ecrireLe32(0x11, t.toInt())
        pingsEnVol[seqPing] = t
        if (pingsEnVol.size > 64) pingsEnVol.remove(pingsEnVol.keys.minByOrNull { pingsEnVol[it]!! })
        seqPing = (seqPing + 1) and 0xFFFF
        sortie(p)
        dernierPing = t
    }

    private fun suivreSequence(s: Int) {
        if (manquants.remove(s) != null) return
        if (attendu < 0) {
            attendu = (s + 1) and 0xFFFF
            return
        }
        val e = ecartSeq(attendu, s)
        when {
            e == 0 -> attendu = (s + 1) and 0xFFFF
            e > 0 -> {
                paquetsPerdus += e
                if (e <= MAX_MANQUANTS) {
                    for (k in 0 until e) manquants.putIfAbsent((attendu + k) and 0xFFFF, 0)
                } else {
                    manquants.clear() // réseau en très mauvais état : inutile de tout redemander
                }
                attendu = (s + 1) and 0xFFFF
            }
            else -> Unit // paquet en retard ou renvoyé : déjà dépassé
        }
    }

    private fun demanderRenvois() {
        val liste = manquants.keys.toList()
        liste.forEach { manquants[it] = manquants[it]!! + 1 }
        manquants.entries.removeIf { it.value > MAX_DEMANDES }
        renvoisDemandes += liste.size
        val d = if (liste.size == 1) {
            nouveauPaquet(Taille.CONTROLE, TypePaquet.RENVOI, liste[0], sidLocal, sidDistant)
        } else {
            val paires = mutableListOf<Pair<Int, Int>>()
            for (s in liste) {
                val der = paires.lastOrNull()
                if (der != null && ((der.second + 1) and 0xFFFF) == s) paires[paires.size - 1] = der.first to s
                else paires += s to s
            }
            val p = nouveauPaquet(Taille.CONTROLE + 4 * paires.size, TypePaquet.RENVOI, 0, sidLocal, sidDistant)
            paires.forEachIndexed { i, (a, b) ->
                p.ecrireLe16(Taille.CONTROLE + 4 * i, a)
                p.ecrireLe16(Taille.CONTROLE + 4 * i + 2, b)
            }
            p
        }
        repeat(2) { sortie(d) }
    }

    private fun renvoyer(a: Int, b: Int) {
        var s = a
        for (n in 0 until MAX_RENVOI_PLAGE) {
            val d = historique[s] ?: nouveauPaquet(Taille.CONTROLE, TypePaquet.INACTIF, s, sidLocal, sidDistant)
            repeat(2) { sortie(d) }
            renvoisFaits++
            if (s == b) break
            s = (s + 1) and 0xFFFF
        }
    }

    companion object {
        const val HISTORIQUE = 500
        const val PERIODE_APPEL_MS = 500L
        const val PERIODE_INACTIF_MS = 100L
        const val PERIODE_RENVOI_MS = 100L
        const val MAX_MANQUANTS = 50
        const val MAX_DEMANDES = 4
        const val MAX_RENVOI_PLAGE = 64
    }
}
