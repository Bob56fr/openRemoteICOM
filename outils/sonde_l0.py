# SPDX-License-Identifier: AGPL-3.0-or-later
# Copyright (C) 2026 RF-DIY.COM
"""Sonde du lot L0 : connexion au poste Icom par le réseau, en RÉCEPTION SEULE.

Écrite à partir de docs/protocole-icom-lan.md. Ne demande pas l'émission du son (txenable = 0),
n'envoie que des commandes CI-V de LECTURE. Sert à vérifier la description du protocole.

Usage (compte et mot de passe lus sur l'entrée standard, deux lignes, jamais en argument) :
    python sonde_l0.py 192.168.1.84 [--duree 8] [--wav sortie.wav] [--attente 0]
"""
import argparse
import os
import select
import socket
import struct
import sys
import time
import wave

# Table de masquage du compte et du mot de passe : donnée du protocole, reprise de kappanhang.
# kappanhang : MIT License, Copyright (c) 2020 Norbert Varga HA2NON, Akos Marton ES1AKOS.
# Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
# associated documentation files, to deal in the Software without restriction, subject to the
# inclusion of the above copyright notice and this permission notice.
_TABLE = bytes([
    0x47, 0x5d, 0x4c, 0x42, 0x66, 0x20, 0x23, 0x46, 0x4e, 0x57, 0x45, 0x3d, 0x67, 0x76, 0x60, 0x41,
    0x62, 0x39, 0x59, 0x2d, 0x68, 0x7e, 0x7c, 0x65, 0x7d, 0x49, 0x29, 0x72, 0x73, 0x78, 0x21, 0x6e,
    0x5a, 0x5e, 0x4a, 0x3e, 0x71, 0x2c, 0x2a, 0x54, 0x3c, 0x3a, 0x63, 0x4f, 0x43, 0x75, 0x27, 0x79,
    0x5b, 0x35, 0x70, 0x48, 0x6b, 0x56, 0x6f, 0x34, 0x32, 0x6c, 0x30, 0x61, 0x6d, 0x7b, 0x2f, 0x4b,
    0x64, 0x38, 0x2b, 0x2e, 0x50, 0x40, 0x3f, 0x55, 0x33, 0x37, 0x25, 0x77, 0x24, 0x26, 0x74, 0x6a,
    0x28, 0x53, 0x4d, 0x69, 0x22, 0x5c, 0x44, 0x31, 0x36, 0x58, 0x3b, 0x7a, 0x51, 0x5f, 0x52,
])  # index = code - 32, pour les codes 32 à 126


def masquer(texte: str) -> bytes:
    sortie = bytearray(16)
    for i, c in enumerate(texte.encode("ascii")[:16]):
        p = c + i
        if p > 126:
            p = 32 + p % 127
        sortie[i] = _TABLE[p - 32]
    return bytes(sortie)


def hexa(b: bytes) -> str:
    return " ".join(f"{x:02x}" for x in b)


class Flux:
    """Un flux UDP : session, séquences, pings, inactifs, renvois."""

    def __init__(self, nom, hote, port, sid_local):
        self.nom = nom
        self.dest = (hote, port)
        self.sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.sock.bind(("", 0))
        self.port_local = self.sock.getsockname()[1]
        self.sid = sid_local
        self.sid_poste = 0
        self.seq = 1            # séquence des paquets suivis
        self.seq_ping = 1       # séquence propre aux pings
        self.historique = {}    # seq -> paquet, pour les renvois
        self.dernier_suivi = 0.0
        self.dernier_ping = 0.0
        self.recus = 0
        self.renvois_demandes = 0
        self.pings_poste = 0
        self.reponses_ping = 0
        self.rtt = []
        self._ping_envoye = {}

    def en_tete(self, longueur, typ, seq):
        return struct.pack("<IHH", longueur, typ, seq) + struct.pack(">II", self.sid, self.sid_poste)

    def envoyer(self, d):
        self.sock.sendto(d, self.dest)

    def controle(self, typ, seq=0):
        self.envoyer(self.en_tete(0x10, typ, seq))

    def suivi(self, d: bytearray):
        """Envoie un paquet suivi : pose la séquence, garde une copie pour un renvoi."""
        struct.pack_into("<H", d, 6, self.seq)
        self.historique[self.seq] = bytes(d)
        if len(self.historique) > 500:
            self.historique.pop(min(self.historique))
        self.seq = (self.seq + 1) & 0xFFFF
        self.envoyer(bytes(d))
        self.dernier_suivi = time.monotonic()

    def inactif(self):
        self.suivi(bytearray(self.en_tete(0x10, 0x00, 0)))

    def ping(self):
        valeur = struct.pack("<I", int(time.monotonic() * 1000) & 0xFFFFFFFF)
        self._ping_envoye[self.seq_ping] = time.monotonic()
        self.envoyer(self.en_tete(0x15, 0x07, self.seq_ping) + b"\x00" + valeur)
        self.seq_ping = (self.seq_ping + 1) & 0xFFFF
        self.dernier_ping = time.monotonic()

    def ouvrir(self, delai=3.0):
        """« es-tu là ? » → « je suis là » → « es-tu prêt ? » → « je suis prêt »."""
        fin = time.monotonic() + delai
        prochain = 0.0
        while time.monotonic() < fin:
            if time.monotonic() >= prochain:
                self.controle(0x03)
                prochain = time.monotonic() + 0.5
            r = self.lire(0.1)
            if r and len(r) == 0x10 and struct.unpack_from("<H", r, 4)[0] == 0x04:
                self.sid_poste = struct.unpack_from(">I", r, 8)[0]
                break
        else:
            raise RuntimeError(f"{self.nom} : pas de « je suis là »")
        self.controle(0x06, 1)
        fin = time.monotonic() + delai
        while time.monotonic() < fin:
            r = self.lire(0.1)
            if r and len(r) == 0x10 and struct.unpack_from("<H", r, 4)[0] == 0x06:
                print(f"[{self.nom}] ouvert : poste {self.sid_poste:08x}, port local {self.port_local}")
                return
        raise RuntimeError(f"{self.nom} : pas de « je suis prêt »")

    def lire(self, attente):
        prets, _, _ = select.select([self.sock], [], [], attente)
        if not prets:
            return None
        r, _ = self.sock.recvfrom(2048)
        return self.transport(r)

    def transport(self, r):
        """Traite ce qui est commun aux flux. Renvoie le paquet s'il reste à traiter, sinon None."""
        self.recus += 1
        if len(r) < 0x10:
            return None
        typ = struct.unpack_from("<H", r, 4)[0]
        seq = struct.unpack_from("<H", r, 6)[0]
        if len(r) == 0x15 and typ == 0x07:
            if r[0x10] == 0x00:      # ping du poste : répondre
                self.pings_poste += 1
                self.envoyer(self.en_tete(0x15, 0x07, seq) + b"\x01" + r[0x11:0x15])
            else:                    # réponse à notre ping
                self.reponses_ping += 1
                t = self._ping_envoye.pop(seq, None)
                if t is not None:
                    self.rtt.append((time.monotonic() - t) * 1000)
            return None
        if len(r) == 0x10 and typ == 0x01:
            self.renvoyer(seq, seq)
            return None
        if len(r) >= 0x18 and typ == 0x01 and (len(r) - 0x10) % 4 == 0:
            for i in range(0x10, len(r), 4):
                a, b = struct.unpack_from("<HH", r, i)
                self.renvoyer(a, b)
            return None
        return r

    def renvoyer(self, a, b):
        self.renvois_demandes += 1
        s = a
        for _ in range(64):
            d = self.historique.get(s)
            if d is None:
                d = self.en_tete(0x10, 0x00, s)
            self.envoyer(d)
            self.envoyer(d)
            if s == b:
                break
            s = (s + 1) & 0xFFFF

    def entretien(self, inactifs=True):
        t = time.monotonic()
        if t - self.dernier_ping >= 0.5:
            self.ping()
        if inactifs and t - self.dernier_suivi >= 0.1:
            self.inactif()

    def fermer(self):
        for _ in range(2):
            self.controle(0x05)
        self.sock.close()


class Session:
    def __init__(self, hote, compte, mdp):
        self.hote = hote
        self.compte = compte
        self.mdp = mdp
        sid = struct.unpack(">I", os.urandom(4))[0]
        self.ctl = Flux("contrôle", hote, 50001, sid)
        self.civ = None
        self.son = None
        self.interne = 1
        self.demande_jeton = os.urandom(2)
        self.jeton = b"\x00" * 6
        self.capacites = None
        self.nom_poste = b""
        self.guid = b"\x00" * 16
        self.journal = []

    def paquet_session(self, longueur, nature):
        d = bytearray(longueur)
        d[0:16] = self.ctl.en_tete(longueur, 0x00, 0)
        struct.pack_into(">I", d, 0x10, longueur - 0x10)
        d[0x14] = 0x01
        d[0x15] = nature
        struct.pack_into(">H", d, 0x16, self.interne)
        self.interne += 1
        return d

    def identification(self):
        d = self.paquet_session(0x80, 0x00)
        d[0x1A:0x1C] = self.demande_jeton
        d[0x40:0x50] = masquer(self.compte)
        d[0x50:0x60] = masquer(self.mdp)
        d[0x60:0x60 + 12] = b"rfdiy-sonde\x00"
        self.ctl.suivi(d)

    def jeton_demande(self, nature):
        d = self.paquet_session(0x40, nature)
        d[0x1A:0x20] = self.jeton
        self.ctl.suivi(d)

    def demande_flux(self, port_civ, port_son, frequence):
        d = self.paquet_session(0x90, 0x03)
        d[0x1A:0x20] = self.jeton
        d[0x20:0x30] = self.guid
        d[0x40:0x60] = self.nom_poste.ljust(32, b"\x00")[:32]
        d[0x60:0x70] = masquer(self.compte)
        d[0x70] = 1          # réception du son : oui
        d[0x71] = 0          # émission du son : NON
        d[0x72] = 0x04       # PCM 16 bits mono
        d[0x73] = 0x00
        struct.pack_into(">I", d, 0x74, frequence)
        struct.pack_into(">I", d, 0x78, 0)
        struct.pack_into(">I", d, 0x7C, port_civ)
        struct.pack_into(">I", d, 0x80, port_son)
        struct.pack_into(">I", d, 0x84, 150)
        d[0x88] = 0x01
        self.ctl.suivi(d)

    def noter(self, titre, r):
        self.journal.append((titre, r))
        print(f"[contrôle] {titre} ({len(r)} octets)")
        for i in range(0, len(r), 16):
            print(f"    {i:04x}  {hexa(r[i:i + 16])}")


def civ_trame(cmd: bytes) -> bytes:
    return b"\xfe\xfe\xb6\xe0" + cmd + b"\xfd"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("hote")
    ap.add_argument("--duree", type=float, default=8.0)
    ap.add_argument("--wav", default="")
    ap.add_argument("--attente", type=float, default=0.0)
    ap.add_argument("--frequence", type=int, default=16000)
    ap.add_argument("--data-off-mod", type=int, choices=range(0, 6), default=None,
                    help="SEULE écriture permise : DATA OFF MOD (0 MIC, 1 USB, 2 ACC, 3 MIC+USB, 4 MIC+ACC, 5 LAN)")
    a = ap.parse_args()
    compte = sys.stdin.readline().strip()
    mdp = sys.stdin.readline().strip()
    if a.attente:
        time.sleep(a.attente)

    s = Session(a.hote, compte, mdp)
    ctl = s.ctl
    ctl.ouvrir()
    s.identification()

    etat = "identification"
    port_civ = port_son = 0
    fin = time.monotonic() + 10
    while time.monotonic() < fin and etat != "flux":
        ctl.entretien()
        r = ctl.lire(0.05)
        if r is None:
            continue
        n = len(r)
        if n == 0x60:
            s.noter("réponse à l'identification", r)
            if r[0x30:0x34] == b"\xff\xff\xff\xfe":
                print("ÉCHEC : compte ou mot de passe refusé")
                return 2
            if r[0x1A:0x1C] != s.demande_jeton:
                print("réponse d'identification d'une autre demande, ignorée")
                continue
            s.jeton = r[0x1A:0x20]
            print("connexion :", r[0x40:0x50].split(b"\x00")[0].decode(errors="replace"))
            s.jeton_demande(0x02)
            s.jeton_demande(0x05)
        elif n == 0x40:
            s.noter(f"jeton, nature {r[0x15]:02x}, réponse {hexa(r[0x30:0x34])}", r)
        elif n == 0xA8:
            s.noter("capacités", r)
            b = r[0x42:0x42 + 0x66]
            s.guid = b[0x00:0x10]
            s.nom_poste = b[0x10:0x30].split(b"\x00")[0]
            print("  poste :", s.nom_poste.decode(errors="replace"),
                  "| son :", b[0x30:0x50].split(b"\x00")[0].decode(errors="replace"),
                  f"| CI-V : {b[0x52]:02x}",
                  f"| masques ré/ém : {hexa(b[0x53:0x55])} / {hexa(b[0x55:0x57])}",
                  f"| vitesse : {struct.unpack_from('>I', b, 0x5A)[0]}")
        elif n == 0x90:
            s.noter("occupation du poste", r)
            occupe = struct.unpack_from(">I", r, 0x60)[0]
            qui = r[0x64:0x74].split(b"\x00")[0].decode(errors="replace")
            ip = socket.inet_ntoa(r[0x84:0x88])
            print(f"  occupé : {occupe} par « {qui} » ({ip})")
            if etat == "identification":
                if occupe and qui and ip != "0.0.0.0" and qui != "rfdiy-sonde":
                    print("poste utilisé par un autre ordinateur : arrêt")
                    break
                s.civ = Flux("CI-V", a.hote, 0, ctl.sid)
                s.son = Flux("son", a.hote, 0, ctl.sid)
                s.demande_flux(s.civ.port_local, s.son.port_local, a.frequence)
                etat = "demande"
        elif n == 0x50:
            s.noter("état", r)
            port_civ = struct.unpack_from(">H", r, 0x42)[0]
            port_son = struct.unpack_from(">H", r, 0x46)[0]
            print(f"  erreur {hexa(r[0x30:0x34])}, déconnecté {r[0x40]}, ports CI-V {port_civ}, son {port_son}")
            if port_civ and port_son and r[0x30:0x34] == b"\x00\x00\x00\x00":
                etat = "flux"
        elif n == 0x10:
            pass  # inactifs du poste
        else:
            print(f"[contrôle] autre paquet {n} octets type {struct.unpack_from('<H', r, 4)[0]:02x}")

    if etat != "flux":
        print("flux non ouverts, état :", etat)
        fermer(s)
        return 1

    try:
        return flux(s, a, port_civ, port_son)
    finally:
        fermer(s)


def flux(s, a, port_civ, port_son):
    ctl = s.ctl
    s.civ.dest = (a.hote, port_civ)
    s.son.dest = (a.hote, port_son)
    s.civ.ouvrir()
    s.son.ouvrir()
    civ_seq = 0
    ouverture = bytearray(0x16)
    ouverture[0:16] = s.civ.en_tete(0x16, 0, 0)
    ouverture[0x10] = 0xC0
    ouverture[0x11] = 0x01
    struct.pack_into(">H", ouverture, 0x13, civ_seq)
    ouverture[0x15] = 0x05
    s.civ.suivi(ouverture)
    civ_seq += 1

    lectures = [
        ("fréquence", b"\x03"), ("mode", b"\x04"), ("état d'émission", b"\x1c\x00"),
        ("mode DATA", b"\x1a\x06"), ("DATA OFF MOD", b"\x1a\x05\x00\x84"),
        ("DATA MOD", b"\x1a\x05\x00\x85"), ("niveau LAN", b"\x1a\x05\x00\x83"),
        ("CI-V transceive", b"\x1a\x05\x00\x89"), ("menu 00 32 (TOT ?)", b"\x1a\x05\x00\x32"),
        ("VOX", b"\x16\x46"), ("identité", b"\x19\x00"),
    ]
    a_envoyer = list(lectures)
    if a.data_off_mod is not None:
        a_envoyer = [(f"ÉCRITURE DATA OFF MOD = {a.data_off_mod}", b"\x1a\x05\x00\x84" + bytes([a.data_off_mod])),
                     ("relecture DATA OFF MOD", b"\x1a\x05\x00\x84")]
    prochain_civ = time.monotonic() + 0.3
    son_octets = bytearray()
    son_paquets = 0
    tailles = {}
    entete10 = {}
    seq_son = []
    debut = time.monotonic()
    while time.monotonic() - debut < a.duree:
        ctl.entretien()
        s.civ.entretien()
        s.son.entretien(inactifs=False)
        if a_envoyer and time.monotonic() >= prochain_civ:
            nom, cmd = a_envoyer.pop(0)
            t = civ_trame(cmd)
            d = bytearray(s.civ.en_tete(0x15 + len(t), 0, 0) + bytes(5) + t)
            d[0x10] = 0xC1
            struct.pack_into("<H", d, 0x11, len(t))
            struct.pack_into(">H", d, 0x13, civ_seq)
            civ_seq += 1
            s.civ.suivi(d)
            print(f"[CI-V] -> {nom} : {hexa(t)}")
            prochain_civ = time.monotonic() + 0.25
        for f in (ctl, s.civ, s.son):
            r = f.lire(0)
            while r is not None or f is not None:
                if r is None:
                    break
                if f is ctl:
                    if len(r) in (0x40, 0x50, 0x90):
                        s.noter("en marche", r)
                elif f is s.civ:
                    if len(r) > 0x15 and r[0x10] == 0xC1:
                        print(f"[CI-V] <- {hexa(r[0x15:])}")
                elif f is s.son:
                    if len(r) > 0x18 and struct.unpack_from("<H", r, 4)[0] == 0:
                        n = struct.unpack_from(">H", r, 0x16)[0]
                        son_paquets += 1
                        tailles[n] = tailles.get(n, 0) + 1
                        entete10[hexa(r[0x10:0x12])] = entete10.get(hexa(r[0x10:0x12]), 0) + 1
                        seq_son.append(struct.unpack_from(">H", r, 0x12)[0])
                        son_octets += r[0x18:0x18 + n]
                r = f.lire(0)
        time.sleep(0.005)

    duree = time.monotonic() - debut
    print(f"\n[son] {son_paquets} paquets en {duree:.1f} s, tailles {tailles}, champ 0x10 {entete10}")
    if seq_son:
        trous = sum(1 for x, y in zip(seq_son, seq_son[1:]) if (y - x) & 0xFFFF != 1)
        print(f"[son] séquences {seq_son[0]} → {seq_son[-1]}, discontinuités {trous}")
    if son_octets:
        ech = len(son_octets) // 2
        print(f"[son] {len(son_octets)} octets = {ech / a.frequence:.2f} s à {a.frequence} Hz, 16 bits mono")
        le = struct.unpack(f"<{ech}h", son_octets[:ech * 2])
        be = struct.unpack(f">{ech}h", son_octets[:ech * 2])

        def rms(v):
            return (sum(x * x for x in v) / len(v)) ** 0.5

        def lissage(v):  # écart moyen entre échantillons voisins / RMS : faible = signal, ~1.4 = bruit
            return (sum(abs(x - y) for x, y in zip(v, v[1:])) / (len(v) - 1)) / (rms(v) or 1)

        print(f"[son] petit-boutiste : RMS {rms(le):.0f}, rugosité {lissage(le):.2f}")
        print(f"[son] gros-boutiste  : RMS {rms(be):.0f}, rugosité {lissage(be):.2f}")
        if a.wav:
            with wave.open(a.wav, "wb") as w:
                w.setnchannels(1)
                w.setsampwidth(2)
                w.setframerate(a.frequence)
                w.writeframes(bytes(son_octets[:ech * 2]))
            print("[son] écrit :", a.wav)
    for f in (ctl, s.civ, s.son):
        moy = sum(f.rtt) / len(f.rtt) if f.rtt else 0
        print(f"[{f.nom}] reçus {f.recus}, pings du poste {f.pings_poste}, réponses à nos pings "
              f"{f.reponses_ping} (aller-retour moyen {moy:.1f} ms), renvois demandés {f.renvois_demandes}")

    # Fermeture du CI-V
    d = bytearray(0x16)
    d[0:16] = s.civ.en_tete(0x16, 0, 0)
    d[0x10] = 0xC0
    d[0x11] = 0x01
    struct.pack_into(">H", d, 0x13, civ_seq)
    d[0x15] = 0x00
    s.civ.suivi(d)
    return 0


def fermer(s):
    s.jeton_demande(0x01)
    fin = time.monotonic() + 0.6
    while time.monotonic() < fin:
        for f in (s.ctl, s.civ, s.son):
            if f is not None:
                r = f.lire(0.01)
                if f is s.ctl and r is not None and len(r) in (0x40, 0x50):
                    s.noter("fermeture", r)
    for f in (s.civ, s.son, s.ctl):
        if f is not None:
            f.fermer()
    print("fermé")


if __name__ == "__main__":
    sys.exit(main())
