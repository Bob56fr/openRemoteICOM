// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan.outil

import com.rfdiy.openremotetrxlan.icomlan.ConfigClient
import com.rfdiy.openremotetrxlan.icomlan.EcouteurClient
import com.rfdiy.openremotetrxlan.icomlan.EtatClient
import com.rfdiy.openremotetrxlan.icomlan.EvenementSession
import com.rfdiy.openremotetrxlan.icomlan.ParametresSon
import com.rfdiy.openremotetrxlan.icomlan.civ.Civ
import com.rfdiy.openremotetrxlan.icomlan.civ.CommandesCiv
import com.rfdiy.openremotetrxlan.icomlan.hexa
import com.rfdiy.openremotetrxlan.icomlan.reseau.LienUdp
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Essai contre le vrai poste, en RÉCEPTION SEULE : aucune écriture CI-V, émission du son non demandée.
 * Compte et mot de passe lus sur l'entrée standard (deux lignes), jamais en argument ni dans un journal.
 *
 *     gradlew :icomlan:sonde --args="192.168.1.84 [durée en s]"
 */
fun main(args: Array<String>) {
    val hote = args.getOrNull(0) ?: error("usage : sonde <adresse du poste> [durée en s]")
    val duree = args.getOrNull(1)?.toLong() ?: 8
    val entree = System.`in`.bufferedReader()
    val compte = entree.readLine()?.trim().orEmpty()
    val motDePasse = entree.readLine()?.trim().orEmpty()

    val pret = CountDownLatch(1)
    val octetsSon = AtomicLong()
    val maxSon = AtomicLong()
    var adresse = 0xB6

    val ecouteur = object : EcouteurClient {
        override fun surEtat(etat: EtatClient, detail: String) {
            println("[état] $etat : $detail")
            if (etat == EtatClient.PRET || etat == EtatClient.REFUSE) pret.countDown()
        }

        override fun surEvenement(e: EvenementSession) {
            if (e is EvenementSession.CapacitesRecues) {
                val c = e.capacites
                adresse = c.adresseCiv
                println("[poste] « ${c.nom} », son « ${c.nomSon} », CI-V %02x, %d bauds, émission par le réseau : %s"
                    .format(c.adresseCiv, c.vitesseCiv, if (c.emissionPermise) "oui" else "non"))
            }
        }

        override fun surCiv(trame: ByteArray) {
            val tr = Civ.lire(trame) ?: return
            if (tr.estEcho()) return
            if (tr.commande == 0x27) return // spectre
            println("[CI-V] <- ${trame.hexa()}")
        }

        override fun surSon(echantillons: ByteArray) {
            octetsSon.addAndGet(echantillons.size.toLong())
            var i = 0
            while (i + 1 < echantillons.size) {
                val v = ((echantillons[i].toInt() and 0xFF) or (echantillons[i + 1].toInt() shl 8)).toLong()
                if (kotlin.math.abs(v) > maxSon.get()) maxSon.set(kotlin.math.abs(v))
                i += 2
            }
        }
    }

    val lien = LienUdp(hote, ConfigClient(compte, motDePasse, "rfdiy-sonde-kt", ParametresSon(emission = false)), ecouteur)
    lien.demarrer()
    if (!pret.await(15, TimeUnit.SECONDS) || lien.client.etat != EtatClient.PRET) {
        println("échec : état ${lien.client.etat}")
        lien.fermer()
        return
    }
    val lectures = listOf(
        CommandesCiv.FREQUENCE, CommandesCiv.MODE, CommandesCiv.ETAT_EMISSION, CommandesCiv.DATA_OFF_MOD,
        CommandesCiv.TOT, CommandesCiv.VOX, CommandesCiv.PUISSANCE, CommandesCiv.IDENTITE,
    )
    for (cmd in lectures) {
        val trame = Civ.trame(adresse, *cmd)
        println("[CI-V] -> ${trame.hexa()}")
        lien.executer { c, t -> c.envoyerCiv(trame, t) }
        Thread.sleep(250)
    }
    Thread.sleep(duree * 1000)
    lien.executer { c, _ ->
        println("[bilan] son reçu : ${octetsSon.get()} octets, crête %d".format(maxSon.get()))
        for (f in listOf(c.controle, c.civ, c.son)) {
            println("[bilan] ${f.nom} : reçus ${f.paquetsRecus}, perdus ${f.paquetsPerdus}, renvois demandés " +
                "${f.renvoisDemandes}, renvois faits ${f.renvoisFaits}, aller-retour %.1f ms".format(f.allerRetourMs))
        }
    }
    Thread.sleep(100)
    lien.fermer()
    println("fermé : ${lien.client.etat}")
}
