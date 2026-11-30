// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan.reseau

import com.rfdiy.openremotetrxlan.icomlan.Canal
import com.rfdiy.openremotetrxlan.icomlan.ClientIcom
import com.rfdiy.openremotetrxlan.icomlan.ConfigClient
import com.rfdiy.openremotetrxlan.icomlan.EcouteurClient
import com.rfdiy.openremotetrxlan.icomlan.EtatClient
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Couche UDP du client : trois sockets, un seul fil qui reçoit, fait les tics toutes les 5 ms et exécute
 * les commandes. Le [ClientIcom] n'est touché que par ce fil ; les autres fils passent par [executer].
 */
class LienUdp(
    private val hote: String,
    config: ConfigClient,
    ecouteur: EcouteurClient,
    private val portControle: Int = 50001,
    perteLiaisonMs: Long = ClientIcom.PERTE_LIAISON_MS,
    /** Heure en ms ; par défaut depuis la création du lien. Android : `SystemClock.elapsedRealtime`. */
    horloge: (() -> Long)? = null,
) {
    private val selecteur = Selector.open()
    private var canaux = nouveauxCanaux()

    private fun nouveauxCanaux() = Canal.entries.associateWith {
        DatagramChannel.open().apply { bind(InetSocketAddress(0)); configureBlocking(false) }
    }
    private val commandes = ConcurrentLinkedQueue<(ClientIcom, Long) -> Unit>()
    private val fini = CountDownLatch(1)
    private val tampon = ByteBuffer.allocate(2048)
    private val debut = System.nanoTime()
    @Volatile private var arret = false

    /** Anciens ports (et ports du poste) de la session abandonnée, gardés 2 min pour ses adieux. */
    private var anciens: Map<Canal, DatagramChannel> = emptyMap()
    private var anciensPortsPoste: Map<Canal, Int> = emptyMap()
    private var finAncien = 0L

    /** Essais : coupure réseau simulée (plus rien n'entre ni ne sort, comme un Wi-Fi coupé). */
    @Volatile var coupureSimulee = false

    /** Appelé sur le fil du client après chaque tic (logique et sécurité au-dessus du client). */
    @Volatile var apresTic: (ClientIcom, Long) -> Unit = { _, _ -> }

    /** Heure du fil du client, en ms. */
    private val horloge: () -> Long = horloge ?: { (System.nanoTime() - debut) / 1_000_000 }

    fun maintenant() = horloge()

    val client: ClientIcom = ClientIcom(
        config,
        { canal, d -> envoyer(canal, d) },
        ecouteur,
        { port(Canal.CIV) to port(Canal.SON) },
        perteLiaisonMs = perteLiaisonMs,
    )

    private val fil = Thread({ boucle() }, "icomlan-udp").apply { isDaemon = true }

    init {
        canaux.forEach { (canal, c) -> c.register(selecteur, SelectionKey.OP_READ, canal) }
        // Reprise de zéro : nouveaux ports (client neuf pour le poste). Appelé sur le fil du client.
        client.surRelance = {
            // Les anciens ports restent ouverts 2 min pour les adieux de l'ancienne session.
            anciens.values.forEach { runCatching { it.close() } }
            anciens = canaux.onEach { (_, c) -> c.keyFor(selecteur)?.cancel() }
            anciensPortsPoste = mapOf(Canal.CONTROLE to portControle, Canal.CIV to client.portCivPoste, Canal.SON to client.portSonPoste)
            finAncien = maintenant() + 130_000
            canaux = nouveauxCanaux()
            canaux.forEach { (canal, c) -> c.register(selecteur, SelectionKey.OP_READ, canal) }
        }
        client.sortieAdieu = { a ->
            val c = anciens[a.canal]
            val port = anciensPortsPoste[a.canal] ?: 0
            if (!coupureSimulee && c != null && port != 0) runCatching { c.send(ByteBuffer.wrap(a.donnees), InetSocketAddress(hote, port)) }
        }
    }

    fun port(canal: Canal): Int = (canaux.getValue(canal).localAddress as InetSocketAddress).port

    fun demarrer() {
        executer { c, t -> c.demarrer(t) }
        fil.start()
    }

    /** Exécute [action] sur le fil du client, au prochain tour (au plus 5 ms). */
    fun executer(action: (ClientIcom, Long) -> Unit) {
        commandes += action
        selecteur.wakeup()
    }

    /** Fermeture propre (jeton rendu), puis arrêt du fil ; attend au plus [attenteMs]. */
    fun fermer(attenteMs: Long = 2000) {
        executer { c, t -> c.fermer(t) }
        if (!fini.await(attenteMs, TimeUnit.MILLISECONDS)) arreter()
    }

    /** Arrêt immédiat, sans prévenir le poste (simule une application tuée). */
    fun arreter() {
        arret = true
        selecteur.wakeup()
        fil.join(1000)
        canaux.values.forEach { it.close() }
        selecteur.close()
    }


    private fun envoyer(canal: Canal, d: ByteArray) {
        val port = when (canal) {
            Canal.CONTROLE -> portControle
            Canal.CIV -> client.portCivPoste
            Canal.SON -> client.portSonPoste
        }
        if (port == 0 || coupureSimulee) return
        try {
            canaux.getValue(canal).send(ByteBuffer.wrap(d), InetSocketAddress(hote, port))
        } catch (_: java.io.IOException) {
            // Réseau absent : le paquet est perdu, comme en UDP ; la session le verra par le silence.
        }
    }

    private fun boucle() {
        try {
            var prochainTic = 0L
            while (!arret) {
                selecteur.select(5)
                val t = maintenant()
                val it = selecteur.selectedKeys().iterator()
                while (it.hasNext()) {
                    val cle = it.next()
                    it.remove()
                    val c = cle.channel() as DatagramChannel
                    while (true) {
                        tampon.clear()
                        c.receive(tampon) ?: break
                        tampon.flip()
                        val d = ByteArray(tampon.remaining())
                        tampon.get(d)
                        if (!coupureSimulee) client.recevoir(cle.attachment() as Canal, d, t)
                    }
                }
                while (true) {
                    val a = commandes.poll() ?: break
                    a(client, t)
                }
                if (anciens.isNotEmpty() && t >= finAncien) {
                    anciens.values.forEach { runCatching { it.close() } }
                    anciens = emptyMap()
                }
                if (t >= prochainTic) {
                    client.tic(t)
                    apresTic(client, t)
                    prochainTic = t + 5
                }
                if (client.etat == EtatClient.FERME || client.etat == EtatClient.REFUSE) break
            }
        } finally {
            fini.countDown()
            if (!arret) {
                canaux.values.forEach { runCatching { it.close() } }
                runCatching { selecteur.close() }
            }
        }
    }
}
