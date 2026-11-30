// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan.simulateur

import com.rfdiy.openremotetrxlan.icomlan.Canal
import com.rfdiy.openremotetrxlan.icomlan.ClientIcom
import com.rfdiy.openremotetrxlan.icomlan.ConfigClient
import com.rfdiy.openremotetrxlan.icomlan.EcouteurClient
import kotlin.random.Random

/**
 * Réseau simulé entre un [ClientIcom] et un [FauxPoste], en temps simulé (ms) : latence, pertes,
 * coupure totale, client mort. Sert aux tests de panne (cahier des charges § 6.2, règle 13).
 */
class ReseauSimule(
    config: ConfigClient,
    ecouteur: EcouteurClient,
    comportement: ComportementFauxPoste = ComportementFauxPoste(),
    private val latenceMs: Long = 2,
    graine: Int = 7,
) {
    private class EnVol(val arrivee: Long, val versPoste: Boolean, val canal: Canal, val d: ByteArray)

    private val alea = Random(graine)
    private val enVol = ArrayList<EnVol>()

    var t = 0L
        private set

    /** Probabilité de perte de chaque paquet, dans chaque sens. */
    var perte = 0.0

    /** Réseau coupé : plus rien ne passe. */
    var coupe = false

    /** Client mort (application tuée) : il n'envoie plus rien et ne reçoit plus rien. */
    var clientMort = false

    /** Filtre de perte ciblée : renvoie vrai pour jeter ce paquet. */
    var jeter: (versPoste: Boolean, canal: Canal, d: ByteArray) -> Boolean = { _, _, _ -> false }

    /** Appelé après chaque pas, pour faire tourner ce qui est au-dessus du client (logique, sécurité). */
    var apresTic: (Long) -> Unit = {}

    var paquetsVersPoste = 0L
        private set

    val poste = FauxPoste(comportement, { canal, d -> envoyer(false, canal, d) }, Random(graine + 1))
    val client = ClientIcom(config, { canal, d -> if (!clientMort) envoyer(true, canal, d) }, ecouteur,
        { 40002 to 40003 }, Random(graine + 2))

    private fun envoyer(versPoste: Boolean, canal: Canal, d: ByteArray) {
        if (versPoste) paquetsVersPoste++
        if (coupe) return
        if (perte > 0 && alea.nextDouble() < perte) return
        if (jeter(versPoste, canal, d)) return
        enVol += EnVol(t + latenceMs, versPoste, canal, d.copyOf())
    }

    /** Avance le temps de [dureeMs] par pas de [pasMs] : livraisons puis tics. */
    fun avancer(dureeMs: Long, pasMs: Long = 5) {
        val fin = t + dureeMs
        while (t < fin) {
            t += pasMs
            val prets = enVol.filter { it.arrivee <= t }
            enVol.removeAll(prets.toSet())
            for (p in prets) {
                if (p.versPoste) poste.recevoir(p.canal, p.d, t)
                else if (!clientMort) client.recevoir(p.canal, p.d, t)
            }
            poste.tic(t)
            if (!clientMort) {
                client.tic(t)
                apresTic(t)
            }
        }
    }

    /** Avance jusqu'à ce que [condition] soit vraie, au plus [maxMs]. Rend vrai si elle l'est devenue. */
    fun avancerJusqua(maxMs: Long, condition: () -> Boolean): Boolean {
        val fin = t + maxMs
        while (t < fin) {
            if (condition()) return true
            avancer(5)
        }
        return condition()
    }
}
