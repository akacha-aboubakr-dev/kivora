<p align="center"><img src="docs/logo.svg" width="96" alt="Kivora logo"></p>

<h1 align="center">Kivora</h1>

<p align="center">
  Un lecteur IPTV rapide et moderne pour Android TV : M3U et Xtream Codes, classement intelligent des chaînes, films et séries, interface inspirée de Stremio.<br>
  <a href="README.md">English</a>
</p>

<p align="center">
  <a href="https://github.com/OWNER/REPO/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/OWNER/REPO/actions/workflows/ci.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-F43F5E"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android%20TV-8.0%2B-F43F5E">
</p>

> **Kivora est uniquement un lecteur.** Il ne contient aucune chaîne, liste ni flux. N'ajoutez que des sources que vous avez le droit d'utiliser.

<!-- Add screenshots to docs/screenshots/ and show them here, e.g.
<p align="center"><img src="docs/screenshots/home.png" width="48%"> <img src="docs/screenshots/live.png" width="48%"></p> -->

## Points forts

- **Sources :** M3U / M3U8 (URL, fichier local, « ouvrir avec »), Xtream Codes (vérification du compte, expiration, connexions max), plusieurs sources à la fois, guide XMLTV (brut ou gzip).
- **TV en direct :** dossiers avec détection automatique du pays et de la qualité, **dossiers favoris** (affichés par défaut), tri des dossiers (ordre du fournisseur, A-Z, personnalisé), fusion des doublons SD/HD/FHD/4K, favoris, groupes personnalisés, masquer / renommer / renuméroter, verrou PIN, saisie du numéro, bandeau d'info avec programme en cours et suivant.
- **Guide TV :** grille de 30 h, replay (catch-up Xtream et modèles M3U), rappels, enregistrement planifié ou immédiat.
- **Films et séries :** vue Découvrir avec *reprendre*, *sorties récentes* et *derniers ajouts*, puis filtres (genre, note, année, tri) ; reprise, vu / non vu, compte à rebours de l'épisode suivant, passer l'intro, titres similaires. Affiches, synopsis, casting et bandes-annonces via TMDB.
- **Recherche par écran :** chaque écran ne cherche que son contenu (chaînes dans TV, films dans Films, séries dans Séries), avec recherche vocale.
- **Lecteur :** Media3 / ExoPlayer, choix audio / sous-titres / qualité, formats d'image, vitesse, minuteur de veille, reprise automatique avec bascule m3u8 <-> ts, image dans l'image, lecteur externe, multi-écran (jusqu'à 4 chaînes), pause et retour arrière sur le direct.
- **Bibliothèque protégée :** une réponse vide ou tronquée du serveur ne remplace jamais une bibliothèque qui fonctionne, les sources sont sauvegardées et restaurées, et Réglages > Diagnostic montre ce qui s'est passé.
- **Et aussi :** profils avec favoris et progression séparés, profil enfant, filtre contenu adulte, sauvegarde / restauration, interface en français et en anglais.

## Installation

Téléchargez l'APK depuis la [dernière release](../../releases/latest) et installez-le (clé USB, appli *Downloader*, ou `adb install`). Android 8.0 (API 26) ou plus récent.

## Premiers pas

1. Ouvrez Kivora et ajoutez un compte **Xtream** ou une liste **M3U**.
2. Un écran de progression montre l'import (téléchargement, lecture, classement). L'appli se débloque à la fin, ou affiche l'erreur avec *Réessayer*.
3. *(Optionnel)* Réglages > Système > **Clé TMDB** : collez votre propre clé pour obtenir affiches, synopsis et casting. Gratuite sur [themoviedb.org](https://www.themoviedb.org/settings/api). La clé reste sur votre appareil.

## Compiler depuis les sources

Prérequis : JDK 17, Android SDK 35 (Android Studio Ladybug ou plus récent).

```bash
git clone https://github.com/OWNER/REPO.git
cd REPO
cp local.properties.example local.properties   # renseigner sdk.dir (TMDB facultatif)
./gradlew :app:testDebugUnitTest                # parseurs, classement, import Room, FTS, protections
./gradlew :app:assembleRelease                  # app/build/outputs/apk/release/app-release.apk
```

`local.properties` est ignoré par git. Ne le publiez jamais, et ne distribuez jamais un APK compilé avec vos identifiants TMDB : ils peuvent en être extraits.

### Releases et signature

Pousser un tag compile et publie une release automatiquement :

```bash
git tag v1.1.3 && git push origin v1.1.3
```

Par défaut l'APK est signé avec la clé de debug (suffisant pour l'installation manuelle). Pour signer avec votre clé, ajoutez ces secrets au dépôt (Settings > Secrets and variables > Actions) : `KIVORA_KEYSTORE_B64` (`base64 -w0 ma.jks`), `KIVORA_KEYSTORE_PASSWORD`, `KIVORA_KEY_ALIAS`, `KIVORA_KEY_PASSWORD`. Gardez la même clé pour toutes les releases, sinon il faut désinstaller avant de mettre à jour.

## Architecture

Interface Jetpack Compose + `androidx.tv:tv-material` avec barre latérale fixe ; lecteur Media3 ExoPlayer ; Room (WAL) + FTS4 + Paging 3 pour que les listes de plus de 100 000 entrées restent fluides ; analyseurs en flux et import en une seule transaction (un import raté ne change rien) ; injection manuelle (`ServiceLocator`) pour un démarrage à froid minimal ; les fiches film et série sont une activité séparée, donc la liste dessous n'est jamais reconstruite et Retour restaure exactement le focus.

Organisation : `data/` (db, parse, remote, repo), `domain/`, `player/`, `ui/`, `work/`.

## Limites connues

- Le retour arrière sur le direct est limité à la fenêtre HLS du fournisseur ou à environ 1 minute de tampon sur les flux TS bruts.
- Les enregistrements planifiés utilisent les alarmes Android (imprécises) et exigent que l'appli n'ait pas été arrêtée de force.
- Les portails Stalker / MAG ne sont pas pris en charge.
- Testé avec des tests unitaires et Robolectric et un build Gradle complet ; les essais sur TV réelle sont en cours, merci de signaler vos problèmes avec le modèle de votre appareil.

## Contribuer

Issues et pull requests bienvenues. Lancez `./gradlew :app:testDebugUnitTest` avant d'ouvrir une PR. Pour un bug, indiquez le modèle d'appareil, la version d'Android, le type de source (M3U / Xtream) et les lignes de Réglages > Diagnostic.

## Crédits et mentions légales

- Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.
- Logo et palette : corail `#F43F5E` sur noir violet `#0C0B11`.
- Kivora est sous [licence MIT](LICENSE). Les auteurs n'hébergent, ne fournissent et ne cautionnent aucun contenu lu avec l'appli.
