# Essai P0 : mesures sur l'IC-7300MK2

Lot L0. But : mesurer ce que fait le poste quand le client disparaît, pour écrire des textes honnêtes
(cahier des charges § 6.2, règle 12) et fixer les seuils (règle 7). Ce n'est pas un GO / NO-GO.

## Conditions

- Poste : IC-7300MK2, 192.168.1.84, **sur charge fictive**, puissance minimale.
- Client : **RS-BA1** (installé sur tour radio, licence de l'utilisateur) ; wfview en second client pour
  comparer si besoin.
- Mesure : œil sur le poste (voyant TX) + lecture de Po ; chronomètre ; capture `tshark` en parallèle
  (horodatage précis du dernier paquet du client).
- **Un seul logiciel à la fois sur le poste** : vérifier avant que openRemoteTRX (minix-bzh, USB) n'émet
  pas et prévenir l'utilisateur.
- Jamais pendant une émission de la station du FTDX10.
- Réglages notés avant l'essai, remis après : DATA OFF MOD, DATA MOD, TOT, VOX, niveau LAN.

## Tableau des résultats

| # | Cas | Mesure | Résultat | Date |
|---|---|---|---|---|
| 1 | Câble réseau du poste débranché pendant une émission | délai (s) | Non fait : même situation que le cas 2 pour le poste (plus rien ne lui arrive) | 2026-11-30 |
| 2 | Client tué (`taskkill /F`) pendant une émission | délai (s) | | |
| 3 | Client gelé pendant une émission | délai (s) | Non fait : même situation que le cas 2 pour le poste | 2026-11-30 |
| 4 | TOT du poste à 3 min | coupure à 180 s ? | **Oui** (vu au cas 2) ; `1A 05 00 32` lu `01` | 2026-11-30 |
| 5 | Reconnexion après 1 à 3 | session acceptée ? délai ? | Après RS-BA1 tué : nouvelle session acceptée 11 min plus tard (pas essayé plus tôt). Après la sonde plantée : flux refusés plus de 10 min | 2026-11-30 |
| 6 | Seconde connexion pendant une session | refusée / prise de contrôle | | |
| 7 | Codecs et fréquences ; VPN en 4G | débit, qualité, trous de réception | | |
| 8 | Allumage depuis la veille par le réseau | possible ? | **Oui** : `18 00` éteint le poste, `18 01` le rallume par le réseau (vu par l'utilisateur) | 2026-11-30 |
| 9 | Ce qui passe en clair (capture) | compte, mot de passe, son, commandes | | |
| 10 | USB (openRemoteTRX) et LAN en même temps | qui commande le PTT ? | | |
| 11 | Réglage de menu `1A 05` par le LAN | pris tout de suite ? gardé après extinction ? | Pris tout de suite (`FB`, relu) : DATA OFF MOD remis à MIC + ACC par la sonde ; tenue après extinction non vérifiée | 2026-11-30 |
| 12 | DATA OFF MOD : valeurs possibles ; phonie USB/LSB/AM/FM par le LAN ; micro de façade | | | |
| 13 | RS-BA1 change-t-il DATA OFF MOD (ou autre) à la connexion, et le remet-il ? | | **Oui** : LAN à la connexion, réécrit toutes les 15 s, valeur d'origine (MIC + ACC) remise à la déconnexion ; coupe aussi le VOX | 2026-11-30 |

## Déjà vu

- 2026-11-30 : le poste répond sur 192.168.1.84:50001 à « es-tu là ? » par « je suis là » (identifiant
  de session du poste renvoyé). Aucune connexion ouverte.
- 2026-11-30, sonde `outils/sonde_l0.py` (réception seule, compte de test) : identification, jeton,
  capacités, ouverture des flux CI-V (50002) et son (50003) réussies.
- Cas 6, en partie : le poste a accepté la sonde pendant que RS-BA1 tenait déjà le flux contrôle.
- Cas 2, en réception : sonde tuée sans déconnexion → le poste envoie encore son et CI-V vers elle
  pendant 80 à 90 s, reste muet aux nouveaux clients pendant ce temps, puis refuse encore les flux
  (erreur `ff ff ff fd`) plus de 10 minutes après. **À refaire en émission sur charge fictive : le poste
  reste-t-il en émission pendant ces 80 à 90 s ?**
- Capture RS-BA1 : deux courtes émissions (0,2 à 0,3 s) dues à `1C 01 02`, accord de la boîte d'accord
  lancé depuis RS-BA1. Poste sur charge fictive (confirmé par l'utilisateur).

## Essai d'émission du lot L2 (2026-11-30, charge fictive)

Outil `logic/outil/EssaiEmission.kt` (code de sécurité de l'application), poste en USB sur 7,0746 MHz,
10 W, son d'émission = silence. Capture `l2-essai-emission` (hors dépôt).

| Étape | Résultat |
|---|---|
| Connexion | PTT à 0 en premier ; écart vu : DATA OFF MOD = 4 (MIC + ACC) au lieu de LAN |
| Correction | DATA OFF MOD passé à LAN, relu ; plus d'écart |
| Appui PTT | émission relue en 2 s au plus |
| Second appui (bascule) | réception relue en 1,5 s au plus ; retour BASCULE |
| Micro coupé en émission | **réception relue 569 ms après** (chien de garde 500 ms) ; retour SON_ARRETE |
| Fin | STOP, DATA OFF MOD remis à 4 et relu, fermeture propre |

Même essai en **FM sur 28,5 MHz, puissance au maximum** (255 = 100 W), capture `l2-essai-fm` :
puissance écrite à 63 (25 W) à 7,000 s, relue 63 à 7,007 s, **PTT à 1 seulement à 7,012 s** ; émission à
25 W ; bascule correcte ; micro coupé → réception relue **508 ms** après ; DATA OFF MOD remis à 4. Le poste
reste à 25 W après l'essai (la puissance d'origine n'est pas remise, voulu).

## Coupures réseau du client (2026-12-01, réception seule, outil `icomlan/outil/EssaiCoupure.kt`)

Constat de l'utilisateur au lot L4 : Wi-Fi du téléphone coupé pendant une émission → si la coupure dépasse ~10 s,
plus moyen de repasser en réception depuis l'application (seul TRANSMIT en façade ou le TOT coupent).

| Cas | Résultat |
|---|---|
| A : coupure 12 s, même session | le CI-V répond dès le retour du réseau |
| A2 : coupure 25 s, même session | **le poste a gardé la session** : CI-V immédiat |
| D : ancienne session fermée proprement (jeton rendu), client neuf | CI-V en 0,9 s |
| C : ancienne session abandonnée, client neuf | flux refusés, CI-V après **66 s** |
| B : version 0.4.0 (reprise après 10 s par le même client) | **aucun CI-V en 3 min** (le bug) |

Corrections (0.4.1) : session gardée 60 s ; au-delà, jeton rendu puis reprise sous une nouvelle identité
(nouvel identifiant, nouveaux ports) ; demande des flux renouvelée toutes les 5 s. Faux poste mis à jour
(abandon à 30 s, réservation de 66 s levée par le jeton rendu).

Vérification sur le poste après correction (2026-12-01) : cas B (reprise après perte de liaison) → **CI-V récupéré
en 66,4 s** (13 refus, redemande toutes les 5 s), au lieu de jamais ; A, A2, C, D inchangés.

### Reprise après coupure, version 0.4.2 (2026-12-01, réception seule, `EssaiCivReprise`)

Constats intermédiaires : après une reprise, le poste accordait les flux mais ignorait le CI-V 5,5 s (capture
`l4-civ-reprise`), puis 41 s quand seuls les adieux du flux de contrôle étaient renvoyés : il garde l'ancien flux
CI-V vers l'ancien port. Correction : adieux COMPLETS de l'ancienne session (fermeture du CI-V, jeton rendu, au revoir
sur les trois flux, depuis et vers les anciens ports), renvoyés au retour du réseau (signalé par Android) puis toutes
les 5 s ; vie de la liaison jugée sur les DONNÉES (CI-V, son), pas sur les pings.

| Coupure | CI-V après le retour du réseau |
|---|---|
| 40 s | 0,3 s (même session reprise) |
| 70 s | 0,5 s (session neuve, réservation levée par les adieux) |
