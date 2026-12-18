# CarteSignal

## 📥 Télécharger l'app (APK signé, prêt à installer)

👉 **Google Drive** : dossier [**version**](https://drive.google.com/drive/folders/1V1xclnnk41jXvM3mVqDaKMiemuyBvUsk) (dans le dossier CarteSignal) — **toutes les versions sont conservées** :

| Version | Fichier | Taille | SHA-256 | Lien direct |
|---|---|---|---|---|
| **1.9** (à jour) | `CarteSignal-1.9.apk` | 6 226 878 o | `89ee4bb08ebc1752cd89f36e24f52fdcee4b2d3c28eb1b87eb93d5749b798e3c` | [télécharger](https://drive.usercontent.google.com/download?id=1C9Jv9IC763j7P0IemuhVh1YXr1PE7flK&export=download&confirm=t) |
| 1.8 (archive) | `CarteSignal-1.8.apk` | 6 210 458 o | `0473f5b712f30eb0486ac130b14ba3f39a5d701736b982dcb380260146470e87` | [télécharger](https://drive.usercontent.google.com/download?id=1XpXwWUUKK_aLj3EmxPhwfkkhukriG7ns&export=download&confirm=t) |
| 1.7 (archive) | `CarteSignal-1.7.apk` | 6 210 426 o | `4047ec375bc634e223527bbc70e76e2bc2060fdd400aaba60747786926f53fd9` | [télécharger](https://drive.usercontent.google.com/download?id=1vwvvQ8ewjiKPL-9Svol6XkvBvTQimOq0&export=download&confirm=t) |
| 1.6 (archive) | `CarteSignal-1.6.apk` | 6 210 426 o | `af91d79b7ce5abfd7c2a4a23420fa5473b16e948c50d60fdd6e9290013c26b96` | [télécharger](https://drive.usercontent.google.com/download?id=12U868ph1bEfNS5Z5Eg56Wt8fe4ZyWASR&export=download&confirm=t) |
| 1.5 (archive) | `CarteSignal-1.5.apk` | 6 194 042 o | `eb944845d47f6a2c6dea6af128eacc7087432c6d16683e195afc2d6f605bb19d` | [télécharger](https://drive.usercontent.google.com/download?id=1KsHdMVsrcofVT2GxPrYuKB7B_T6Hdjwe&export=download&confirm=t) |
| 1.4 (archive) | `CarteSignal-1.4.apk` | 6 194 042 o | `049ea3c6ccb1dfa3f341bf7891cf8d787c3d924ab5083cbae141279837678f12` | [télécharger](https://drive.usercontent.google.com/download?id=1neBvWMhBwDsiVOKkcr32WkRRNFfpg07R&export=download&confirm=t) |
| 1.3 (archive) | `CarteSignal-1.3.apk` | 6 194 042 o | `489dba53b16cc45724c9342838e43bdd0885280e67778484ae21927c57ae4393` | [télécharger](https://drive.usercontent.google.com/download?id=1KyVLQpIpEbmP1gR1cyUsO527MzVtRAkw&export=download&confirm=t) |
| 1.2 (archive) | `CarteSignal-1.2.apk` | 6 177 626 o | `8f71dc0306280fabf2defd1cf839c55009fed6d0ec5dea68a97741024ad5f160` | [télécharger](https://drive.usercontent.google.com/download?id=1uPT6hvMJLiuN6wbIH14RmHyGjSPc0W5c&export=download&confirm=t) |
| 1.1 (archive) | `CarteSignal-1.1.apk` | 6 177 626 o | `eb3ef8e1524f332fa2ce44d7051bfaf5d956021ad9ae23421bbc13554e330dff` | [télécharger](https://drive.usercontent.google.com/download?id=1VysjnguFfE9_zFssK5m3sk6cSo3ZcbQf&export=download&confirm=t) |
| 1.0 (archive) | `CarteSignal-1.0.apk` | 5 863 843 o | `b2d6f7ced393a74c94627f02e71f745bd28c1cfab5f18d147f92419fc3dd6cc9` | [télécharger](https://drive.usercontent.google.com/download?id=1zau0XIrw5hMsXi2wfJFQVRha0NC7rbay&export=download&confirm=t) |

Autorise « Installer des applications inconnues » pour installer l'APK.

![CarteSignal — accueil clair](docs/screenshot_home_light.png) ![CarteSignal — accueil sombre](docs/screenshot_home_dark.png)

Application Android **100 % locale et hors connexion** qui crée **ta propre carte de couverture réseau cellulaire** autour de toi.

Design minimaliste (Jetpack Compose / Material 3), thème **clair/sombre automatique (système) ou manuel**, données stockées uniquement sur l'appareil (Room), cartes téléchargeables hors ligne (MBTiles + osmdroid), **mises à jour intégrées** depuis ton dépôt GitHub.

| | |
|---|---|
| ![session en cours](docs/screenshot_session.png) | ![détail d'une session](docs/screenshot_session_detail.png) |

## Les deux modes

| Mode | Déclenchement | Fréquence | Usage |
|---|---|---|---|
| **Session GPS** | manuel (bouton Démarrer / Terminer) | continu : GPS 1 s + échantillon toutes les 1–10 s | trajet précis et fiable |
| **Session Transport — manuel** | manuel, mode « Transport (métro/RER) » + choix de la ligne | échantillon toutes les 1–10 s, position **interpolée entre stations** | « ↓ arrivée » / « ↑ départ » à chaque station, le tronçon est tracé sur la carte (distance × temps) |
| **Session Transport — auto** | idem, sous-mode « Auto » | idem | détection **automatique** des stations quand le GPS se rafraîchit en gare (rayon 80 m) — mêmes calculs d'interpolation |
| **Continu** | interrupteur dans Réglages, reste actif | adaptatif : **5 min** en mouvement → jusqu'à **60 min** au repos (capteur « significant motion ») | couverture large, en arrière-plan |

## Ce qui est enregistré

- **Position GPS** (coordonnées, précision, vitesse)
- **Signal cellulaire** : technologie (5G, 4G+, 4G, 3G, 2G), barres, dBm, RSRQ, SNR, opérateur, MCC-MNC, CID/TAC, itinérance. **Détection 5G fiable** : une cellule NR connectée (NSA, comme l'icône 5G du téléphone) ou `dataNetworkType=NR` → 5G, même si l'ancre est en LTE — ne se trompe plus en « 4G+ » quand le téléphone affiche 5G.
- **Scans Wi-Fi** (SSID, BSSID, fréquence, niveau) toutes les 30 s en session
- **Scans Bluetooth BLE** (nom, adresse, RSSI, type) toutes les 60 s en session
- **Batterie** au moment de chaque point

## Ma position sur la carte

À l'ouverture, la carte affiche un **point bleu « tu es ici »** (position GPS en direct) et un bouton flottant permet de **centrer la carte** sur ta position.

## Transport (métro / RER d'Île-de-France)

Dans les tunnels le GPS ne passe pas : au démarrage d'une session, choisis **« Transport (métro / RER) »** puis ta ligne (métro M1–M14, RER A–E, Transilien — données embarquées, 100 % hors ligne). Deux sous-modes :
- **Manuel** : indique **« ↓ arrivée »** et **« ↑ départ »** à chaque station.
- **Auto** : quand le GPS se rafraîchit près d'une station (gare aérienne, rayon 80 m), l'arrivée/départ est **détecté automatiquement**.

Dans les deux cas, entre deux stations ta position est **interpolée le long de la ligne** (durée du tronçon × distance) et le tracé apparaît sur la carte. Si un fix GPS frais est disponible (quai aérien), il sert d'ancre.

## Multi-SIM / eSIM : filtre par opérateur

L'app lit les cellules de **tous les abonnements actifs** (SIM + eSIM) et enregistre l'opérateur de chaque échantillon. Au démarrage d'une session, l'**opérateur données actuel est détecté automatiquement** (modifiable manuellement). Dans la vue **« Sessions »** et le détail d'une session, des **puces d'opérateur** permettent de n'afficher que la qualité réseau d'un seul opérateur ; la vue « Tout » continue de tout montrer.

## Accessibilité : grandes polices

Toute l'interface utilise des tailles en `sp` (suivent la taille de police système) et des hauteurs flexibles (`heightIn`) : **polices normales et grandes cohabitent** (testé à fontScale 1.0 et 1.5).

## Fiche d'un point + vitesses

Toucher un **point sur la carte** (accueil ou détail de session) ouvre sa fiche complète : technologie, dBm/RSRQ/SNR, date, source, opérateur, MCC-MNC, cellule, position ± précision, itinérance, **vitesse**, batterie. Le détail de session affiche en plus **vitesse moyenne et max (km/h)** ; la session en cours affiche la vitesse actuelle.

## Les deux cartes

- **Vue « Sessions »** : trajets des sessions, tracés colorés par technologie — propre et fiable
- **Vue « Tout »** : sessions + points de la collecte continue — couverture plus large

Légende : 5G = vert émeraude, 4G+ = vert, 4G = ambre, 3G = orange, 2G = rouge, aucun = gris. Un appui sur un point affiche sa fiche détaillée.

## Onglet Sessions

Chaque session terminée : **kilomètres parcourus**, durée, nombre de points, signal moyen, technologie dominante, répartition par technologie, réseaux Wi-Fi et appareils Bluetooth croisés, tracé sur la carte, export **GeoJSON**.

## Cartes hors ligne

Onglet **Cartes** : « Télécharger une zone » est **prêt à l'emploi** (centre pré-rempli avec ta position GPS actuelle, bouton actif immédiatement) ; choisis un rayon 1–50 km, zooms 12–17 → tuiles OpenStreetMap écrites en **MBTiles local** ; la carte active s'affiche ensuite **sans aucune connexion**. Le téléchargement est **fiable** : 4 miroirs OSM en secours, progression en tuiles **et en Mo en direct** sur la carte, nombre d'échecs affiché, et erreur explicite (code HTTP) si aucune tuile n'est reçue.

## Thème clair / sombre

Réglages → Apparence : **Système** (suit automatiquement le thème de l'OS), **Clair** ou **Sombre** (forçage manuel).

## Mises à jour intégrées

Réglages → Mises à jour affiche la **version actuelle** et indique si l'app est **à jour** ou si une **mise à jour est disponible**.

Publication côté GitHub : à chaque release, mets à jour `update/version.json` (sur la branche main, en raw) et publie l'APK en release :

```json
{
  "versionCode": 2,
  "versionName": "1.1",
  "apkUrl": "https://github.com/USER/CarteSignal/releases/download/v1.1/app-release.apk",
  "sha256": "<empreinte sha256 de l'apk, optionnelle mais recommandée>",
  "notes": "Nouveautés…",
  "sizeBytes": 59000000
}
```

L'app télécharge l'APK (avec progression), **vérifie le SHA-256** si fourni, l'installe via le `PackageInstaller` système (autorise « sources inconnues » si demandé), puis **une fois l'installation vérifiée, supprime l'ancien APK téléchargé**. L'URL du JSON est modifiable dans les réglages.

## Mode « GPS pour l'OS » (session)

Réglages → active **« position fictive »** : pendant une session, ta position est poussée dans le fournisseur GPS de test d'Android.
> Android 6+ : à activer une fois dans *Options développeur → Application de position fictive → CarteSignal*.

## Permissions

Position fine (et arrière-plan pour le mode continu), notifications, Wi-Fi (NEARBY_WIFI_DEVICES), Bluetooth (BLUETOOTH_SCAN/CONNECT), installation de packages (mises à jour).

## Tests effectués (émulateur Android 15)

- Fausses positions GPS (`adb emu geo fix`) à Paris, Lyon, Marseille, Lille, Bordeaux → trajet tracé, **11 053,8 km** calculés en haversine
- Mode Transport manuel émulé sur la M1 (Château de Vincennes → Bérault → Saint-Mandé → Reuilly-Diderot) : 7 événements, 135 points, **4,06 km** interpolés (vérifié en base Room)
- Mode Transport **auto** émulé (fix GPS à Gare de Lyon puis Bastille) : 3 événements détectés automatiquement, **1,02 km** (vérifié en base Room)
- Téléchargement de carte testé : MBTiles valide, 200 tuiles PNG réelles écrites, bouton actif dès l'ouverture du dialogue (position pré-remplie), annulation propre (fichier partiel supprimé)
- fontScale 1.5 (grandes polices système) : écrans vérifiés sans débordement ; fontScale 1.0 : inchangé ; cibles des points de carte agrandies (36 dp)
- Tap sur un point de la carte (accueil) : fiche complète ouverte (vérifié émulateur : opérateur, MCC-MNC, position ±5 m, vitesse, batterie)
- Téléchargement : progression live « 40 / 3549 tuiles • 0,3 Mo » sur la carte, miroirs OSM, compteur d'échecs, erreur HTTP explicite si 0 tuile reçue
- Filtre opérateur : opérateur « T-Mobile » détecté auto au démarrage, enregistré sur la session (colonne operatorFilter), chips « Tous / T-Mobile » visibles en vue Sessions
- Point bleu « ma position » + bouton centrer vérifiés à l'ouverture de l'app
- Fausse intensité cellulaire (`gsm signal 25 2` via la console émulateur) → niveau de barres lu par l'app (le libellé de technologie 5G/4G/3G nécessite un vrai modem : l'émulateur n'expose pas le RAT via l'API publique, `allCellInfo` y est vide)
- Mode continu : alarme déclenchée, échantillons « BACKGROUND » enregistrés, intervalle ré-adapté
- Thème sombre auto (suivi système) + forçage manuel clair/sombre
- Session interrompue par kill du process → finalisée automatiquement au redémarrage

## Build

```bash
./gradlew :app:assembleDebug
```

- minSdk 29, targetSdk 35 — Kotlin 2.1 + Jetpack Compose (BOM 2025.02), Room (KSP), osmdroid 6.1.20
- Aucune dépendance Google Play Services : localisation via `LocationManager` système, fonctionne hors connexion

## Structure

```
app/src/main/java/com/cartesignal/app/
├── SignalMapApp.kt          # init osmdroid, canaux, graphe d'objets, mode de thème
├── data/                    # Room (sessions, échantillons, wifi, bt, cartes) + Repo + préférences
├── signal/                  # lecture cellule (TelephonyManager) + replis, couleurs des technos
├── scan/                    # scans Wi-Fi + Bluetooth BLE
├── loc/                     # LocationManager (GPS/réseau) + fournisseur GPS fictif (mock)
├── service/                 # SessionService (premier plan) + collecte de fond adaptative (alarme + capteur)
├── maps/                    # téléchargement de tuiles OSM -> MBTiles (hors ligne)
├── update/                  # mises à jour intégrées : check JSON, download + SHA-256, PackageInstaller, nettoyage
├── stats/                   # haversine, km, durées, agrégats
├── export/                  # GeoJSON + partage
└── ui/                      # Compose : Carte, Session, Sessions, Cartes, Réglages
```

## Sécurité & confidentialité

- `allowBackup="false"` : l'historique de localisation précise et les scans Wi-Fi/Bluetooth ne quittent jamais l'appareil (pas de sauvegarde cloud/adb).
- Composants non exportés (service, récepteurs, FileProvider à paths restreints) ; seul `BootReceiver` est exporté, sur le broadcast protégé `BOOT_COMPLETED`.
- Canal de mise à jour : **HTTPS obligatoire**, plafonds de taille (1 Mo pour le JSON, 300 Mo pour l'APK), vérification **SHA-256** si fournie, installation via `PackageInstaller` (Android exige la même signature que l'app installée), puis suppression de l'ancien APK après vérification.
- Tout le SQL passe par Room (requêtes paramétrées) ou `execSQL` à paramètres liés ; les noms de fichiers sont assainis.
- Aucune donnée envoyée ailleurs que : tuiles OSM (téléchargement de cartes) et le `version.json`/APK de mise à jour que tu configures.
