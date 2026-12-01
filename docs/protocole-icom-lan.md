# Protocole réseau Icom (RS-BA1) : description

Version 0.2 du 2026-11-30, lot L0. Rédigé avec nos propres mots, à partir de la **lecture** de wfview
(v3.0-beta5, GPLv3) et de kappanhang (MIT), puis vérifié sur l'IC-7300MK2 de l'utilisateur. Le code
d'openRemoteTRXlan est écrit **à partir de ce document**, jamais en traduisant ces logiciels.

Légende de l'état de chaque point :
- **[vu]** : vérifié sur le vrai poste (IC-7300MK2, 192.168.1.84) ;
- **[sources]** : wfview et kappanhang concordent ;
- **[à vérifier]** : sources divergentes ou incomplètes ; une capture tranchera.

---

## 1. Vue d'ensemble

Trois flux UDP, un par port du poste. Chaque flux a sa propre session (identifiants, numéros de séquence,
maintien) :

| Port poste | Flux | Rôle |
|---|---|---|
| 50001 | contrôle | découverte, identification, jeton, ouverture des deux autres flux, état du poste |
| 50002 (annoncé par le poste) | CI-V | trames CI-V dans les deux sens |
| 50003 (annoncé par le poste) | son | son reçu (poste → client) et son émis (client → poste) |

Le port 50001 est réglé dans le poste ; les ports CI-V et son sont **annoncés par le poste** dans le
paquet d'état (§ 5.6). Ne pas les supposer. [vu pour 50001, sources pour le reste]

**Aucun chiffrement.** Commandes et son passent en clair ; le compte et le mot de passe sont seulement
masqués par une table de substitution connue (§ 6). Quiconque voit le trafic peut retrouver le mot de passe.

## 2. Conventions

- Champs de l'en-tête commun (longueur, type, séquence) : **petit-boutiste** (octet faible d'abord).
- Identifiants de session : 4 octets, écrits tels quels (**gros-boutiste** dans les deux sources).
- Champs « internes » des paquets de session (taille utile, ports, fréquences d'échantillonnage,
  numéros de séquence CI-V et son) : **gros-boutiste**.
- Le **type de paquet se reconnaît surtout à sa longueur** (premier champ), puis au champ type.
- Toutes les positions sont en hexadécimal depuis le début du datagramme.

## 3. En-tête commun (16 octets, sur tous les paquets)

| Pos. | Taille | Champ |
|---|---|---|
| 0x00 | 4 | longueur totale du datagramme (petit-boutiste) |
| 0x04 | 2 | type (petit-boutiste) |
| 0x06 | 2 | numéro de séquence (petit-boutiste) |
| 0x08 | 4 | identifiant de session de l'**émetteur** |
| 0x0C | 4 | identifiant de session du **destinataire** (0 tant qu'il est inconnu) |

**Identifiant de session du client** : 32 bits choisis par le client, constants pendant la session.
kappanhang le fabrique avec les deux derniers octets de l'adresse IP locale et le port local ; toute
valeur unique convient. [sources ; vu : le poste renvoie notre identifiant tel quel en 0x0C]

## 4. Paquets de transport (communs aux trois flux)

### 4.1 Contrôle (16 octets)

En-tête seul ; le **type** dit ce que c'est :

| Type | Sens | Signification |
|---|---|---|
| 0x00 | les deux | inactif (« je suis toujours là »), compté dans les séquences |
| 0x01 | les deux | demande de renvoi d'**un** paquet : le numéro voulu est dans le champ séquence |
| 0x03 | client → poste | « es-tu là ? » (séquence 0, destinataire 0) |
| 0x04 | poste → client | « je suis là » : l'identifiant du poste est en 0x08 |
| 0x05 | les deux | déconnexion du flux |
| 0x06 | les deux | « es-tu prêt ? » / « je suis prêt » (séquence 1) |

[vu le 2026-11-30 : `10 00 00 00 03 00 00 00 12 34 56 78 00 00 00 00` → réponse
`10 00 00 00 04 00 00 00 d6 62 eb ab 12 34 56 78`]

### 4.2 Ping (21 octets, type 0x07)

| Pos. | Taille | Champ |
|---|---|---|
| 0x10 | 1 | 0x00 = demande, 0x01 = réponse |
| 0x11 | 4 | valeur opaque, **recopiée** telle quelle dans la réponse |

- Le poste envoie des pings ; le client **doit répondre** à chacun (même séquence, même valeur, 0x01).
- Le client envoie ses propres pings et mesure le temps aller-retour avec les réponses. Les pings ont
  **leur propre compteur de séquence**, distinct de celui des autres paquets.
- Cadence : wfview 500 ms, kappanhang 3 s. Le premier octet du paquet est parfois 0x00 au lieu de 0x15
  dans les envois du poste : reconnaître le ping par sa longueur (21) et son type, pas par ce premier octet.
  [sources]

### 4.3 Demande de renvoi groupée (longueur 0x18 et plus, type 0x01)

Après l'en-tête : une suite de paires (premier, dernier) de numéros de séquence, 2 octets
petit-boutistes chacun. Le destinataire renvoie chaque paquet demandé. [sources]

### 4.4 Séquences et renvois

- Chaque paquet « suivi » (inactif 0x00, paquets de session, CI-V, son) reçoit le numéro de séquence
  suivant du flux, en commençant à 1 (le ping a son compteur à part).
- L'émetteur **garde un historique** de ses paquets suivis pour répondre aux demandes de renvoi :
  kappanhang 300 ms, wfview jusqu'à 500 paquets ou 10 s. Si le paquet demandé n'est plus dans
  l'historique, on envoie un **inactif portant le numéro demandé**, pour combler le trou.
- Le récepteur détecte les trous et demande un renvoi (wfview vérifie toutes les 100 ms ; au-delà
  d'environ 50 manquants, il abandonne : réseau en mauvais état).
- Les deux sources envoient chaque demande de renvoi et chaque renvoi **deux fois**.
- Quand rien d'autre ne part, un inactif suivi part toutes les 100 ms (kappanhang ralentit à 1 s
  après 1 s sans trafic). Le flux son ne l'utilise pas : il a son propre débit.

### 4.5 Ouverture d'un flux (même séquence pour les trois)

1. Client : « es-tu là ? » (0x03), répété toutes les 500 ms jusqu'à la réponse.
2. Poste : « je suis là » (0x04) → le client retient l'identifiant du poste.
3. Client : « es-tu prêt ? » (0x06, séquence 1).
4. Poste : « je suis prêt » (0x06).
5. Début des pings et des inactifs ; sur le flux contrôle, envoi de l'identification (§ 5).

### 4.6 Fermeture d'un flux

Contrôle type 0x05, envoyé plusieurs fois (wfview : 3 fois à 250 ms). Avant, rester à l'écoute environ
500 ms à 1 s pour répondre aux dernières demandes de renvoi du poste. [sources]

## 5. Flux contrôle (port 50001) : session

### 5.1 Champs communs aux paquets de session

Tous les paquets de session reprennent l'en-tête commun, puis :

| Pos. | Taille | Champ |
|---|---|---|
| 0x10 | 4 | taille utile = longueur − 0x10 (gros-boutiste) |
| 0x14 | 1 | 0x01 = demande, 0x02 = réponse |
| 0x15 | 1 | nature de la demande (voir chaque paquet) |
| 0x16 | 2 | séquence interne de session, +1 à chaque demande (gros-boutiste) [vu] |
| 0x1A | 2 | identifiant de demande de jeton, tiré au hasard par le client |
| 0x1C | 4 | jeton donné par le poste à l'identification |

### 5.2 Identification (client → poste, 0x80 octets)

| Pos. | Taille | Champ |
|---|---|---|
| 0x10 | 4 | 0x00000070 |
| 0x14 | 1 | 0x01 |
| 0x15 | 1 | 0x00 |
| 0x1A | 2 | identifiant de demande de jeton (hasard) |
| 0x40 | 16 | **compte**, masqué (§ 6) |
| 0x50 | 16 | **mot de passe**, masqué (§ 6) |
| 0x60 | 16 | nom de l'ordinateur client, **en clair** (RS-BA1 met le nom du PC ; kappanhang « icom-pc ») |

### 5.3 Réponse à l'identification (poste → client, 0x60 octets)

| Pos. | Taille | Champ |
|---|---|---|
| 0x1A | 2 | doit être égal à notre identifiant de demande de jeton |
| 0x1C | 4 | **jeton** à reprendre dans toute la suite |
| 0x30 | 4 | erreur : `ff ff ff fe` = **compte ou mot de passe faux** ; 0 = correct |
| 0x40 | 16 | type de liaison en clair (« FTTH », « WFVIEW » pour un serveur wfview, …) |

### 5.4 Jeton (0x40 octets, dans les deux sens)

Nature de la demande en 0x15 :
- **0x02** : confirmation du jeton, juste après l'identification ;
- **0x05** : renouvellement, **toutes les 60 s** ;
- **0x01** : restitution du jeton, à la déconnexion (sinon le poste peut rester « occupé » plusieurs
  minutes ; wfview l'a constaté sur l'IC-7851).

Réponse du poste (0x14 = 0x02, 0x15 = 0x05) : champ 0x30 à 0 = accepté ; `ff ff ff ff` = refusé, il faut
se réidentifier. [sources]

### 5.5 Capacités (poste → client, 0xA8 octets pour un poste)

Le poste décrit ce qu'il offre : 0x42 octets d'en-tête (nombre de postes en 0x40), puis 0x66 octets par
poste :

| Pos. dans le bloc | Taille | Champ |
|---|---|---|
| 0x00 | 16 | identifiant unique du poste (à recopier dans la demande de flux) |
| 0x10 | 32 | nom du poste en clair (« IC-7300MK2 » attendu) |
| 0x30 | 32 | nom du périphérique son (« ICOM_VAUDIO ») |
| 0x52 | 1 | adresse CI-V du poste (0xB6 = 182 attendu pour l'IC-7300MK2) |
| 0x53 | 2 | fréquences d'échantillonnage offertes en réception (masque de bits) |
| 0x55 | 2 | fréquences d'échantillonnage offertes en émission (masque ; vide = **pas d'émission par le réseau**) |
| 0x5A | 4 | vitesse du CI-V |

[sources ; valeurs exactes du 7300MK2 à relever]

### 5.6 Demande des flux CI-V et son (client → poste, 0x90 octets)

Envoyée quand l'identification et le renouvellement de jeton ont réussi et que les capacités sont
reçues. 0x15 = 0x03.

| Pos. | Taille | Champ |
|---|---|---|
| 0x20 | 16 | identifiant unique du poste, recopié des capacités |
| 0x40 | 32 | nom du poste, recopié des capacités |
| 0x60 | 16 | compte, masqué (§ 6) |
| 0x70 | 1 | réception du son : 1 = oui |
| 0x71 | 1 | émission du son : 1 = oui |
| 0x72 | 1 | codec en réception (§ 8.1) |
| 0x73 | 1 | codec en émission (§ 8.1) |
| 0x74 | 4 | fréquence d'échantillonnage en réception (Hz, gros-boutiste) |
| 0x78 | 4 | fréquence d'échantillonnage en émission (Hz, gros-boutiste) |
| 0x7C | 4 | port local du client pour le CI-V |
| 0x80 | 4 | port local du client pour le son |
| 0x84 | 4 | tampon d'émission en ms (kappanhang 300) |
| 0x88 | 1 | 0x01 |

### 5.7 Occupation du poste (poste → client, 0x90 octets)

Même longueur que la demande de flux ; le poste l'envoie pour dire qui l'utilise :

| Pos. | Taille | Champ |
|---|---|---|
| 0x40 | 32 | nom du poste |
| 0x60 | 1 | **occupé** : 0x01 = flux déjà attribués (vu : `01 00 00 00`) [vu] |
| 0x64 | 16 | nom de l'ordinateur qui l'occupe |
| 0x84 | 4 | adresse IP de cet ordinateur |

Si le poste est occupé par **un autre** ordinateur, on ne demande pas les flux et on affiche « poste
utilisé par … ». S'il se dit occupé sans autre ordinateur (adresse 0) ou par notre propre nom, c'est
probablement une ancienne session à nous : on peut demander les flux. Le poste renvoie ce paquet quand un
autre client arrive ou part. [sources]

### 5.8 État (poste → client, 0x50 octets)

| Pos. | Taille | Champ |
|---|---|---|
| 0x30 | 4 | erreur : `ff ff ff ff` = échec (« redémarrer le poste ») |
| 0x40 | 1 | 0x01 avec erreur 0 = **le poste nous a déconnectés** |
| 0x42 | 2 | port CI-V du poste (gros-boutiste) |
| 0x46 | 2 | port son du poste (gros-boutiste) |

Si les ports valent 0 ou si l'erreur n'est pas nulle : demande de flux **refusée** (poste encore occupé
par une ancienne session) ; nouvelle tentative au renouvellement de jeton suivant. [sources]
Vu le 2026-11-30 : erreur `ff ff ff fd` avec ports 0, alors que l'occupation disait « occupé » sans nom
d'ordinateur ni adresse : flux encore réservés par une session tuée sans restitution du jeton.

### 5.9 Déroulé complet d'une connexion

1. Flux contrôle : ouverture (§ 4.5).
2. Identification (§ 5.2) → réponse (§ 5.3) : vérifier le compte, retenir le jeton.
3. Jeton 0x02, puis jeton 0x05.
4. Le poste envoie ses capacités (§ 5.5) et son occupation (§ 5.7).
5. S'il est libre : demande des flux (§ 5.6) → état (§ 5.8) avec les ports CI-V et son.
6. Ouverture des flux CI-V et son (§ 4.5) sur ces ports ; sur le CI-V, paquet d'ouverture (§ 7.2).
7. En marche : pings et inactifs sur chaque flux, jeton 0x05 toutes les 60 s.
8. Fermeture : fermeture CI-V (§ 7.2), jeton 0x01, attente de 0,5 à 1 s, contrôle 0x05 sur chaque flux.

## 6. Masquage du compte et du mot de passe

Le compte et le mot de passe (16 caractères au plus, ASCII imprimable) sont transformés caractère par
caractère : on ajoute au code du caractère sa position dans la chaîne (0, 1, 2, …) ; au-delà de 126, on
repart à 32 ; puis une **table fixe de 95 valeurs** donne l'octet envoyé. Les octets restants valent 0.

Ce n'est **pas** un chiffrement : la table est publique, la transformation s'inverse immédiatement.

La table est une donnée du protocole. Elle est reprise de kappanhang (licence MIT, copyright 2020 Norbert
Varga HA2NON et Akos Marton ES1AKOS) avec sa mention de licence dans le fichier qui la contient ; c'est la
seule donnée reprise telle quelle. Les tests la vérifient contre une capture RS-BA1 (§ 10).

## 7. Flux CI-V (port annoncé, 50002 attendu)

### 7.1 Trame CI-V transportée

| Pos. | Taille | Champ |
|---|---|---|
| 0x00 | 4 | longueur = 0x15 + n |
| 0x04 | 2 | type 0x00 |
| 0x10 | 1 | 0xC1 |
| 0x11 | 2 | n, longueur de la trame CI-V (petit-boutiste) |
| 0x13 | 2 | séquence CI-V propre au flux (gros-boutiste), +1 à chaque paquet |
| 0x15 | n | trame CI-V complète, de `FE FE` à `FD` |

Une trame CI-V par paquet. Les paquets CI-V sont suivis (renvoi possible). Le récepteur remet les paquets
dans l'ordre et ignore un paquet arrivé trop tard (déjà dépassé). [sources]

### 7.2 Ouverture et fermeture du CI-V (0x16 octets)

| Pos. | Taille | Champ |
|---|---|---|
| 0x10 | 1 | 0xC0 |
| 0x11 | 1 | 0x01 |
| 0x13 | 2 | séquence CI-V (gros-boutiste) |
| 0x15 | 1 | 0x05 = ouvrir, 0x00 = fermer |

### 7.3 CI-V de l'IC-7300MK2

Adresse du poste 0xB6 (182). Les commandes sont celles du CI-V par USB (manuel CI-V d'Icom). Celles qui
nous concernent pour la v1, en plus des commandes habituelles (fréquence, mode, filtre, niveaux, mesures) :

| Commande | Sens | Rôle |
|---|---|---|
| `1C 00` | lecture / écriture | état d'émission (0 = réception, 1 = émission) |
| `1A 05 00 84` | lecture / écriture | **DATA OFF MOD** (source en USB, LSB, AM, FM) |
| `1A 05 00 85` | lecture / écriture | **DATA MOD** (source en modes DATA) |
| `1A 05 00 83` | lecture / écriture | niveau de modulation LAN (0 à 255) |
| `1A 05 00 89` | lecture / écriture | CI-V transceive (envoi spontané des changements) |
| `1A 05 00 32` | lecture / écriture | TOT du poste, menu « Time-Out Timer (CI-V) » : lu `01` alors que le poste coupe à 3 min (0 = OFF, 1 = 3 min, puis 5, 10, 20, 30 min attendus) [vu] |
| `1C 01` | lecture | coupleur d'antenne : `00` arrêt, `01` en service, `02` accord en cours (l'accord émet) ; pas d'état « échec » : un accord qui retombe sur `00` est compté comme raté [manuel CI-V ; à vérifier sur le poste] |
| `1C 01 00` / `01` | écriture | coupleur arrêt / en service (`02`, qui lance un accord et émet, n'est jamais envoyé) |
| `21 01` | lecture / écriture | RIT arrêt (`00`) / en service (`01`) |
| `21 00` | lecture / écriture | décalage du RIT : 2 octets BCD (10 Hz / 1 Hz, puis 1 kHz / 100 Hz) et signe (`00` +, `01` −) ; l'application se limite à ±150 Hz |
| `15 01` | lecture | état du squelch : `00` fermé, `01` ouvert (voyant vert du poste) ; relu toutes les 250 ms en réception |
| `27 00` | réception | données du spectre (11 morceaux au plus, 475 points, amplitude max 160) |

Valeurs de DATA OFF MOD et DATA MOD sur l'IC-7300MK2 (fiche wfview) : 0 = MIC, 1 = USB, 2 = ACC,
3 = MIC + USB, 4 = MIC + ACC, **5 = LAN**. **Il n'y a pas de valeur MIC + LAN** : avec la source LAN, le
micro de la façade est coupé dans ces modes. [sources ; à vérifier sur le poste, essai P0 cas 12]

## 8. Flux son (port annoncé, 50003 attendu)

### 8.1 Codecs (octet de la demande de flux)

| Valeur | Codec |
|---|---|
| 0x01 | μ-law 8 bits, mono |
| 0x02 | PCM 8 bits, mono |
| 0x04 | PCM 16 bits, mono (valeur par défaut de wfview) |
| 0x08 | PCM 8 bits, stéréo |
| 0x10 | PCM 16 bits, stéréo |
| 0x20 | μ-law 8 bits, stéréo |

Opus (0x40, 0x41) et ADPCM (0x80) n'existent que chez les serveurs wfview, **pas sur les postes Icom**.
Fréquences d'échantillonnage : celles du masque des capacités (8, 16, 24 ou 48 kHz selon le poste).

Débit d'un sens, sans les en-têtes : μ-law 8 kHz ≈ 64 kbit/s ; PCM 16 bits 16 kHz ≈ 256 kbit/s ;
PCM 16 bits 48 kHz ≈ 768 kbit/s.

### 8.2 Paquet de son (en-tête de 0x18 octets)

| Pos. | Taille | Champ |
|---|---|---|
| 0x00 | 4 | longueur = 0x18 + n |
| 0x10 | 2 | 0x80 0x00 en émission (wfview met 0x97 0x81 pour un morceau de 0xA0 octets) [à vérifier] |
| 0x12 | 2 | séquence son (gros-boutiste) |
| 0x16 | 2 | n, longueur du son (gros-boutiste) |
| 0x18 | n | échantillons (PCM 16 bits : petit-boutiste signé) [vu le 2026-11-30 sur 7 MHz] |

- Le son est découpé en **tranches de 20 ms** ; une tranche trop longue est coupée en morceaux de
  1364 octets au plus (à 48 kHz, 16 bits, mono : 1920 octets = 1364 + 556).
- Les paquets de son sont suivis (renvoi possible) ; le flux son n'envoie pas d'inactifs périodiques.
- Le récepteur garde un tampon anti-gigue (kappanhang 100 ms) et compte les paquets perdus.
- Si aucun son n'arrive pendant 5 s, kappanhang considère le flux mort.

## 9. Vu sur l'IC-7300MK2 (2026-11-30)

- Capacités : nom « Bob 7300MK2 » (nom réglé dans le poste, pas le modèle : ne pas s'en servir pour
  reconnaître le modèle ; utiliser l'adresse CI-V et `19 00`), son « ICOM_VAUDIO », adresse CI-V `b6`,
  CI-V à 19200 bauds, masques d'échantillonnage réception et émission `01 8b` (émission par le réseau
  permise). Type de liaison annoncé : « FTTH ».
- Le poste **accepte un second client** sur le flux contrôle pendant qu'un autre (RS-BA1) y est déjà.
- Le poste envoie souvent des inactifs (16 octets, type 0x00) sur le flux contrôle : les ignorer.
- **CI-V muet après un client tué** (2026-12-01, application tuée par une installation pendant la liaison) : à la
  connexion suivante, flux accordés au bout de ~26 s, son reçu normalement, mais **aucune trame CI-V** (ni écho ni
  réponse) : le « PTT à 0 » de la connexion n'est jamais confirmé. Une reprise de zéro (jeton rendu, nouvelle
  identité, nouveaux ports) rétablit tout aussitôt. L'application la fait seule après 10 s de CI-V muet alors que des
  trames partent, au plus toutes les 30 s.
- **Client tué sans se déconnecter** (sonde plantée à 21:37:03, flux ouverts, en réception) : le poste
  continue d'envoyer le son et le CI-V vers le client mort pendant **80 à 90 s**, et ne répond plus à
  « es-tu là ? » pendant ce temps. Ensuite il répond de nouveau, mais **refuse encore les flux** plus de
  10 minutes après (erreur `ff ff ff fd`). Conséquence pour l'application : toujours rendre le jeton,
  garder ses identifiants de session pour pouvoir fermer proprement l'ancienne session après un
  redémarrage, et prévoir le message « poste encore réservé par une session précédente ».

### 9.1 Ce que fait RS-BA1 (capture du 2026-11-30, `l0-rsba1-2`, hors dépôt)

**Session.**
- Pings toutes les **100 ms** sur les trois flux, dans les deux sens ; jeton 0x05 toutes les 60 s.
- Natures de jeton vues : **0x04** = rendre les flux CI-V et son en gardant la session de contrôle
  (« Déconnecter » de RS-BA1) ; **0x02** = reprendre la session (le poste renvoie ses capacités) ;
  0x05 = renouvellement. RS-BA1 n'a pas envoyé 0x01 : son utilitaire reste connecté au poste.
- Demande de flux de RS-BA1 : réception PCM 16 bits à 16 kHz, émission PCM 16 bits à **8 kHz**, tampon
  100 ms, ports locaux 50002 / 50003. En 0x20 il ne recopie pas l'identifiant entier : `00…00 10 80`
  puis l'adresse MAC du poste (`00 90 c7 …`, préfixe Icom).
- Ouverture du CI-V avec la valeur **0x04** (et non 0x05), fermeture avec 0x00.
- Le poste demande des renvois groupés avec un paquet de 0x14 octets (une seule paire) : la longueur
  vaut 0x10 + 4 × nombre de paires.
- Son : poste → client 640 octets toutes les 20 ms (16 kHz, 16 bits), champ 0x10 = `81 01` ;
  client → poste 320 octets toutes les 20 ms (8 kHz, 16 bits), champ 0x10 = `80 00`. Le flux d'émission
  tourne **en permanence**, même en réception.

**CI-V.**
- Le poste **renvoie l'écho de chaque commande** (trame `FE FE B6 E0 …`) avant sa réponse
  (`FE FE E0 B6 …`) : ignorer les trames adressées au poste.
- À la connexion, après la remise en marche (`18 01`) : `1C 00 00` (**PTT à 0** en premier), `1C 02 00`,
  `17 FF` (arrêt d'un message CW), `0E 00` (arrêt du balayage), `1A 05 00 55 00`, `1A 05 00 67 00`,
  `16 46 00` (**VOX coupé**), `1A 05 00 89 01` (CI-V transceive), `1A 05 00 84 05` (**DATA OFF MOD = LAN**),
  puis une lecture complète du poste (limites de bandes `1E`, bords du spectre `27 1E`, menus).
- En marche : lecture de DATA OFF MOD toutes les 2,5 s environ et **réécriture LAN toutes les 15 s
  environ** ; lecture de l'état d'émission `1C 00` plusieurs fois par seconde.
- À la déconnexion : `1C 00 00`, `1C 02 00`, **`1A 05 00 84 04` (remise de la valeur d'origine, ici
  MIC + ACC)**, `17 FF`, le tout deux fois, puis **`18 00` : extinction du poste** (réglage de RS-BA1).
- **La commande `1C 01 02` (accord de la boîte d'accord) fait émettre le poste** : vu deux fois, environ
  0,2 à 0,3 s d'émission chacune (`1C 00 01` lu pendant l'accord). Pour l'application, c'est une
  émission comme une autre : mêmes contrôles (bande, TOT, charge) que le PTT.

### 9.2 Sonde complète (22:16, réception seule)

Connexion, flux, lectures CI-V et son reçus sans erreur ni perte (399 paquets de 640 octets en 8 s, aucune
discontinuité). Réponses lues : fréquence `80 95 42 28 00` (28,429 580 MHz), mode `05 01` (FM, FIL1),
émission `00`, mode DATA `00 00`, DATA OFF MOD `05` (LAN, laissé par RS-BA1 tué), DATA MOD `01` (USB),
niveau LAN `02 55`, transceive `01`, TOT `01`, VOX `00`, identité `19 00` → `B6`. Son reçu entièrement
nul (FM, silencieux fermé). Sur 7,0746 MHz (bruit de bande) : PCM 16 bits **petit-boutiste** confirmé
(signal régulier en petit-boutiste, rugosité 0,47 ; bruit en gros-boutiste, 1,16), 499 paquets en 10 s sans perte.

## 10. Ce qui reste à établir (lot L0)

- Valeurs exactes des capacités du 7300MK2 (nom, masques d'échantillonnage, adresse CI-V).
- Contenu du champ 0x10 des paquets de son (`81 01` reçu, `80 00` émis par RS-BA1).
- Pourquoi le poste garde une session morte 15 s (RS-BA1) ou 80 à 90 s (sonde) : cadence des pings ?

## 11. Captures de référence

À faire avec Wireshark (`tshark` par ssh) sur tour radio, filtre `host 192.168.1.84 and udp`, rangées
dans `docs/captures/` **seulement si elles sont faites avec un compte et un mot de passe d'essai**, changés
ensuite (le mot de passe se retrouve en quelques secondes dans une capture) :
1. RS-BA1 : connexion, réception 30 s, réglage d'un menu, déconnexion.
2. RS-BA1 : émission courte sur charge fictive.
3. wfview : même chose, pour comparer.
