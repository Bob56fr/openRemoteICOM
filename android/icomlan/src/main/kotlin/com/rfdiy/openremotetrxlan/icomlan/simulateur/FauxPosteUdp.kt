// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.icomlan.simulateur

import com.rfdiy.openremotetrxlan.icomlan.Canal
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector

/**
 * Faux poste derrière de vrais sockets UDP (127.0.0.1, ports libres), pour essayer la couche
 * [com.rfdiy.openremotetrxlan.icomlan.reseau.LienUdp] sans le vrai poste.
 */
class FauxPosteUdp(comportement: ComportementFauxPoste = ComportementFauxPoste()) {
    private val selecteur = Selector.open()
    private val canaux = Canal.entries.associateWith {
        DatagramChannel.open().apply { bind(InetSocketAddress("127.0.0.1", 0)); configureBlocking(false) }
    }
    private val clients = mutableMapOf<Canal, SocketAddress>()
    private val debut = System.nanoTime()
    @Volatile private var arret = false

    val portControle get() = port(Canal.CONTROLE)

    val poste = FauxPoste(comportement, { canal, d -> envoyer(canal, d) }, portCiv = port(Canal.CIV), portSon = port(Canal.SON))

    private val fil = Thread({ boucle() }, "faux-poste-udp").apply { isDaemon = true }

    init {
        canaux.forEach { (canal, c) -> c.register(selecteur, SelectionKey.OP_READ, canal) }
        fil.start()
    }

    private fun port(canal: Canal) = (canaux.getValue(canal).localAddress as InetSocketAddress).port

    private fun envoyer(canal: Canal, d: ByteArray) {
        val dest = clients[canal] ?: return
        canaux.getValue(canal).send(ByteBuffer.wrap(d), dest)
    }

    /** Exécute [action] sur le fil du faux poste et attend son résultat (lecture d'état depuis un test). */
    fun <T> lire(action: (FauxPoste) -> T): T = synchronized(poste) { action(poste) }

    fun arreter() {
        arret = true
        selecteur.wakeup()
        fil.join(1000)
        canaux.values.forEach { it.close() }
        selecteur.close()
    }

    private fun boucle() {
        val tampon = ByteBuffer.allocate(2048)
        while (!arret) {
            selecteur.select(5)
            val t = (System.nanoTime() - debut) / 1_000_000
            synchronized(poste) {
                val it = selecteur.selectedKeys().iterator()
                while (it.hasNext()) {
                    val cle = it.next()
                    it.remove()
                    val canal = cle.attachment() as Canal
                    val c = cle.channel() as DatagramChannel
                    while (true) {
                        tampon.clear()
                        val source = c.receive(tampon) ?: break
                        clients[canal] = source
                        tampon.flip()
                        val d = ByteArray(tampon.remaining())
                        tampon.get(d)
                        poste.recevoir(canal, d, t)
                    }
                }
                poste.tic(t)
            }
        }
    }
}
