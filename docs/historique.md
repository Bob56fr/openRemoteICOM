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
- Liaison avec le poste : `RigSession` réécrite sur `:icomlan` + `PilotePoste` (même `RigState` pour les écrans
  repris ; fonctions de la station laissées nulles, donc cachées) ; commandes des écrans traduites en CI-V par la
  liste fermée ; mémoires et dernières fréquences par bande gardées dans le téléphone ; textes `lan.*` (51 clés,
  4 langues). `RigService` réécrit autour de `LienUdp` (PTT à 0 et réglages remis à la déconnexion, changement de
  réseau = retour en réception) ; notification, session média, casque et focus audio gardés.
- Dégraissage : WebRTC et 7 fichiers de `core`, 20 écrans de la station, 68 fonctions de `RigHub`, onglets AMIS /
  EQ / CW ; bouton STOP simple ; fenêtre « Réglages du poste à corriger » ; écran de connexion au poste (adresse IP,
  compte, mot de passe ; plus de QR code ni de certificat).
- Tests : 7 tests de `RigSession` contre le faux poste ; tests repris des fonctions indépendantes gardés, tests de
  l'ancienne session et des fonctions de la station retirés. 106 tests réussis ; APK construit.
- Image de lancement : `logo-openremotetrx-lan.png` en `splash.webp` (3 s, un toucher la passe). Icône adaptative
  tirée de `icone-openremotetrx-lan.png` (cercle intérieur sans le cadre arrondi, fond #000E25) ; icône Google Play
  512 px préparée (`docs/images/icone-play-512.png`, lot L7).
- **Lot L3 validé par l'utilisateur le 2026-11-30** sur S25 Ultra (installation par adb depuis tour radio) : connexion,
  correction et remise de DATA OFF MOD, fréquence, mode, bandes, FIL, NB / NR / ATT / P.AMP, S-mètre, mémoires.
  Journal du téléphone sans erreur de l'application. À venir : waterfall audio (avec le son, L4), waterfall HF (L5).
- Correction : la modification du cahier des charges mise dans le dépôt au commit `278b826` (image de lancement et
  icône en L3, logo en pochette dans Android Auto en L6) n'a été faite ni par l'utilisateur ni par cette session ;
  origine inconnue (autre session ?). Gardée ou retirée selon la réponse de l'utilisateur.

## 0.4.0 du 2026-11-30 : lot L4, son

- `TamponGigue` (`:logic`, 3 tests) : amorce de 80 ms, latence plafonnée à 300 ms, trous comptés.
- `SonReception` (`:core`) : son reçu 16 kHz, PCM 16 bits, lu par `AudioTrack` (fil à priorité audio), sourdine,
  prise pour le waterfall audio. `SonEmission` : micro 8 kHz (comme RS-BA1), source « communication » (écho et
  bruit traités par Android), ouvert 300 ms après le début de l'émission (bip de prise), seulement pendant
  l'émission ; chaque tranche part seulement si la sécurité veut encore du son, et nourrit le chien de garde.
- Casque Bluetooth en mode appel : logique d'openRemoteTRX (`HeadsetMic`) rebranchée sur le micro.

## 0.4.1 du 2026-12-01 : lot L4, coupures réseau

- Bug trouvé par l'utilisateur : Wi-Fi coupé plus de 10 s pendant une émission → plus de CI-V, plus de PTT à 0.
- Mesures sur le poste (`docs/essai-p0.md`) puis correction : session gardée 60 s, reprise en client neuf après
  restitution du jeton, flux redemandés toutes les 5 s. 4 tests de coupure ajoutés ; 112 tests réussis.

## 0.4.2 du 2026-12-01 : lot L4, reprise rapide

- Après une coupure, l'écran ne montre plus d'état supposé (« Fin d'émission » rouge) : bandeau « Reconnexion au
  poste… » et, si la coupure a eu lieu en émission, « le poste peut encore émettre ; TRANSMIT en façade ».
- Retour du réseau signalé par Android : reprise de la même session si elle répond en 2 s, sinon client neuf
  sans attendre 60 s. Adieux complets de l'ancienne session renvoyés depuis ses anciens ports.
- Sur le poste : CI-V de retour en 0,3 s (coupure 40 s) et 0,5 s (coupure 70 s), au lieu de 1 à 2 min.
- 116 tests réussis (reprise rapide, session encore vivante gardée, état non supposé pendant la reconnexion).
- **Validé par l'utilisateur le 2026-12-01** sur S25 Ultra, charge fictive, USB 10 W : coupure Wi-Fi de 30 s en émission
  (retour en réception au retour du Wi-Fi) et de 90 s (bandeau, reprise seule, Po dès le premier appui).

## 0.4.3 du 2026-12-01 : lot L4, casque Bluetooth (1)

- Constat de l'utilisateur : casque Bluetooth correct en réception ; en émission, retour en réception « Plus de son du
  micro ». Cause : Android met 1 à 3 s à passer le casque en mode appel, le chien de garde n'en laissait que 1.
  Correction : 4 s pour le premier son du micro du casque, puis chien de garde normal (2 tests). 118 tests.
- Traces dans le journal Android (étiquette ORTRXlan) : étapes du casque, micro ouvert (appareil), première tranche,
  touches média.
- **Casque Bluetooth validé par l'utilisateur le 2026-12-01** (Shokz OpenRun Pro 2, charge fictive) : micro du casque
  (mode appel en 1,3 s, premier son à 1,8 s), PTT par le bouton du casque 5 fois sur 5. Installation par Wi-Fi (adb sans fil).

## 0.5.0 du 2026-12-01 : lot L5, waterfall HF

- Spectre du poste par le CI-V (manuel p. 24-25) : par le réseau, un balayage = une trame `27 00` (mode, bords ou
  centre et demi-largeur en BCD, hors plage, 475 points de 0 à 160). `SpectreIcom` le lit et en fait le balayage des
  écrans repris (`HfScopeView`, waterfall) ; réglages mode, span, vitesse, référence relus et écrits par la liste fermée.
- Le poste n'envoie ses balayages que pendant que la vue est ouverte (`27 11`), pour économiser la 4G ; coupés à
  la déconnexion. Faux poste avec spectre. 125 tests réussis.

## 0.5.1 du 2026-12-01 : lot L5 bis, étalonnage du squelch

- `EtalonnageSquelch` (`:logic`, 2 tests) : assistant des 10 points (S1 à S9, 9+10), points strictement croissants.
- Réglages > « Étalonnage du squelch » : assistant (réglage SQL relu toutes les 300 ms pendant l'étalonnage, lecture
  seule), table gardée dans le téléphone par poste, donnée aux écrans (`hello.squelchCal`, source « phone »),
  effaçable. Textes en 4 langues. 127 tests réussis.

## 0.5.2 du 2026-12-01 : lot L5 ter, onglet Audio

- Roger bip (aucun, court, deux tons) : phase ROGER de la sécurité d'émission, à la fin VOULUE seulement ; STOP,
  sécurité ou second appui pendant le bip : PTT à 0 tout de suite. Bip fabriqué dans le téléphone (`GenerateurRoger`).
- Niveau du son reçu : gain du téléphone (-12 à +12 dB, écrêté) ; le poste n'a pas de niveau de sortie LAN.
- Niveau de modulation LAN (`1A 05 00 83`) et AF SQL du son LAN (`1A 05 00 80`) : préférences gardées par poste,
  appliquées à la connexion, valeurs d'origine remises en partant. Onglet « Audio » (♪). 131 tests réussis.

## 0.5.3 du 2026-12-01 : bandes d'émission par région, PTT

- Gros PTT qui semblait un poussoir : réglage « micro du casque » sans casque connecté → retour en réception immédiat.
  Désormais : micro du téléphone, noté au journal.
- `PlanBandes` : Régions IARU 1, 2, 3 (HF + 50 MHz), plan par défaut selon le pays du téléphone, choix dans
  Réglages > Bandes d'émission. Contrôle des fréquences désactivable (confirmé une fois) ; plafond FM, TOT, chien
  de garde, état relu restent actifs. 3 tests. 134 tests réussis.

## 0.5.4 du 2026-12-01 : qualité de la liaison

- `QualiteLiaison` (`:logic`, 1 test) : fenêtre de 10 s, aller-retour, pertes de son, coupures du son reçu (trous du
  tampon), renvois ; bonne (< 150 ms, < 1 %, aucune coupure), mauvaise (> 400 ms, > 5 %, >= 3 coupures/min, poste muet
  > 1 s), moyenne sinon. Pastille colorée dans l'en-tête avec l'aller-retour ; détail et explication au toucher.
  Relevés par le service chaque seconde. 135 tests réussis.
- Onglet Audio : ALC affiché sous le curseur de modulation ; niveau de modulation LAN réglable PENDANT l'émission
  (seule exception à « aucun réglage en émission », valeur envoyée ~5 fois/s pendant le geste). 136 tests.
- Validé par l'utilisateur le 2026-12-01 : ALC sous le curseur et réglage de la modulation en émission.
- Bug corrigé : compte à rebours du TOT énorme (calculé à l'heure 0 au lieu de l'heure courante) ; la coupure à 90 s
  était juste. Test ajouté.

## 0.5.5 du 2026-12-01 : durée maximale d'émission réglable

- Décision de l'utilisateur : les deux TOT restent. TOT de l'application réglable dans Réglages > « Durée maximale
  d'émission », de 30 à 150 s par pas de 5 s, **60 s par défaut** (au lieu de 90 s, plafond 120 s). Pris en compte
  tout de suite, gardé dans le téléphone. Le TOT du poste (3 min) reste le filet de sécurité.
- Cahier des charges (§ 6.2, règle 3) et CLAUDE.md mis à jour. Test ajouté (bornes, coupure à 120 s).
- Page de connexion : titre « openRemoteTRX » suivi de « LAN » en jaune, plus petit, sur la même ligne de base
  (maquette de l'utilisateur).

## 0.6.0 du 2026-12-01 : lot L6 (début), règle 6 branchée, limites en voiture

- Constat : la couche Android ne transmettait pas son contexte au cœur de sécurité (`RigSession.setContexte` jamais
  appelé). Seuls la sortie de l'application (STOP à `onStop`, avec le réglage « Rester en émission en quittant
  l'application ») et la perte du son (appel) ramenaient en réception.
- `CapteursAppli` (`:logic`) : application visible, Android Auto, PTT par les boutons, mode conduite manuel, écran
  éteint ou verrouillé, appel (mode audio IN_CALL ou RINGTONE, ou son pris pour un moment). Relevé 4 fois par seconde
  par le service, décidé par `SecuriteEmission`. Arrière-plan permis seulement avec la session média (voiture,
  boutons) ; écran verrouillé permis en voiture, en mode conduite ou avec le PTT par les boutons ; appel = réception
  et émission refusée. 3 tests de panne ajoutés (31 tests de sécurité réussis).
- Réglage « Rester en émission en quittant l'application » retiré (contraire à la règle 6).
- Limites rappelées une seule fois à la première entrée en mode conduite (§ 6.2, règle 12), avec le lien vers
  openRemoteTRX et la phrase de § 11.


## 0.6.1 du 2026-12-01 : puissance et squelch ouvert

- Voyant de la puissance réglée sur le poste (14 0A, en watts, vert) après NB et NR au-dessus du S-mètre.
- État du squelch lu sur le poste (`15 01` : 00 fermé, 01 ouvert, comme le voyant vert), relu toutes les 250 ms en
  réception : curseur SQL et mot « SQL » en vert quand le squelch est ouvert. Faux poste et test ajoutés.

## 0.6.2 du 2026-12-01 : voyant du coupleur

- `1C 01` relu (1 s en réception, 250 ms en émission : l'accord émet) ; voyant TUNE après la puissance : vert en
  service, « TUNE… » pendant l'accord, gris arrêté, rouge si un accord retombe sur « arrêt » sans passer par « en
  service » (le poste ne dit pas l'échec). Lecture seule, ajoutée à la liste fermée. Faux poste et test ajoutés.

## 0.6.3 du 2026-12-01 : coupleur désactivé pendant l'émission

- `SecuriteEmission` : coupleur en service (ou en accord) qui retombe sur « arrêt » pendant NOTRE émission = retour en
  réception (`Retour.TUNER_DESACTIVE`), émission désarmée, et refus `TUNER_A_VERIFIER` tant que le message n'est pas
  validé. Grand message plein écran (écran normal et mode conduite) qui ne se ferme que par son bouton.
  2 tests ajoutés (désactivation en émission ; arrêt en réception sans message).

## 0.6.4 du 2026-12-01 : boutons TUNER et RIT

- Bouton TUNER (bascule) juste après le sélecteur de puissance : `1C 01 00` / `01` ; `02` (lancer un accord, émet)
  reste interdit par la liste fermée.
- Bouton RIT (bascule, `21 01`) et curseur sous le SQL, ±150 Hz (`21 00`, 2 octets BCD + signe ; toucher la valeur
  = 0). Faux poste, 2 tests ajoutés.

## 0.6.5 du 2026-12-01 : alertes TOS

- `SurveillanceTos` (`:logic`, 1 test) : pendant NOTRE émission, TOS > 2 tenu 500 ms = fenêtre rouge silencieuse ;
  TOS > 3 = fenêtre rouge et son (bip triple, une fois). L'émission continue. « Ne plus afficher » désactive les
  alertes TOS jusqu'à la prochaine connexion (nouvelle session).
- Validé par l'utilisateur le 2026-12-01 : alertes TOS ; affichage d'Android Auto dans le simulateur (DHU sur tour radio).

## 0.6.6 du 2026-12-01 : corrections après essais

- Voyant « TUNER » (et non « TUNE »).
- Réglages : étalonnage du squelch puis bandes d'émission placés à la fin.
- Règle 6 : constaté sur le S25 (« PTT par le bouton » activé) que l'émission continuait en changeant d'application
  et écran verrouillé. Décision : seul Android Auto permet d'émettre en arrière-plan ou écran verrouillé ; le PTT par
  le bouton du casque n'est plus une exception. Test modifié.
- STOP maintenu : STOP coupe à l'appui comme avant ; maintenu 0,5 s, grand compte à rebours 3-2-1 (fenêtre non
  focalisable, le doigt reste sur STOP) puis déconnexion ; relâcher annule.
- Android Auto reste lié au lecteur même sans voiture : « voiture » se lit maintenant sur l'état de connexion d'Android
  Auto (fournisseur `androidx.car.app.connection`, 2 = projection), relu toutes les 2 s ; illisible = pas de voiture.
  Constat : pendant l'essai, le simulateur (DHU) tournait encore sur tour radio (état 2), d'où l'émission gardée.
- Validé par l'utilisateur le 2026-12-01 (simulateur fermé) : retour en réception en changeant d'application et en
  verrouillant l'écran pendant l'émission ; STOP maintenu ; RIT ; couleur du SQL.
- Validé par l'utilisateur le 2026-12-01 : simulateur Android Auto relancé, émission gardée en arrière-plan et écran
  verrouillé ; PTT, STOP et favoris depuis l'écran de la voiture ; coupleur coupé en émission = réception, message,
  émission reverrouillée. Reste à faire : appel entrant pendant une émission (pas possible pour le moment).

## 0.8.0 du 2026-12-01 : lot L8, Cluster DX sur le téléphone

Ordre des lots changé (décision de l'utilisateur) : L8 avant L7, Google Play en dernier.

- Sans station, le **téléphone** se connecte lui-même aux serveurs, seulement pendant la liaison avec le poste.
  Moteur en Kotlin pur (`:logic`, paquet `cluster`), écrit à neuf : de l'openRemoteTRX, seules la liste des serveurs
  et les règles (formats, doublons, numérique écarté) sont reprises, aucun code ni module partagé.
- Lecture seule : le seul envoi est l'indicatif, à l'invite. Deux indicatifs (radioamateur, cibiste). Serveurs
  telnet d'une même famille en groupe : un seul en service à la fois, dans l'ordre de la liste, le suivant en cas de
  panne ; indicatif refusé = plus réessayé avant la prochaine connexion. RBN seulement si la CW est affichée.
  clusterdx.org (CB, page web) relue chaque minute, sans indicatif. Pays par cty.dat (téléchargé, 7 jours).
- Tous les serveurs connus actifs par défaut (décision de l'utilisateur) ; ve7cc retiré (nom qui ne se résout plus).
- Réglages > Cluster DX : indicatifs, serveurs (interrupteur, pastille, EN SERVICE / secours, état), serveurs
  ajoutés, filtres d'affichage (modes, bandes, continent du spotteur), durée de vie. À l'ouverture, vérification
  des serveurs de secours cochés (en parallèle, 20 s, gardée 10 min, bouton « Revérifier »). Panneau d'état retiré de
  Mémoires ; la pastille de santé du spectre ouvre Réglages > Cluster DX.
- QSY sur un spot : mode du spot puis fréquence, jamais un mode DATA, refusé pendant l'émission (test).
- Réglages > Bandes d'émission : « Afficher les bandes CB & 45/85 m », décoché par défaut : 11, 45 et 85 m masqués
  dans l'onglet Station et le choix des bandes, serveurs CB arrêtés, spots du 11 m masqués.
- Corrections après essais sur le S25 : expression régulière refusée par Android (ICU) qui faisait tomber la
  liaison ; le cluster ne peut plus arrêter l'application (démarrage, vues, arrêt protégés).
- Liaison : **reprise automatique quand le poste ne répond plus sur le CI-V** alors que le son arrive (constaté après
  une installation faite pendant la liaison : bouton « Fin d'émission » rouge, onglet Station vide, seule issue :
  quitter l'application). Après 10 s de CI-V muet, reprise de zéro, au plus toutes les 30 s ; première commande
  toujours « PTT à 0 ». Faux poste « CI-V muet », tests de panne (client et session).
- Sécurité (accord de l'utilisateur) : **état d'émission inconnu** quand le « PTT à 0 » de la connexion n'a jamais
  été confirmé et que rien n'indique une émission : ni « TX » ni PTT rouge, texte « État d'émission inconnu »,
  émission refusée. Une perte en émission non démentie par une relecture reste une perte EN ÉMISSION, même à
  travers les reconnexions. 2 tests de panne ajoutés.
- Diagnostic : sonde de gel (pile du fil bloqué dans le journal), changements d'état du PTT dans le journal.
- Image d'ouverture remplacée (image de l'utilisateur).
- Validé par l’utilisateur le 2026-12-01 : connexion, Cluster DX (spots, vérification des serveurs), option CB,
  reprise après CI-V muet. État d’émission inconnu : tests seulement, pas encore essayé sur le téléphone.

## 0.8.1 du 2026-12-01 : image d'ouverture v2, lot L8 validé

- Image d'ouverture remplacée par la v2 de l'utilisateur (carrée, 1080 × 1080).
- **Lot L8 validé par l'utilisateur le 2026-12-01.** Suite décidée : deux langues de plus (portugais, japonais),
  puis Google Play (L7) en dernier.


## 0.8.2 du 2026-12-01 : ménage des textes avant le portugais et le japonais

- 801 clés inutilisées retirées des 4 langues (textes de la station, amis, réveil à distance, CW, voix… repris
  d'openRemoteTRX au lot L3) : 1 049 clés par langue au lieu de 1 850, catalogue français de 175 à 75 Ko.
- `CataloguesTest` : chaque langue a exactement les clés et les champs `{nom}` du français ; aucune clé absente des
  sources (clés écrites en entier, par morceaux `"lan.refus." + …`, pluriels `_one`/`_other`, `Tr.section`).
- Restent des fichiers Kotlin hérités sans usage (FreeDV, fonctions mobiles…) et le test de `:protocol` qui vise un
  dossier absent : à retirer à part.
- 166 tests réussis sur tour radio (`:icomlan`, `:logic`, `:core`) ; APK construit.

## 0.8.3 du 2026-12-01 : portugais du Brésil

- Cinquième langue : portugais du Brésil (`pt`, 🇧🇷 Português), 1 049 textes, dans Réglages > Langue et dans la liste
  d'Android 13+ (`locales_config.xml`, `pt-BR`). Téléphone en portugais du Portugal : portugais du Brésil aussi.
- Formats : virgule décimale, dates jj/mm/aaaa ; pluriel : 0 et 1 au singulier, comme le français.
- Glossaire : o rádio, estação, transmissão / recepção, « PTT desligado », acoplador, ROE, faixa, indicativo,
  Configurações, celular, carga fantasma ; SSB (et non BLU) ; « DIFFUSION » → « TRANSMISSÃO WEB ».
- Tests : catalogues présents pour chaque langue proposée, `locales_config.xml` identique à `Tr.OFFERED`, formats et
  pluriel du portugais. 168 tests réussis sur tour radio ; APK construit.
- Traduction non relue par un lusophone.

## 0.8.4 du 2026-12-01 : assistance, licence et informations du dépôt

- Réglages > Assistance (en dernier, avant « Déconnecter ») : liens vers le site <https://rf-diy.com> et les
  discussions GitHub (<https://github.com/Bob56fr/openRemoteTRXLan/discussions>), code source, version et mentions
  de la licence AGPL (sans garantie). Liens désactivés pendant l'émission (le navigateur mettrait l'application en
  arrière-plan) ; aucun navigateur = message. Textes en 5 langues.
- Dépôt : `LICENSE` (texte officiel de la GNU AGPL v3, gnu.org), `README.md` (anglais et français : présentation,
  sécurité d'émission, compilation, assistance, licence, marques), `THIRD-PARTY-NOTICES.md` (table de kappanhang
  sous licence MIT avec son texte, bibliothèques Apache 2.0, Play Core pour la version Google Play, cty.dat).
- `.gitignore` : clé d'envoi Google Play exclue (`keystore.properties`, `*.jks`, `*.keystore`).
- `versionName` remis à jour (0.3.0 → 0.8.4) : c'est la version montrée dans Assistance.
- 168 tests réussis sur tour radio ; APK construit.

## 0.8.5 du 2026-12-01 : japonais

- Sixième langue : japonais (`ja`, 🇯🇵 日本語), 1 062 textes, dans Réglages > Langue et la liste d'Android 13+.
  Formats : point décimal, dates aaaa/mm/jj ; pas de pluriel (toujours `_other`). Kanji affichés en glyphes
  japonais (`localeList` ja-JP dans la typographie) même si le téléphone n'est pas en japonais.
- Glossaire : 無線機, 送信 / 受信, 「PTT OFF」, アンテナチューナー, SWR, バンド, コールサイン, 設定, スマートフォン,
  ダミーロード, WEB配信 (témoin DIFFUSION), ビジター ; SSB (et non BLU).
- Fenêtre « clin d'œil » (`AvisTraduction`) : en japonais, après l'image d'ouverture, à la première utilisation puis
  seulement quand les textes japonais changent (empreinte des textes mémorisée) ; jamais pendant une émission
  (cachée dès qu'une émission commence, pour ne pas couvrir le STOP). Bouton vers la discussion GitHub
  <https://github.com/Bob56fr/openRemoteTRXLan/discussions/1> (créée le 2026-12-01, japonais et anglais).
- Textes de la fenêtre ajoutés dans les 5 autres langues (mêmes clés partout).
- Tests : formats et pluriel du japonais, conditions de la fenêtre. 170 tests réussis sur tour radio ; APK construit.
- Traduction non relue par un japonophone.
- Validé par l'utilisateur le 2026-12-01 sur le S25 : fenêtre du japonais, textes japonais et portugais sans
  débordement, Réglages > Assistance (liens et version).

## 0.8.6 du 2026-12-01 : poste jamais laissé sur LAN à la déconnexion

- Constat de l'utilisateur : après la déconnexion, il fallait remettre le poste sur MIC à la main. Cause : la valeur
  d'origine n'est connue que si l'application a elle-même passé le poste sur LAN ; poste déjà sur LAN à la connexion
  (arrêt brutal, essai, RS-BA1) = rien à corriger, rien à remettre.
- À chaque déconnexion voulue, DATA OFF MOD reçoit la source d'origine si elle est connue et n'est pas LAN (MIC + ACC
  sur ce poste), sinon **MIC** (`source.mic=0` dans la fiche du modèle), puis est relu. Les autres réglages
  (VOX, TOT, niveau LAN, AF SQL) sont remis comme avant.
- Limite : une liaison perdue (réseau, téléphone éteint) ne permet rien d'écrire ; la source d'origine reste gardée
  et sera rendue à la prochaine déconnexion voulue.
- Texte « Réglages du poste à corriger » complété dans les 6 langues.
- 2 tests (poste déjà sur LAN → MIC ; choix de la source rendue). 172 tests réussis sur tour radio ; APK construit.
- Validé par l'utilisateur le 2026-12-01 sur l'IC-7300MK2 : poste sur LAN, connexion puis déconnexion → DATA OFF MOD
  repassé sur MIC. Cas « MIC + ACC d'origine remis » : tests seulement, pas encore essayé sur le poste.

## 0.8.7 du 2026-12-01 : ménage du code hérité d'openRemoteTRX

- Code retiré parce qu'inatteignable depuis les points d'entrée (écran, service, Android Auto, outils d'essai) ou
  toujours vide sans station : CW, WOL, profils et effets du micro (égaliseur, chorus, réverbération, effet spatial,
  brouilleur), FreeDV, Breizh Audio Box, sonde réseau, amis, monitoring, visiteurs et compte visiteur, SELCALL,
  diffusion, allumage et arrêt à distance, rapports de problème, mesure de TOS de la station, santé de la machine,
  appairage par QR code ; 51 commandes et une partie des messages du protocole de la station ; champs de `RigState`
  jamais remplis (dont `protocolOk`, toujours vrai, et `reconnect`, toujours vide).
- Sources principales : 21 643 → 16 514 lignes (`:protocol` 1 112 → 581, `:logic` 10 605 → 6 308). Textes :
  1 062 → 657 par langue. Bibliothèques ZXing et partage de fichiers (FileProvider) retirés.
- **Code de sécurité d'émission inchangé** (`RigSession`, `SecuriteEmission`, `PilotePoste`, `ListeFermee`,
  `ReglagesConnexion`, `Scrutateur`) ; conditions d'émission simplifiées sans changer leur valeur (`protocolOk`
  toujours vrai, compte visiteur jamais).
- Tests : ceux des fonctions retirées supprimés (MobileFeatures, liaison faible et FreeDV de la voiture, SELCALL) ;
  tests de `:protocol` retirés (ils lisaient des exemples de la station absents du dépôt : la tâche échouait) ;
  données de départ des tests en JSON par `StationJson`. 166 tests réussis sur tour radio ; APK debug et release
  construits.
- Gardés exprès : faux poste et réseau simulé (tests de panne), `StoreUpdates` (mises à jour Google Play, lot L7).

## 0.8.8 du 2026-12-01 : rediffusion du son reçu

- Demande de l'utilisateur : la fonction d'openRemoteTRX qui enregistre le son reçu puis le renvoie en émission,
  recodée ici (`Rediffusion`, `:logic`, sans reprendre le code d'openRemoteTRX) sur le modèle du roger bip.
- Onglet Audio > Rediffusion du son reçu : Enregistrer / Arrêter, Rediffuser, Effacer ; durée et progression.
- Sécurité : enregistrement en réception seulement (une émission l'arrête), au plus TOT de l'application − 5 s ;
  « Rediffuser » = appui PTT NORMAL depuis la réception seulement (armement, bandes relues, TOT du poste, mode DATA…,
  mêmes refus), jamais une bascule pendant une émission ; le son part à l'émission CONFIRMÉE, micro fermé du début de
  la demande à la fin ; fin de l'enregistrement = STOP ; STOP, TOT, chien de garde, arrière-plan, déconnexion =
  fin pour de bon, sans reprise. Son reçu 16 kHz ramené à 8 kHz, crête à −3 dBFS, gain au plus ×8.
- Faux poste : compte le son d'émission reçu (octets, crête). 8 tests (`RediffusionTest`) dont 5 tests de panne :
  STOP pendant la diffusion, son bloqué (chien de garde), refus sans armement et hors bande, pas de bascule ni
  d'enregistrement pendant une émission au micro, déconnexion. 174 tests réussis sur tour radio ; APK construit.
- Validé par l'utilisateur le 2026-12-01 sur le S25 et l'IC-7300MK2 : rediffusion d'un enregistrement, retour en
  réception à la fin ; STOP en cours de rediffusion : arrêt net, sans reprise. Tour complet après le ménage (0.8.7) :
  à faire au fil de l'usage (décision de l'utilisateur).

## 0.8.9 du 2026-12-01 : lot L7, préparation de Google Play

- Clé d'envoi créée sur tour radio, hors dépôt (`C:\dev\cles\openRemoteTRXlan\`, RSA 4096, alias `upload`) ;
  `bundlePlay` signé et vérifié (`jarsigner`). `versionCode` calculé depuis `versionName` (0.8.9 → 809).
- Nettoyage pour Google Play : autorisation de localisation retirée (sonde réseau disparue), `StoreUpdates` et la
  bibliothèque Play Core retirés (jamais appelés ; Google Play met déjà l'application à jour).
- `PRIVACY.md` (anglais, français) : aucune donnée recueillie ; ce qui sort du téléphone (poste, Cluster DX) ;
  autorisations.
- Fiches Google Play en 6 langues : `fastlane/metadata/android/<langue>/` (limites de longueur vérifiées).
- `docs/google-play.md` : construction du `.aab`, réponses aux formulaires (accès, sécurité des données, services au
  premier plan, Android Auto), procédure d'envoi.
- Guide de l'opérateur (`docs/guide-operateur.md`, `docs/operator-guide.md`), avec les mesures de l'essai P0.
- Réglages > Aller plus loin avec openRemoteTRX (§ 11) : tableau comparatif (téléphone perdu en émission : TOT du
  poste 3 min contre 2 s avec la station ; matériel ; postes ; visiteurs ; autres fonctions) et lien vers la fiche,
  en 6 langues.
- Reste : captures d'écran, image de présentation 1024 × 500, création de l'application et envoi dans la Play
  Console (utilisateur). 174 tests réussis sur tour radio.

## Tuto de réglage de l'IC-7300MK2 (2026-12-01, sans changement de version)

- `docs/tuto/reglage-ic7300mk2.html` : tuto pas à pas pour l'opérateur, d'après le manuel de base de l'IC-7300MK2
  (chapitre 8, SET MODE) : branchement, compte Network User1, Network Control sur ON, TOT du poste à 3 min,
  redémarrage, adresse par QUICK › IP Information, connexion. Annexes : réglages faits par l'application, adresse
  fixe ou réservée, dépannage, responsabilité de l'opérateur et limites (dernier recours = TOT du poste, micro de la
  façade après une interruption, protocole non chiffré, aucune garantie).
- Écrans du poste redessinés en HTML et CSS, décrits comme données (`ECRANS`) : un écran se corrige sans capture.
  Élément à toucher : cadre rouge et texte en rouge gras. Dessins validés par l'utilisateur.
- Page autonome pour GitHub Pages, affichée dans WordPress par un iframe ; elle envoie sa hauteur à la page parente.
- Nom écrit openRemoteTRX*LAN* : « LAN » en italique, plus petit, jaune sur fond foncé, dégradé de gris sur fond clair.

## Tuto en quatre langues (2026-12-01, sans changement de version)

- Tuto classé par langue : `docs/tuto/fr/`, `en/`, `de/` (vouvoiement), `es/`, page `ic7300mk2.html` dans
  chacun, avec un choix de langue en haut. Libellés du poste toujours en anglais ; termes repris des catalogues de
  l'application (Transceiver, TOT des Transceivers, Verbinden, transceptor, Conectar).
- Style et écrans du poste communs : `docs/tuto/commun/tuto.css` et `docs/tuto/commun/ecrans.js`. Un écran corrigé
  l'est pour les quatre langues.
- L'ancienne adresse `docs/tuto/reglage-ic7300mk2.html` renvoie vers la version française.

## Images de la fiche Google Play (2026-12-01, sans changement de version)

- Captures du S25 (0.8.9, IC-7300MK2 connecté, aucun identifiant visible) rangées selon fastlane :
  `fastlane/metadata/android/en-US/images/phoneScreenshots/` (anglais, fiche par défaut) et `fr-FR/` (français).
- Image de présentation 1024 × 500 : `fastlane/metadata/android/en-US/images/featureGraphic.png` (icône, nom,
  slogan, capture Station). L'image d'ouverture n'est pas reprise : logo ICOM, écran d'openRemoteTRX, postes non
  essayés.
- À corriger plus tard : bouton « PAYS : Pays » coupé sur deux lignes (Spectre) ; le journal garde la langue
  d'origine de ses messages après un changement de langue.

## 0.9.0 du 2026-12-08 : renommage en openRemoteICOM

- Nom public **openRemoteICOM** (sans « LAN »), à la place d'openRemoteTRXlan. L'application avec station garde
  son nom, openRemoteTRX : les liens « Aller plus loin », la voiture et la console renvoient toujours vers elle.
- Paquet Android et `applicationId` : `com.rfdiy.openremoteicom` (nouvelle fiche Google Play). Les sources Kotlin
  sont déplacées en conséquence ; `rootProject.name` = `openRemoteICOM`.
- Écran Station : nom en une seule couleur, le « LAN » jaune disparaît ; tuto (4 langues) : style `.lanm` retiré.
- Adresse GitHub dans les textes : `github.com/Bob56fr/openRemoteICOM` (dépôt existant à renommer, GitHub
  redirige l'ancienne adresse).
- Images renommées `docs/images/icone-openremoteicom.png` et `logo-openremoteicom.png`, mais leur contenu porte
  encore l'ancien nom, comme l'image de présentation et les captures de la fiche : à refaire.
- Inchangés : les chemins des machines (`C:\dev\openRemoteTRXlan`, `C:\dev\cles\openRemoteTRXlan`) et les
  entrées précédentes de cet historique.

## 0.9.1 du 2026-12-08 : nouvelle image d'ouverture

- Image fournie par l'utilisateur (600 × 600, nom openRemoteICOM) : source `docs/images/logo-openremoteicom.png`,
  dans l'application `splash.webp` (WebP qualité 90, sans agrandissement).
- Ne pas la reprendre telle quelle pour la fiche Google Play : écran d'openRemoteTRX et postes non essayés
  (IC-7610, 7760, 7850, 7851).

## 0.9.2 du 2026-12-08 : nouvelle icône

- Icône fournie par l'utilisateur (pylône, globe, badge « ICOM ») : source `docs/images/icone-openremoteicom.png`.
- Icône adaptative : dessin pris dans le cadre arrondi, fondu dans le fond selon l'écart de couleur (la carte
  sombre disparaît), posé dans la zone sûre ; fond #001230 (couleur de la carte de la nouvelle icône).
- Google Play : `docs/images/icone-play-512.png` (pleine page, Google arrondit lui-même) ; image de présentation
  refaite avec la nouvelle icône et le nom openRemoteICOM (même police, Segoe UI Bold, slogan et capture gardés).
