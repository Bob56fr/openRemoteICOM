# openRemoteICOM : cahier des charges v2

Version 2.1 du 2026-11-30. La v1 a été écrite dans la conversation openRemoteTRX qui a mené l'étude (comparaison avec openRemoteTRX et wfview). La v2 intègre la relecture faite au démarrage du dépôt openRemoteICOM ; la v2.1, les décisions de l'utilisateur (§ 14).

Langue de travail : français. Réponses concises, avis honnêtes : signaler tout problème technique ou de sécurité plutôt que d'approuver par défaut.

### Changements depuis la v1

- **Protocole recodé entièrement** à partir de notre propre description (`docs/protocole-icom-lan.md`), sans traduire wfview : tout le dépôt est en AGPL, sans exception (§ 4).
- **Philosophie de sécurité clarifiée** : les limites qui dépendent du poste sont les mêmes que pour RS-BA1 ; on les mesure et on les annonce, elles ne bloquent pas le projet. Les protections propres au téléphone restent toutes (§ 6).
- **Réglages du poste à la connexion** par le CI-V réseau, comme le fait RS-BA1, dont le TOT du poste réglable d'un appui (§ 7).
- **Android Auto reste dans le projet**, ajouté dès que les tests de sécurité de l'application passent (§ 9, lot L6).
- **Look and feel d'openRemoteTRX repris** (§ 3).
- L'essai P0 devient un **essai de mesure**, plus un GO / NO-GO (§ 10).
- Nouveaux cas : chien de garde du son, émission déclenchée ailleurs (façade, USB).
- Ports ouverts sur la box : **permis après acceptation explicite** (décidé).
- v2.1 : **application totalement indépendante** d'openRemoteTRX. L'interface est importée une seule fois puis dégraissée ; aucun lien ne reste entre les deux dépôts (§ 3). Toutes les décisions du § 14 sont prises.
- v2.1 : essai P0 : le poste reste en émission jusqu'à son TOT quand le client disparaît ; plafond de puissance en FM / AM (§ 6.2, règle 4 bis).
- v2.1 : **phonie en USB, LSB, AM, FM ordinaires** (`DATA OFF MOD` sur LAN) ; modes DATA retirés du choix des modes, affichés seulement si le poste y est déjà (§ 7, § 9).

---

## 1. Objet

Une application Android qui pilote **directement** un poste Icom à port réseau (Ethernet ou Wi-Fi) en utilisant le protocole réseau d'Icom, celui de RS-BA1. Il n'y a **aucun ordinateur à la station** : ni PC, ni Raspberry Pi, ni Hamlib.

Positionnement décidé avec l'utilisateur :
- **Produit d'appel « presque plug & play »** pour les possesseurs d'Icom à port réseau. On installe l'application, elle vérifie et corrige les réglages du poste, et c'est prêt.
- **Usage prévu** : le réseau local, ou l'extérieur par le **VPN de la box** (WireGuard). Ouvrir les ports de la box reste possible, après acceptation explicite (§ 8).
- **Niveau de sécurité : celui de RS-BA1**, pas plus, pour ce qui dépend du poste. On ne peut pas faire mieux sans matériel à la station. On le dit clairement à l'opérateur, on l'invite à tester, et on lui indique openRemoteTRX pour un usage sérieux.
- **Android Auto** est prévu, mais openRemoteTRX (avec station) reste la référence pour la voiture et la mobilité : sa sécurité ne dépend ni du téléphone ni de la couverture 4G.
- **Montée naturelle vers openRemoteTRX** pour qui veut la voiture en toute sécurité, les visiteurs, la sécurité indépendante ou un poste d'une autre marque. Même look and feel, même vocabulaire au départ (§ 11).
- **Application totalement indépendante** : son propre dépôt (public), son propre paquet Android, sa propre fiche Google Play, gratuite comme openRemoteTRX. Aucun code ni module partagé avec openRemoteTRX : les deux projets mènent leur vie.

Nom public : **openRemoteICOM** ; paquet Android : `com.rfdiy.openremoteicom` (décidé ; renommé le 2026-12-08, ancien nom openRemoteTRXlan, paquet `com.rfdiy.openremotetrxlan`).

## 2. Postes visés

- **v1** : Icom **IC-7300MK2**, le poste de l'utilisateur. Sa fiche wfview porte `HasLAN=true`.
- **Ensuite** (même protocole, d'après wfview) : IC-705, IC-9700, IC-7610, IC-905, IC-785x, IC-7760 ; IC-R8600 en réception seule.
- **Hors v1** : Yaesu LAN (FTX-1, FT-710, protocole décodé par wfview), Kenwood LAN (TS-890S, en TCP). Prévoir dès le départ une couche de transport qui ne suppose pas Icom partout, sans rien coder pour ces marques.
- **Aucun code propre à un modèle** dans la logique ni l'interface. Ce qui diffère d'un modèle à l'autre (adresse CI-V, plages, réglages à vérifier à la connexion et leurs commandes, échelles des mesures, présence du spectre) va dans des **fichiers de données par modèle**, comme `trxstation/rigspec/models/*.toml` d'openRemoteTRX.

## 3. Import de l'interface d'openRemoteTRX (dépôt `C:\dev\openRemoteTRX`, public)

**Le look and feel est repris tel quel au départ** : mêmes écrans, mêmes onglets, mêmes couleurs, mêmes gestes, même vocabulaire. Un utilisateur qui passe de l'un à l'autre ne doit rien réapprendre.

C'est le code du même auteur : la copie est libre, sans question de licence.

### 3.1 Méthode : import unique, puis dégraissage

1. **Import en une fois** de `android/app`, `android/logic` et `android/core` d'openRemoteTRX, à un commit noté dans `docs/historique.md` (point de départ prévu : `ee8d316c`, application 0.99.1 du 2026-11-30). Le commit noté sert seulement de mémoire, pas de dépendance.
2. **Renommage** du paquet `com.rfdiy.openremotetrx` en `com.rfdiy.openremoteicom` dans tout le code importé.
3. **Dégraissage** : suppression de tout ce qui ne sert pas ici (§ 3.3), puis compilation sur tour radio ; c'est le compilateur qui montre ce qui reste à recâbler. Plus sûr que de choisir les fichiers un par un.
4. **Recâblage** sur `RigState` / `RigCommands` (§ 3.4).
5. Les tests de `:logic` qui portent sur du code gardé sont gardés et doivent passer.

### 3.2 Indépendance après l'import

- **Aucun lien** avec openRemoteTRX après l'import : pas de sous-module, pas de module partagé, pas de dépendance Gradle, pas de chemin vers `C:\dev\openRemoteTRX` dans la compilation.
- Une correction faite plus tard dans openRemoteTRX n'est **pas** reportée automatiquement. Si l'utilisateur la veut ici, elle est refaite dans ce dépôt comme une modification ordinaire.
- Les deux interfaces pourront diverger : c'est accepté.
- Catalogues de langues et glossaire : copiés, puis maintenus ici.

### 3.3 Ce qu'on garde, ce qu'on enlève

Fichiers à garder (puis adapter), dans `app/` :
- `RigScreen.kt`, `RigScope.kt`, `StationTab.kt`, `SpectreTab.kt`, `MemoriesTab.kt`, `SettingsTab.kt`, `RigParts.kt`, `RigWidgets.kt`, `RigDialogs.kt`, `Chips.kt`, `FilterViews.kt`, `AppTheme.kt` ;
- `BigPttButton.kt` (gros PTT rond), `DrivingScreen.kt` (mode conduite), `TabletLayout.kt`, `HfScopeView.kt` (spectre HF), `AudioWaterfallView.kt`, `HelpPopup.kt`, `RigTotDialog.kt` (TOT du poste).

De `android/logic/` (Kotlin pur, testé) :
- `Radio.kt`, `Controls.kt`, `Filters.kt`, `Format.kt`, `Favorites.kt`, `FreqHistory.kt`, `HfScope.kt`, `Indicators.kt`, `PttView.kt`, `BigPtt.kt`, `Driving.kt`, `Car.kt`, `Voice.kt` (commande vocale), `MediaKeys.kt`, `HeadsetMic.kt`, `Beeps.kt`, `VoiceEq.kt` / `VoiceDsp.kt`, `Help.kt`, `Tr.kt` + catalogues `src/main/resources/i18n/` (FR, EN, DE, ES), `CbDivisions.kt`.

De `android/core/` : `RigAutoService.kt` / `RigMedia.kt` (Android Auto, session média), `AppLang.kt`, `CwSidetone.kt` (plus tard).

À **enlever** (fonctions propres à la station, hors projet § 9) : `RigSession.kt`, le paquet `protocol`, et tout ce qui touche à la station, aux visiteurs, à la diffusion, au superviseur, au monitoring, à FreeDV, au réveil réseau, aux mises à jour de la station, aux rapports de problème vers la station, par exemple `StationScreen.kt`, `HostViews.kt`, `FriendsViews.kt`, `PresenceViews.kt`, `DiffusionDialog.kt`, `FreeDvDialog.kt`, `MonitoringScreen.kt`, `UpdatesViews.kt`, `WolViews.kt`, `NetViews.kt`, `PowerViews.kt`, `SpatialDialog.kt`, `SelcallPanel.kt`, `BreizhDialog.kt`, `QrRead.kt` et leurs logiques (`Diffusion.kt`, `FreeDv*.kt`, `HostHealth.kt`, `Link.kt`, `NetUi.kt`, `PresenceUi.kt`, `Wol.kt`, `Power.kt`, `Breizh.kt`, …). La liste exacte est arrêtée au lot L3 et notée dans `docs/historique.md`. `CwTab.kt` est mis de côté pour la CW (plus tard).

### 3.4 Branchement

Dans openRemoteTRX, 14 fichiers de `app/` dépendent de `RigSession` ou du paquet `protocol` (27 occurrences), et 21 fichiers de `logic/` importent `protocol` ou `core` (58 occurrences), relevé du 2026-11-30. Les types du paquet `protocol` qui servent encore (mode, filtre, mesures, …) sont **réécrits dans `:logic`**. Les écrans se branchent sur une **interface d'état du poste** (`RigState`, lecture seule) et une **interface de commandes** (`RigCommands`), implémentées par la logique Icom LAN.

À relire aussi dans openRemoteTRX : `CLAUDE.md` (règles de sécurité d'émission, pièges Android, Gradle, Bluetooth, Android Auto, Google Play), `docs/android-cahier-des-charges.md`, `docs/android-auto.md`, `docs/tot-poste-cahier-des-charges.md` (lecture CI-V du TOT de l'IC-7300MK2 : `1A 05 00 32`), `docs/i18n-glossaire.md`.

## 4. Protocole réseau Icom : recodé entièrement

**Règle : aucun code n'est traduit d'un autre logiciel.** On écrit d'abord `docs/protocole-icom-lan.md` avec nos propres mots (paquets, champs, séquences, délais), puis on code **à partir de ce document**. Le format d'un protocole n'est pas protégé par le droit d'auteur ; le code qui le met en œuvre l'est. Tout le dépôt reste ainsi en AGPL-3.0-or-later, sans fichier sous une autre licence.

Sources pour **comprendre** (lecture seule, jamais de copie ni de traduction ligne à ligne) :
- **wfview** (https://github.com/wf-group/wfview, GPLv3, v3.0-beta5 du 2026-11-27) : `src/radio/icomudpbase.cpp` (session, relances des paquets perdus), `icomudphandler.cpp`, `icomudpcivdata.cpp` (canal CI-V), `icomudpaudio.cpp` + `lancodecs.cpp` (son), `icomscopeframeassembler.cpp` (spectre), `icomserver.cpp` (côté serveur, utile pour comprendre ce que doit faire le **faux poste**), `rigs/IC-7300MK2.rig`, `docs/REMOTE_TRANSPORT.md`.
- **kappanhang** (nonoo, Go, écrit pour l'IC-705) : implémentation d'origine, plus courte, pratique pour comprendre. Licence MIT (vérifiée le 2026-11-30). Seule donnée reprise telle quelle : la table de masquage du mot de passe, avec sa mention de licence MIT.
- D'après ces sources, trois flux UDP : **50001** contrôle (connexion, identifiants, maintien de la session), **50002** CI-V, **50003** son. À confirmer et documenter au lot L0.

**Captures de référence.** Une capture Wireshark d'une session wfview ↔ IC-7300MK2 (connexion, réception, émission sur charge fictive, déconnexion, réglages de menu) est gardée dans `docs/captures/` (sans le mot de passe en clair : capture faite avec un mot de passe d'essai, changé ensuite). Elle sert de comparaison quand notre code ne se comporte pas comme prévu : numéros de séquence, relances, renouvellement du jeton, rythme du son. Capture permise pour l'interopérabilité (directive UE 2009/24, art. 6) ; on ne touche jamais au logiciel Icom.

**RS-BA1** : l'utilisateur en a la licence. Il n'est pas nécessaire au départ ; une capture RS-BA1 ↔ poste est **demandée à l'utilisateur** si un point reste douteux (par exemple la séquence exacte des réglages de menu, ou un comportement où wfview diffère d'Icom). Wireshark (avec Npcap) est installé par l'utilisateur sur tour radio ; les captures se lancent ensuite par ssh avec `tshark`.

Ce qu'on accepte en recodant : les détails que wfview a réglés au fil des années seront à retrouver. D'où les **essais tôt sur le vrai poste** (lot L1) et pas seulement contre le faux poste, qui est écrit à partir de la même compréhension que notre client.

## 5. Architecture de l'application

- `:icomlan` : Kotlin JVM **pur**, sans Android. Paquets, session, relances, canaux CI-V / son / spectre, codecs, plus un **faux poste Icom LAN** (simulateur) pour les tests. Entièrement testable sur PC. Un petit **outil en ligne de commande** pour les essais contre le vrai poste.
- `:civ` (ou un paquet de `:icomlan`) : trames CI-V. Lecture et écriture de fréquence, mode, filtre, PTT, mesures, niveaux, spectre `27 00`, et réglages de menu `1A 05`. **Liste fermée** des commandes autorisées en écriture, avec, pour chaque réglage de menu, ses valeurs permises (données du fichier du modèle).
- `:logic` : état du poste (`RigState`), **sécurité d'émission** (§ 6), réglages à la connexion (§ 7), décisions, textes. Kotlin pur, testé.
- `:core` : service de premier plan unique qui possède la connexion (comme `RigService` d'openRemoteTRX), son Android (AudioTrack / AudioRecord, Bluetooth), Android Auto.
- `:app` : écrans Compose repris (§ 3).
- Reprendre les règles Gradle et Android notées dans le CLAUDE.md d'openRemoteTRX (Gradle 9.6+, AGP 9, entrées de test déclarées, etc.).

## 6. Sécurité d'émission

### 6.1 Principe

Il n'y a **pas de station** pour reprendre la main. On distingue deux familles de risques :

- **Ce qui dépend du poste** : retour en réception quand le réseau est coupé, quand le client disparaît ou se fige, respect du TOT du poste. C'est **le même comportement pour RS-BA1, wfview et nous** : on ne peut pas faire mieux sans matériel à la station. Ce n'est **pas bloquant** : on le mesure (essai P0, § 10), on l'annonce honnêtement à l'opérateur, on l'invite à tester chez lui et on lui indique openRemoteTRX pour un usage sérieux.
- **Ce qui dépend du téléphone** : Android qui tue ou endort l'application, passage Wi-Fi ↔ 4G, casque Bluetooth qui décroche, appel entrant, fil du son bloqué. RS-BA1 sur un PC y est beaucoup moins exposé : ces risques sont **les nôtres**. Les protections existent déjà dans openRemoteTRX et coûtent peu : **elles sont toutes gardées**.

### 6.2 Règles (à reprendre dans le CLAUDE.md du nouveau dépôt)

1. **PTT en bascule uniquement**, jamais en maintien. Aucune exception.
2. **Réception au démarrage et à chaque (re)connexion** : la première commande envoyée est « PTT à 0 ».
3. **TOT de l'application** : 60 s par défaut, réglable de 30 à 150 s dans les Réglages (décidé le 2026-12-01), bip 10 s avant la coupure, compte à rebours affiché. Il reste sous le TOT du poste (3 min, règle 4), qui ne sert que si le téléphone ou le réseau tombe.
4. **TOT du poste.** À la connexion, l'application lit le TOT du poste. S'il est sur OFF, ou illisible, l'émission est refusée et l'application propose **« Régler le TOT du poste à 3 min »** d'un appui (§ 7). C'est la seule protection qui marche quand le téléphone plante en pleine émission (décidé). **Mesuré à l'essai P0 (2026-11-30)** : application tuée en pleine émission → le poste abandonne la session réseau après 15 s environ mais **reste en émission jusqu'à son TOT**. Sur l'IC-7300MK2, ce TOT (menu « Time-Out Timer (CI-V) ») vaut au minimum 3 min ; 3 min est donc la valeur proposée, et une valeur plus longue déclenche un avertissement.
4 bis. **Puissance limitée dans les modes à porteuse (FM, AM).** Une émission abandonnée y garde une porteuse pleine pendant tout le TOT (en BLU, sans son, le poste n'émet presque rien). Avant chaque émission en FM ou en AM, l'application relit la puissance (`14 0A`) et, si elle dépasse le plafond du fichier du modèle, la ramène au plafond et l'affiche. Le manuel de l'IC-7300MK2 ne donne pas de chiffre (seulement « ne pas émettre longtemps en continu ») ; l'AM est déjà limitée à 25 W par le poste. Plafond décidé pour l'IC-7300MK2 : **25 W en FM** (l'AM est déjà à 25 W au plus). En BLU, pas de plafond : une émission abandonnée n'a plus de son, donc presque pas de puissance.
4 ter. **Bonne pratique dans le guide** : conseiller 50 W au plus en usage courant, et openRemoteTRX (sécurité indépendante du téléphone) pour qui veut la pleine puissance.
5. **Chien de garde du son** : si le son d'émission ne produit plus de trames pendant plus de 500 ms (micro perdu, fil du son bloqué alors que la session réseau reste vivante), l'application envoie « PTT à 0 ». C'est le cas le plus dangereux : le poste voit une session saine et reste en émission, avec une porteuse en FM ou en AM.
6. **Retour en réception immédiat** si l'application passe en arrière-plan sans être la session média active, si l'écran se verrouille hors mode autorisé, si le réseau change (Wi-Fi ↔ 4G), sur appel téléphonique entrant, ou sur STOP.
7. **Perte des réponses du poste** : seuils fixés **après** l'essai P0 (cas 7), pour ne pas couper sans cesse en 4G. Point de départ : arrêt du son d'émission à 1 s, « PTT à 0 » à 3 s, déconnexion au-delà. Quand le lien est vraiment mort, « PTT à 0 » n'arrive pas : c'est le délai du poste qui compte, et il est annoncé (règle 12).
8. **Bandes autorisées vérifiées dans l'application** sur la fréquence d'émission **relue** sur le poste (split et duplex compris, comme dans openRemoteTRX). Liste de bandes vide = réception seule. Une fréquence illisible = émission refusée. **Plan de bandes par région IARU** (1, 2 ou 3), déduit par défaut du pays du téléphone et modifiable dans les Réglages ; les règles nationales restent sous la responsabilité de l'opérateur. **Contrôle des fréquences désactivable** par l'opérateur (cibistes, autres services), confirmé une seule fois et gardé jusqu'à ce qu'il le réactive ; toutes les autres protections restent actives (décisions du 2026-12-01).
9. **État d'émission toujours relu sur le poste**, jamais supposé. Une émission déclenchée ailleurs (façade, USB par openRemoteTRX, autre logiciel) est affichée comme telle, avec STOP disponible.
10. **STOP** toujours visible ; il envoie « PTT à 0 » à l'appui.
11. **Fail-safe** : en cas de doute, ne pas émettre.
12. **Limites dites honnêtement** à la première connexion et dans le guide, avec les **délais mesurés** à l'essai P0 : « sans station, si le téléphone ou le réseau tombe en pleine émission, c'est le poste qui coupe, après N s ». Lien vers openRemoteTRX.
13. **Tests de panne obligatoires** contre le faux poste pour tout code qui peut activer le PTT : coupure réseau, paquets perdus, application tuée ou gelée, fil du son bloqué avec session vivante, TOT, perte du micro, reconnexion, émission déclenchée ailleurs.
14. **Mode conduite** repris d'openRemoteTRX : pas de PTT tactile en roulant ; Android Auto avec un PTT en bascule à état explicite.
15. Les essais d'émission se font **sur charge fictive uniquement**.

## 7. Réglages du poste à la connexion

RS-BA1 change les réglages du poste par le LAN ; le canal CI-V réseau donne accès aux mêmes menus que l'USB (`1A 05 …`). L'application fait de même, pour rester « presque plug & play ».

- À la connexion, l'application **lit** les réglages listés dans le fichier du modèle. Pour l'IC-7300MK2, au minimum : source de modulation en émission (`DATA OFF MOD` sur LAN), VOX, TOT du poste. Autres réglages éventuels à préciser au lot L0.
- **Phonie en modes normaux, pas en modes DATA.** Le poste choisit la source de modulation par deux menus : `DATA OFF MOD` (USB, LSB, AM, FM) et `DATA MOD` (USB-D, LSB-D, AM-D, FM-D). Avec `DATA OFF MOD` sur LAN, le poste module le son du réseau en USB, LSB, AM et FM ordinaires. Ce n'est pas une particularité du LAN : c'est ce réglage. openRemoteTRX passe par les modes DATA parce qu'il a choisi `DATA MOD = USB` pour garder le micro du poste en phonie. Ici, la phonie en modes normaux est **la règle** : c'est le vrai mode de l'opérateur (compresseur, largeurs d'émission de la phonie, VOX lié au mode).
- `DATA OFF MOD` sur LAN **coupe le micro de la façade** en phonie. D'où la remise des réglages d'origine à la déconnexion, cochée par défaut, et un rappel clair au premier réglage. D'après la fiche wfview de l'IC-7300MK2, il n'existe **pas** de valeur micro + LAN (valeurs : MIC, USB, ACC, MIC + USB, MIC + ACC, LAN) ; à confirmer sur le poste au lot L0.
- Si un réglage ne convient pas, un écran explique pourquoi et propose **« Corriger »** d'un appui (ou tout corriger d'un coup).
- L'application **garde les valeurs d'origine** et propose de les remettre à la déconnexion (case « remettre mes réglages en partant », cochée par défaut). Les valeurs d'origine sont gardées dans le téléphone, par poste, pour survivre à une coupure.
- Ces écritures font partie de la **liste fermée** du § 5 : chaque réglage, avec ses valeurs permises. Aucun autre menu n'est écrit.
- Chaque réglage corrigé est relu pour vérifier que le poste l'a pris.

## 8. Réseau, accès et identifiants

- **Par défaut** : réseau local et VPN de la box. Le guide montre pas à pas le serveur WireGuard des box courantes (Freebox d'abord).
- **Le protocole Icom n'est pas chiffré.** Commandes et son passent en clair ; le mot de passe ne serait que masqué par une table connue (à vérifier au lot L0).
- **Ports ouverts sur la box** (décidé) : jamais proposés ni configurés par l'application, mais permis. Si l'application détecte une connexion à une adresse publique sans VPN actif, elle affiche un avertissement explicite (pas de chiffrement, n'importe qui peut écouter, et avec le mot de passe, émettre avec ton indicatif) et demande une **acceptation explicite**, mémorisée par poste et révocable dans les réglages.
- Identifiants du poste stockés par l'**Android Keystore**, jamais écrits dans un journal ni un rapport.
- Une seule session réseau à la fois sur le poste (à confirmer au P0) : un message clair si le poste est déjà pris (RS-BA1, wfview).

## 9. Fonctions

**v1**
- Connexion au poste : adresse, compte, mot de passe ; recherche sur le réseau local si le protocole le permet.
- Vérification et correction des réglages du poste (§ 7).
- Fréquence, bandes, modes, filtres (FIL1/2/3 et largeurs), NR, NB, ATT, préampli, notch, squelch, AF / RF.
- **Modes proposés : USB, LSB, AM, FM** (et CW plus tard). Les modes DATA (USB-D, LSB-D, AM-D, FM-D) **ne sont pas proposés** dans le choix des modes. Si le poste est déjà dans un mode DATA (réglé en façade ou par un autre logiciel), l'application l'affiche tel quel, refuse l'émission et propose « Passer en USB » (ou LSB, AM, FM) d'un appui : en mode DATA, le son du réseau n'est pas forcément la source de modulation, et une émission FM-D sans son serait une porteuse vide.
- S-mètre, Po, TOS, ALC.
- Son reçu et voix émise (micro du téléphone, casque Bluetooth comme dans openRemoteTRX).
- PTT en bascule, gros PTT, STOP, compte à rebours du TOT.
- Spectre et waterfall du poste par le CI-V réseau.
- Mémoires et favoris dans le téléphone, historique des fréquences.
- Mode conduite et **Android Auto minimal** (repris), **ajoutés seulement quand tous les tests de sécurité de l'application passent** (§ 6.2, règle 13, et essais sur le téléphone du lot L4). Les limites (§ 6.2, règle 12) sont rappelées à la première utilisation en voiture, avec le lien vers openRemoteTRX.
- Quatre langues (FR, EN, DE vouvoyé, ES), mêmes catalogues et même glossaire.

**Plus tard**
- CW (manipulateur repris d'openRemoteTRX), allumage du poste depuis la veille si le protocole le permet, égaliseur et effets, Yaesu / Kenwood LAN, tablette, relais sans port ouvert.

**Hors projet**
- Visiteurs, diffusion, SDR, FreeDV, superviseur, monitoring, logiciels numériques sur PC (wfview le fait déjà), iOS.

## 10. Essai P0 : mesures, avant tout code

But : **mesurer** le comportement du poste pour écrire des textes honnêtes (§ 6.2, règle 12) et fixer les seuils (§ 6.2, règle 7). Ce n'est plus un GO / NO-GO : quel que soit le résultat, le projet continue, et les limites sont annoncées.

À faire sur **tour radio** avec wfview 3.0 (ou kappanhang) contre l'IC-7300MK2, **sur charge fictive**, sans écrire de code. Prévenir avant : un seul logiciel à la fois sur le poste (§ 13). On relève pour chaque cas le **temps de retour en réception**, en secondes, en regardant le poste et une mesure de Po :
1. Câble réseau du poste (ou Wi-Fi du client) coupé pendant une émission.
2. Client tué (processus arrêté) pendant une émission.
3. Client gelé (processus suspendu) pendant une émission.
4. TOT du poste réglé à 3 min : coupure à 180 s même si le client continue à envoyer le son ?
5. Reconnexion juste après : le poste revient-il en réception ? Accepte-t-il la session ?
6. Seconde connexion pendant une session : refusée ou prise de contrôle ?
7. Débit et qualité selon le codec et la fréquence d'échantillonnage (Icom n'a pas d'Opus : environ 64 kbit/s par sens en μ-law 8 kHz, environ 256 kbit/s en PCM 16 bits 16 kHz) ; essai par le VPN en 4G, durée et fréquence des trous de réception.
8. Allumage depuis la veille par le réseau : possible ?
9. Ce qui circule en clair (capture) : identifiants, son, commandes.
10. USB (openRemoteTRX sur minix-bzh) et LAN actifs en même temps : les deux commandent-ils ? Qui l'emporte pour le PTT ?
11. Réglages de menu (`1A 05`) écrits par le LAN : pris immédiatement ? gardés après extinction ?
12. Source de modulation : valeurs possibles de `DATA OFF MOD` et `DATA MOD` sur l'IC-7300MK2 (existe-t-il une valeur micro + LAN ?) ; émission en USB, LSB, AM et FM ordinaires avec `DATA OFF MOD` sur LAN ; comportement du micro de la façade.
13. **RS-BA1** (capture demandée à l'utilisateur) : RS-BA1 change-t-il `DATA OFF MOD` ou d'autres réglages à la connexion, et les remet-il à la déconnexion ?

Résultat : un tableau dans `docs/essai-p0.md`, repris tel quel dans le guide de l'opérateur.

## 11. Montée vers openRemoteTRX (marketing)

Décidé :
- **Message** : « Passe sur openRemoteTRX pour plus de fonctionnalités, et ça reste totalement gratuit. » (tutoiement en FR, EN, ES ; vouvoiement en DE, comme le reste des catalogues).
- Ce message est un simple **lien** vers la fiche Google Play ou le site d'openRemoteTRX : aucune dépendance technique.
- **Pas de menus grisés partout.** Une fonction affichée mais inutilisable frustre plus qu'elle ne donne envie, et oblige à garder dans l'application du code et des écrans qui ne servent pas.
- **Une entrée « Aller plus loin avec openRemoteTRX »** dans les réglages : un tableau comparatif court (sécurité indépendante du téléphone, voiture, visiteurs, autres marques, …) et le lien vers la fiche Google Play ou le site.
- **Trois ou quatre rappels en contexte**, là où la limite se fait sentir, une fois et sans insister : première utilisation en voiture, avertissement des ports ouverts, première connexion (limites de sécurité), choix d'un poste non Icom.
- Les textes restent factuels (« sans station, c'est le poste qui coupe après N s ; avec openRemoteTRX, la station coupe en … ») : c'est l'argument le plus fort, et il est vrai.

## 12. Lots

- **L0** : essai P0 (§ 10), captures de référence (§ 4) et `docs/protocole-icom-lan.md` (paquets, champs, séquences, réglages de menu, d'après les sources et les captures, rédigé avec nos propres mots).
- **L1** : `:icomlan` + faux poste + tests (session, relances, CI-V, son) sur PC. **Validation contre le vrai poste** avec l'outil en ligne de commande, en réception seule : connexion, lecture de fréquence et de mode, son reçu dans un fichier.
- **L2** : `:logic`, sécurité d'émission (§ 6), réglages à la connexion (§ 7), et tous les tests de panne.
- **L3** : import unique de l'interface d'openRemoteTRX, renommage, dégraissage, interfaces `RigState` / `RigCommands`, écrans branchés dessus (§ 3). Image de lancement `docs/images/logo-openremoteicom.png` affichée 3 s à l'ouverture (un toucher la passe) ; icône de l'application d'après `docs/images/icone-openremoteicom.png` (icône adaptative).
- **L4** : son (réception, émission, Bluetooth), chien de garde du son ; essais de panne sur le téléphone (application tuée, réseau changé, casque décroché, appel entrant), sur charge fictive.
- **L5** : spectre et waterfall.
- **L5 bis** (demandé le 2026-12-01) : **étalonnage du squelch dans l'application**, même principe qu'openRemoteTRX (menu 2.10 de sa console) : un assistant demande de mettre le squelch du poste sur 1, 2… 9 puis 9+10 (lu sur l'afficheur du poste) ; à chaque fois, l'application relit le réglage SQL (`14 03`, lecture seule : rien n'est écrit, aucune émission). Les 10 points sont gardés dans le téléphone, par poste ; ils placent le repère du squelch sur le S-mètre et affichent « S5,4 » (écrans repris : `hello.squelchCal`). Effacer l'étalonnage possible ; table par défaut de l'IC-7300MK2 dans le fichier du modèle si elle est connue.
- **L5 ter** (demandé le 2026-12-01) : **onglet Audio**. (1) **Roger bip** : bip de fin dans le son d'émission, joué avant le « PTT à 0 » à la fin VOULUE (second appui sur PTT, bouton du casque), jamais sur un retour en réception de sécurité (STOP, TOT, micro perdu, coupure) ; activé ou non, choix du bip. (2) **Niveau RX** : le poste n'offre pas de niveau de sortie AF pour le LAN (manuel CI-V : seulement USB `1A 05 00 70` et ACC `00 75`) ; gain appliqué dans l'application, avec limiteur. (3) **Niveau TX** : « LAN MOD Level » du poste (`1A 05 00 83`, 0 à 255), valeur gardée dans le téléphone, appliquée à la connexion, valeur d'origine remise en partant (§ 7). (4) Option : squelch sur le son LAN (« AF SQL », `1A 05 00 80`).
- **L6** : mode conduite et Android Auto, **commencé seulement quand L2 et L4 sont validés**. Dans Android Auto : icône de l'application et logo en pochette par défaut (`assets/pochettes/logo.jpg`).
- **L7** : Google Play (fiches en 4 langues, clé d'envoi hors dépôt), guide de l'opérateur (avec le tableau de l'essai P0), entrée « Aller plus loin » (§ 11).
- **L8** (demandé le 2026-11-30 ; fait AVANT L7, Google Play en dernier : décision du 2026-12-01) : **cluster** comme dans openRemoteTRX, radioamateurs ET cibistes, plusieurs serveurs. Ici, sans station, c'est **le téléphone** qui se connecte aux serveurs (telnet DX Cluster). Menus de saisie dans l'application : indicatif, liste des serveurs radioamateurs et CB (adresse, port, actif ou non), filtres. Spots sur le waterfall HF, liste des spots récents, état des serveurs : écrans repris de l'historique du dépôt (commit `ef97501`).

Chaque lot est validé par l'utilisateur avant le suivant.

## 13. Règles de travail (à reprendre dans le CLAUDE.md du nouveau dépôt)

- Toujours en français : réponses, commentaires, messages montrés.
- Un historique des étapes (`docs/historique.md`) ; version incrémentée à chaque étape ; commit (et push) à la fin de chaque étape, **seulement ses propres fichiers**.
- Tests et compilations lourdes sur le PC **tour radio** (`ssh chris@192.168.1.193`), jamais sur le PC de travail.
- Jamais d'émission réelle hors charge fictive ; jamais de test pendant une émission de la station du FTDX10 (`C:\ProgramData\trx-remote` sur tour radio : ne pas y toucher).
- Le poste de l'utilisateur sert aussi à openRemoteTRX (minix-bzh, USB) : **un seul logiciel à la fois** sur le poste ; prévenir avant un essai.
- **Aucun code copié ou traduit** d'un logiciel tiers (wfview, kappanhang, …) : on code à partir de `docs/protocole-icom-lan.md`.
- **Aucun lien avec openRemoteTRX** après l'import du lot L3 : pas de module partagé, pas de chemin vers son dépôt dans la compilation. Reprendre une correction faite là-bas = la refaire ici comme une modification ordinaire.
- Captures RS-BA1 : **demander à l'utilisateur** (il a la licence).
- En-tête SPDX dans chaque fichier de code : `AGPL-3.0-or-later`, `Copyright (C) 2026 RF-DIY.COM`.
- Vocabulaire : « T 0 » / « PTT à 0 » = retour en réception (jamais « Time Out ») ; jamais « mode sûr » dans un texte montré.

## 14. Décisions

Toutes prises le 2026-11-30 :
- Licence : **AGPL-3.0-or-later** pour tout le dépôt, protocole recodé sans traduction (§ 4).
- Ports ouverts sur la box : **permis après acceptation explicite**, mémorisée par poste et révocable (§ 8).
- Android Auto : **dans le projet**, ajouté après validation des tests de sécurité (lot L6).
- Look and feel : **celui d'openRemoteTRX** au départ (§ 3).
- Limites qui dépendent du poste : **annoncées, pas bloquantes** (§ 6.1).
1. Nom public **openRemoteICOM**, paquet `com.rfdiy.openremoteicom` (depuis le 2026-12-08 ; avant : openRemoteTRXlan).
2. Version minimale : **Android 10**.
3. Émission **refusée** quand le TOT du poste est sur OFF ou illisible, avec correction d'un appui.
4. Montée vers openRemoteTRX : **entrée dédiée et rappels en contexte** (§ 11), message « Passe sur openRemoteTRX pour plus de fonctionnalités, et ça reste totalement gratuit ».
5. Code d'openRemoteTRX : **importé une fois puis dégraissé**, aucun partage ni lien ensuite (§ 3).
6. Diffusion : **gratuite**, comme openRemoteTRX, en **application totalement indépendante** (sa propre fiche Google Play).
7. Dépôt **public** dès le départ.

8. Plafond de puissance en FM : **25 W** pour l'IC-7300MK2 ; guide : 50 W conseillés au plus, openRemoteTRX pour la pleine puissance.
