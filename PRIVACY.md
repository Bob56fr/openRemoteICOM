# Privacy policy — openRemoteTRXLan

*Last updated: 2026-12-01. Version française plus bas.*

openRemoteTRXLan is a free, open-source Android app (GNU AGPL v3) published by RF-DIY.COM. It controls an Icom
transceiver over your own network. **We collect no data.** There is no account with us, no advertising, no analytics,
no crash reporting and no server of ours.

## What stays on your phone

- The radios you add: network address, user name, and password. The password is encrypted with a key from the
  Android Keystore and is never stored in clear text.
- Your settings, memories, last frequencies per band and DX Cluster callsigns.
- The "Replay" recording (received audio) is kept in memory only, never written to a file, and is lost when the
  app is closed.
- App backup is disabled: this data is not copied to any cloud backup.

Uninstalling the app deletes all of it.

## What leaves your phone, and where it goes

- **Your radio**, at the address you entered (home network or your own VPN): commands, received audio, and your
  microphone audio **only while you transmit**. The Icom network protocol does not encrypt this traffic: use it on a
  network you trust, or through your own VPN.
- **DX Cluster servers** (only if you enable them, and only while the app is connected to your radio): the app
  connects to the servers listed in Settings > DX Cluster and sends the callsign you entered, as these servers
  require. Downloaded: DX spots, the `cty.dat` country file from country-files.com (every 7 days), and the
  clusterdx.org spot page for CB (if enabled). Those services have their own privacy policies.
- **Web links** (rf-diy.com, GitHub) open in your browser only when you tap them.

## Permissions

- Microphone: your voice, sent to your radio only while transmitting.
- Notifications and foreground service: keep the link with the radio alive and show its state.
- Network state, Wi-Fi state, wake lock: detect network changes (the app then returns to receive) and keep the link
  while the screen is off.
- Vibration: alerts (link lost, TOT warning).

## Contact

Questions: <https://github.com/Bob56fr/openRemoteTRXLan/discussions> or <https://rf-diy.com>.

---

# Politique de confidentialité — openRemoteTRXLan

*Mise à jour : 2026-12-01.*

openRemoteTRXLan est une application Android libre et gratuite (GNU AGPL v3), publiée par RF-DIY.COM. Elle pilote
un poste Icom par votre propre réseau. **Nous ne recueillons aucune donnée** : aucun compte chez nous, aucune
publicité, aucune mesure d'audience, aucun rapport de plantage, aucun serveur à nous.

## Ce qui reste sur votre téléphone

- Les postes que vous ajoutez : adresse réseau, nom d'utilisateur et mot de passe. Le mot de passe est chiffré par
  une clé du Keystore Android, jamais gardé en clair.
- Vos réglages, mémoires, dernières fréquences par bande et indicatifs du Cluster DX.
- L'enregistrement de la « Rediffusion » (son reçu) reste en mémoire, n'est jamais écrit dans un fichier et
  disparaît à la fermeture de l'application.
- La sauvegarde de l'application est désactivée : ces données ne partent dans aucune sauvegarde en ligne.

Désinstaller l'application efface tout.

## Ce qui sort de votre téléphone, et vers où

- **Votre poste**, à l'adresse saisie (réseau de la maison ou votre propre VPN) : commandes, son reçu, et le son de
  votre micro **seulement pendant l'émission**. Le protocole réseau d'Icom ne chiffre pas ces échanges : utilisez un
  réseau de confiance, ou votre propre VPN.
- **Serveurs du Cluster DX** (seulement si vous les activez, et seulement pendant la liaison avec le poste) :
  l'application se connecte aux serveurs de Réglages > Cluster DX et leur envoie l'indicatif saisi, comme ils
  l'exigent. Téléchargés : les spots, le fichier des pays `cty.dat` de country-files.com (tous les 7 jours) et la
  page des spots CB de clusterdx.org (si elle est activée). Ces services ont leur propre politique.
- **Liens** (rf-diy.com, GitHub) : ouverts dans votre navigateur seulement quand vous les touchez.

## Autorisations

- Micro : votre voix, envoyée à votre poste seulement pendant l'émission.
- Notifications et service au premier plan : garder la liaison avec le poste et montrer son état.
- État du réseau et du Wi-Fi, maintien de l'éveil : voir un changement de réseau (l'application repasse alors en
  réception) et garder la liaison écran éteint.
- Vibration : alertes (liaison perdue, fin du TOT).

## Contact

Questions : <https://github.com/Bob56fr/openRemoteTRXLan/discussions> ou <https://rf-diy.com>.
