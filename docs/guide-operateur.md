# Guide de l'opérateur — openRemoteTRXLan

*English version: [operator-guide.md](operator-guide.md).*

openRemoteTRXLan pilote un poste Icom à port réseau directement depuis le téléphone, sans ordinateur à la
station. Ce guide dit comment le préparer, comment émettre en sécurité, et **ce qui se passe quand ça tourne mal**.

## 1. Ce qu'il faut

- Un poste Icom à port réseau. Essayé : **IC-7300MK2**. Les autres (IC-705, IC-9700, IC-7610, IC-905…) suivront.
- Un téléphone Android 10 ou plus récent.
- Le réseau de la maison, ou votre propre VPN pour y accéder de loin (WireGuard sur la box, par exemple).
- Une licence de radioamateur pour émettre. **Premiers essais sur charge fictive.**

## 2. Préparer le poste

1. Branchez le poste au réseau de la maison. Donnez-lui une adresse fixe, ou réservez-la dans la box.
2. Dans les réglages réseau du poste (voir son manuel, partie « réseau » / RS-BA1) : activez la commande à
   distance par le réseau et créez un compte (utilisateur et mot de passe). Le port de contrôle est 50001.
3. **Un seul logiciel à la fois** : RS-BA1, wfview ou une autre application connectée au poste doivent être
   fermés avant de vous connecter.

Le poste n'a pas besoin d'autre préparation : l'application vérifie le reste à la connexion.

## 3. Première connexion

1. Ajoutez le poste : adresse, compte, mot de passe. Le mot de passe est chiffré sur le téléphone.
2. À chaque connexion, la **première commande est « PTT à 0 »** : le poste repasse en réception s'il émettait.
3. L'application lit les réglages du poste et propose de corriger ceux qui empêchent d'émettre en sécurité, d'un
   appui :
   - source de modulation (DATA OFF MOD) sur **LAN** ;
   - VOX coupé ;
   - TOT du poste (Time-Out Timer) sur **3 min**.
4. Ces réglages sont **remis en partant**. La source de modulation n'est jamais laissée sur LAN : vous retrouvez
   celle d'origine (MIC + ACC par exemple), ou MIC si elle n'était pas connue.

## 4. Émettre

- Autorisez d'abord l'émission (cadenas). Après chaque connexion, elle est de nouveau verrouillée.
- Le **PTT est en bascule** : un appui pour émettre, un appui pour revenir en réception. Jamais en maintien.
- **STOP**, toujours visible, coupe l'émission tout de suite.
- **TOT de l'application** : 60 s par défaut, réglable de 30 à 150 s (Réglages). Bip 10 s avant, compte à rebours.
- En FM et en AM, la puissance est ramenée à **25 W** avant de passer en émission.
- L'émission est **refusée**, avec la raison affichée, quand :
  - la fréquence relue sur le poste est hors des bandes autorisées (Réglages > Bandes d'émission), ou illisible ;
  - le poste est en mode DATA (« Passer en USB » est proposé) ;
  - le TOT du poste est sur OFF ou illisible (correction proposée) ;
  - l'état du poste n'a pas pu être relu. **En cas de doute, pas d'émission.**

## 5. Ce qui fait revenir en réception

- STOP, second appui sur le PTT, fin du TOT de l'application ;
- plus de son du micro pendant 500 ms (chien de garde) ;
- l'application passe en arrière-plan, ou l'écran se verrouille (sauf en Android Auto) ;
- changement de réseau, appel entrant ;
- fréquence qui sort des bandes autorisées, passage en mode DATA, coupleur qui se désactive.

## 6. Les limites, mesurées (essai P0)

Sans matériel à la station, **certaines protections dépendent du poste lui-même**, comme avec RS-BA1.

| Cas | Ce que fait le poste |
|---|---|
| Téléphone tué, réseau coupé ou gelé pendant une émission | **Le poste reste en émission jusqu'à son propre TOT (3 min)**, puis coupe (mesuré le 2026-11-30). |
| Poste sans TOT (OFF) | L'application refuse d'émettre et propose de le régler. |
| Reconnexion après un arrêt brutal | Le poste peut refuser une nouvelle session pendant plusieurs minutes (jusqu'à plus de 10 min mesurées). |
| Réglage de menu par le réseau | Pris tout de suite et relu par l'application. |
| RS-BA1 | Met lui aussi DATA OFF MOD sur LAN à la connexion et remet la valeur d'origine en partant. |

Les essais d'émission de l'application, sur charge fictive : retour en réception relu **0,5 à 0,6 s** après la
coupure du micro ; en FM, puissance ramenée à 25 W et relue **avant** le passage en émission.

**Donc** : gardez le TOT du poste à 3 min, et pour un usage sérieux en mobilité, préférez une station
(openRemoteTRX, gratuit), dont la sécurité ne dépend ni du téléphone ni de la 4G.

## 7. En voiture (Android Auto)

- Branchez le téléphone : l'écran de la voiture offre PTT, STOP, cadenas et favoris.
- Seul Android Auto permet d'émettre écran verrouillé ou application en arrière-plan.
- En conduite, le PTT de l'écran du téléphone est désactivé : émettez par l'écran de la voiture, les touches du
  volant ou un bouton Bluetooth.

## 8. Cluster DX

Réglages > Cluster DX : vos indicatifs (radioamateur, cibiste), les serveurs, les filtres. Pendant la liaison avec
le poste, le téléphone reçoit les spots et les place sur le waterfall ; un toucher fait le QSY (jamais en mode
DATA, jamais pendant une émission).

## 9. Onglet Audio

- Roger bip à la fin voulue d'une émission (jamais sur un retour de sécurité).
- Niveau du son reçu (téléphone), niveau de modulation LAN (poste), squelch sur le son LAN.
- **Rediffusion du son reçu** : enregistrez la réception (au plus le TOT moins 5 s), puis renvoyez-la en émission,
  par une émission normale (cadenas, bandes, TOT). Fin de l'enregistrement = STOP. Vérifiez que la retransmission
  est permise par votre réglementation.

## 10. Loin de la maison

Utilisez **votre propre VPN**. Ouvrir les ports du poste sur Internet est déconseillé : le protocole d'Icom ne
chiffre ni le compte ni le son.

## 11. Assistance

Réglages > Assistance : <https://rf-diy.com> et les discussions GitHub
(<https://github.com/Bob56fr/openRemoteTRXLan/discussions>).
