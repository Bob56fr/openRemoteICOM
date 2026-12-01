# Google Play : construire, envoyer, remplir la Play Console

Lot L7. Paquet `com.rfdiy.openremotetrxlan` (ne jamais le changer). Application gratuite, sans publicité.

## Clé d'envoi (hors dépôt)

- Sur tour radio : `C:\dev\cles\openRemoteTRXlan\upload.jks` et `keystore.properties` (créés le 2026-12-01,
  RSA 4096, alias `upload`, valable 10 000 jours). **Jamais dans le dépôt** (`.gitignore` : `keystore.properties`,
  `*.jks`, `*.keystore`). Mot de passe : gardé par l'utilisateur dans son gestionnaire, nulle part ailleurs.
- Avec la signature des applications par Google Play (choix par défaut à la création de l'application), une clé
  d'envoi perdue se remplace depuis la Play Console : seule la clé d'envoi est chez nous.

## Construire le fichier à envoyer

Sur tour radio, sources envoyées comme d'habitude (`l1.tar` + `b3.cmd`) :

```
b3.cmd -PkeystoreProperties=C:/dev/cles/openRemoteTRXlan/keystore.properties :app:bundlePlay
```

Fichier : `android\app\build\outputs\bundle\play\app-play.aab` (vérifier : `jarsigner -verify` → « jar verified »).
Le numéro de version suit `versionName` : 0.8.9 → `versionCode` 809 (`app/build.gradle.kts`). Chaque envoi doit
avoir un numéro plus grand : changer `versionName` à chaque étape, comme d'habitude.

## Fiche (Présence sur le Store)

- Textes : `fastlane/metadata/android/<langue>/` (title, short_description, full_description) en fr-FR, en-US,
  de-DE, es-ES, pt-BR, ja-JP. Copier-coller dans la Play Console, ou envoyer avec fastlane `supply`.
- Langue par défaut de la fiche : **en-US** (le plus grand nombre d'opérateurs) ; les cinq autres en traductions.
- Icône 512 × 512 : d'après `docs/images/icone-openremotetrx-lan.png`. Image de présentation 1024 × 500 : `fastlane/metadata/android/en-US/images/featureGraphic.png`.
- Captures du téléphone (2 à 8) : `fastlane/metadata/android/<langue>/images/phoneScreenshots/` (en-US, fr-FR), prises sur le S25 (`adb exec-out screencap -p`), poste connecté, **sans
  identifiant visible** : Station, Spectre, Mémoires, Audio, Réglages, écran Android Auto (DHU).
- Catégorie : **Communication**. Coordonnées : site <https://rf-diy.com>, adresse e-mail du développeur.
- Politique de confidentialité : <https://github.com/Bob56fr/openRemoteTRXLan/blob/main/PRIVACY.md>.

## Contenu de l'application (formulaires de la Play Console)

- **Accès à l'application** : toutes les fonctions demandent un poste Icom à port réseau sur le réseau de
  l'examinateur. Dire qu'il n'y a pas de compte chez nous ; l'application s'ouvre et ses écrans se parcourent sans
  poste (Réglages, Audio, Assistance). Joindre une courte vidéo de l'application connectée au poste.
- **Annonces** : aucune.
- **Classification du contenu** : utilitaire de communication, aucune violence, aucun achat, pas de discussion
  entre utilisateurs dans l'application → classement tout public attendu.
- **Public cible** : 18 ans et plus (licence de radioamateur pour émettre) ; pas destinée aux enfants.
- **Sécurité des données** :
  - Données collectées : **aucune**. Données partagées : **aucune**.
  - Le son du micro part seulement vers le poste de l'utilisateur, à l'adresse qu'il a saisie, pendant
    l'émission : ce n'est pas une collecte par le développeur.
  - L'indicatif envoyé aux serveurs du Cluster DX choisis par l'utilisateur, à sa demande : transfert voulu par
    l'utilisateur vers un service de son choix.
  - Chiffrement en transit : **non** pour le poste (le protocole Icom ne chiffre pas ; le dire), sans objet sinon.
  - Suppression : désinstaller l'application efface tout ; aucune donnée chez nous.
- **Services au premier plan** (déclaration demandée par Google) :
  - `microphone` : la voix de l'opérateur part vers le poste pendant l'émission, y compris écran éteint en
    Android Auto (conduite) ; le micro est fermé hors émission.
  - `mediaPlayback` : le son reçu du poste est joué en continu (écoute de la station), et Android Auto pilote
    l'application comme un lecteur multimédia.
  - Joindre une vidéo courte de chaque usage (liaison, émission sur charge fictive, Android Auto).
- **Android Auto** : à activer dans Paramètres avancés > Facteurs de forme ; examen à part par Google (application
  multimédia). L'écran de la voiture n'offre que PTT, STOP, cadenas et favoris.

## Avant chaque envoi

1. Tests et `bundlePlay` sur tour radio, sans erreur.
2. Essai sur le S25 de la même version (`assembleRelease` signé ou `assembleDebug`).
3. Entrée dans `docs/historique.md`, version incrémentée, commit et poussée.
4. Envoi d'abord en **test interne**, puis production une fois validé par l'utilisateur.
