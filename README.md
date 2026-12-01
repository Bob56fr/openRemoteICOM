# openRemoteTRXLan

**Take control of your Icom transceiver from your Android phone or Android Auto — directly over the network, with no
computer at the station.**

openRemoteTRXLan speaks Icom's network protocol (the one used by RS-BA1) to an Icom transceiver that has an Ethernet
or Wi-Fi port: CI-V control, receive and transmit audio, spectrum scope, DX Cluster spots. Use it on your home network,
or from anywhere through your own VPN (for example WireGuard on your internet box).

*Version française plus bas.*

## Status

- Tested on the **IC-7300MK2**. Other Icom network radios (IC-705, IC-9700, IC-7610, IC-905…) use the same protocol
  and are planned, not yet tested.
- Not yet on Google Play: build it from source (see below).
- Languages: English, French, German, Spanish, Brazilian Portuguese, Japanese (not yet reviewed by native speakers:
  advice welcome in [this discussion](https://github.com/Bob56fr/openRemoteTRXLan/discussions/1)).

## Transmit safety

Safety comes first. Among other rules:

- PTT is a toggle, never a press-and-hold; the first command at every (re)connection is "PTT off".
- An application time-out timer (60 s by default, 30 to 150 s), with a beep 10 s before and a countdown.
- Audio watchdog: no transmit audio for 500 ms means back to receive.
- Back to receive when the app goes to the background, the screen is locked, the network changes, a call comes
  in, or STOP is pressed (Android Auto is the only exception for background and locked-screen operation).
- Transmit bands are checked against the frequency **read back** from the radio; DATA modes are never offered.
- The transmit state is always read back from the radio, never assumed. When in doubt, the app does not transmit.

Without hardware at the station, the protections that depend on the radio itself are those of RS-BA1: set the
radio's own time-out timer. **You need an amateur radio licence to transmit. Try transmitting into a dummy load first.**

## Build

Android Studio (or JDK 17 or later and the Android SDK), then from `android/`:

```
gradlew :icomlan:test :logic:test :core:testDebugUnitTest :app:assembleDebug
```

Minimum Android 10.

## Support and translations

- Operator guide: [English](docs/operator-guide.md), [français](docs/guide-operateur.md)
- Privacy policy: [PRIVACY.md](PRIVACY.md)
- Website: <https://rf-diy.com>
- Questions, ideas, translation advice: [GitHub Discussions](https://github.com/Bob56fr/openRemoteTRXLan/discussions)
- Texts are in `android/logic/src/main/resources/i18n/` (`<domain>.<language>.json`, French is the reference).
  Corrections from native speakers are very welcome.

## Licence

Copyright (C) 2026 RF-DIY.COM

This program is free software: you can redistribute it and/or modify it under the terms of the **GNU Affero General
Public License** as published by the Free Software Foundation, either version 3 of the License, or (at your option)
any later version. It is distributed WITHOUT ANY WARRANTY; see [LICENSE](LICENSE).

Third-party components and their licences: [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

Icom, RS-BA1 and the names of Icom transceivers are trademarks of Icom Inc.; Yaesu is a trademark of Yaesu Musen
Co., Ltd. This project is independent and is neither affiliated with nor endorsed by them.

---

## En français

**Pilotez votre poste Icom depuis votre téléphone Android ou Android Auto, directement par le réseau, sans ordinateur
à la station.**

openRemoteTRXLan utilise le protocole réseau d'Icom (celui de RS-BA1) avec un poste Icom à port Ethernet ou Wi-Fi :
commandes CI-V, son en réception et en émission, spectre, spots du Cluster DX. Sur le réseau de la maison, ou de
partout par votre propre VPN (par exemple WireGuard sur la box).

- Essayé sur l'**IC-7300MK2** ; les autres postes réseau d'Icom suivront.
- Pas encore sur Google Play : compilation à partir des sources (voir *Build*).
- Sécurité d'émission d'abord : PTT en bascule, « PTT à 0 » à chaque connexion, TOT de l'application, chien de garde
  du son, retour en réception en arrière-plan ou écran verrouillé (sauf Android Auto), bandes vérifiées sur la
  fréquence relue, jamais de mode DATA. **Licence de radioamateur obligatoire pour émettre ; premiers essais sur
  charge fictive.**
- Guide de l'opérateur : [docs/guide-operateur.md](docs/guide-operateur.md) ; confidentialité : [PRIVACY.md](PRIVACY.md).
- Assistance : <https://rf-diy.com> et les [discussions GitHub](https://github.com/Bob56fr/openRemoteTRXLan/discussions).
- Licence : GNU AGPL v3 ou ultérieure, sans garantie ([LICENSE](LICENSE)) ; composants tiers :
  [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
