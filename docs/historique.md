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
