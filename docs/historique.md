# Historique

## 0.0.1 du 2026-11-30 : début du lot L0

- Cahier des charges v2.1 (relecture, décisions de l'utilisateur, phonie hors modes DATA).
- `CLAUDE.md` du dépôt.
- `docs/protocole-icom-lan.md` v0.1 : description du protocole d'après la lecture de wfview (v3.0-beta5)
  et kappanhang, avec nos propres mots.
- Premier contact avec le poste (192.168.1.84) : réponse « je suis là » sur le port 50001.
- `docs/essai-p0.md` : déroulé et tableau à remplir.
- Constat : kappanhang est sous licence MIT ; sur l'IC-7300MK2, DATA OFF MOD n'a pas de valeur
  « micro + LAN » (fiche wfview, à vérifier sur le poste).

## 0.0.2 du 2026-11-30 : fin du lot L0

- Sonde `outils/sonde_l0.py` (Python, réception seule, une seule écriture permise : DATA OFF MOD).
- Protocole vérifié sur l'IC-7300MK2 : session, jeton, flux CI-V et son, lectures CI-V (`docs/protocole-icom-lan.md` v0.2).
- Capture et analyse de RS-BA1 (connexion, déconnexion, DATA OFF MOD, extinction et allumage par le réseau).
- Essai P0 : client tué en pleine émission → le poste émet jusqu'à son TOT (3 min). Plafond FM 25 W décidé.
- DATA OFF MOD remis à MIC + ACC après l'arrêt brutal de RS-BA1.

## 0.1.0 du 2026-11-30 : lot L1, première étape

- Projet Gradle `android/` (Gradle 9.6, Kotlin 2.2.21), module `:icomlan` en Kotlin pur, écrit d'après
  `docs/protocole-icom-lan.md`.
- Cœur sans réseau ni horloge : `TransportFlux` (ouverture, pings 100 ms, inactifs, renvois),
  `SessionClient` (identification, jeton 60 s, capacités, flux, restitution du jeton), `ClientIcom`
  (trois flux, CI-V, son), `civ/Civ` (trames, BCD, échos).
- `simulateur/FauxPoste` : comportement mesuré au lot L0 (abandon de session à 15 s, émission jusqu'au
  TOT), `ReseauSimule` (temps simulé, pertes, coupure, client mort), `FauxPosteUdp`.
- `reseau/LienUdp` : trois sockets, un seul fil.
- `outil/Sonde` : essai en réception seule ; validé sur l'IC-7300MK2 (connexion, 8 lectures CI-V, 10 s de
  son, aucune perte, fermeture propre).
- 20 tests (tour radio) : masquage, octets, CI-V, connexion, son, identifiants refusés, poste occupé,
  flux refusés, pertes réparées, session de 10 minutes, fermeture, client tué en émission, silence réseau,
  aller-retour UDP réel.
- Son reçu sur 7 MHz : PCM 16 bits petit-boutiste confirmé, 10 s sans perte.

## 0.2.0 du 2026-11-30 : lot L2, sécurité d'émission

- Module `:logic` (Kotlin pur) : `ModelePoste` lu dans `modeles/IC-7300MK2.properties` (aucun code propre
  au modèle), `EtatPoste` (valeurs relues et datées, fréquence d'émission avec split, duplex refusé),
  `ListeFermee` + `Commandeur` (toute autre commande CI-V refusée ; PTT à 1 réservé à la sécurité ;
  extinction, accord de boîte d'accord, CW refusés), `Scrutateur` (relecture continue),
  `ReglagesConnexion` (DATA OFF MOD sur LAN, VOX coupé, TOT 3 min ; valeurs d'origine gardées et remises),
  `SecuriteEmission` (§ 6.2), `PilotePoste`.
- `:icomlan` : reconnexion automatique après 10 s de silence du poste ; faux poste enrichi (split, DATA,
  écritures, émission lancée en façade).
- 28 tests de `:logic`, dont les tests de panne : PTT à 0 en premier, source pas LAN, plafond FM 25 W,
  BLU sans plafond, bascule, TOT 90 s avec bip, micro perdu, hors bande, split, duplex, bandes vides,
  modes DATA et CW, TOT du poste OFF, VOX, arrière-plan, appel, écran verrouillé, changement de réseau,
  émission lancée ailleurs + STOP, 30 % de pertes, coupure courte, coupure longue + reconnexion,
  application tuée (TOT du poste). 48 tests en tout, réussis sur tour radio.
- Essai d'émission sur le vrai poste (charge fictive, USB) : correction et remise de DATA OFF MOD,
  bascule, chien de garde du son (retour relu en 569 ms) ; voir `docs/essai-p0.md`.
- Correction : notre propre émission n'est plus signalée comme « lancée ailleurs ».
- Essai en FM, 28,5 MHz, 100 W au départ : puissance ramenée à 25 W et relue AVANT le PTT (capture) ; lot L2 terminé.

## 0.3.0 du 2026-11-30 : lot L3, import de l'interface

- Import unique d'openRemoteTRX au commit **7438e74c** (application 0.99.5, plus récent que le `ee8d316c`
  prévu) : modules `app`, `core`, `protocol`, et `logic` fusionné dans notre `:logic` ; catalogues de textes
  communs de la station (`client.*.json`, `shared.*.json`) copiés dans `logic/src/main/resources/i18n`.
- Paquet renommé `com.rfdiy.openremotetrx` → `com.rfdiy.openremotetrxlan` ; application
  `com.rfdiy.openremotetrxlan` 0.3.0 (code 1) ; nom affiché « openRemoteTRXlan ».
- Point de départ : construit tel quel (APK de débogage) sur tour radio. Aucun lien avec le dépôt
  openRemoteTRX : les fichiers sont copiés, plus rien ne pointe vers lui.
