<p align="center"><img src="docs/logo.svg" width="96" alt="Kivora logo"></p>

<h1 align="center">Kivora</h1>

<p align="center">
  A fast, modern IPTV player for Android TV: M3U and Xtream Codes, smart classification of channels, movies and series, a Stremio-inspired interface.<br>
  <a href="README.fr.md">Français</a>
</p>

<p align="center">
  <a href="https://github.com/OWNER/REPO/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/OWNER/REPO/actions/workflows/ci.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-F43F5E"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android%20TV-8.0%2B-F43F5E">
</p>

> **Kivora is only a player.** It contains no channels, playlists or streams. Add only sources you are legally entitled to use.

<!-- Add screenshots to docs/screenshots/ and show them here, e.g.
<p align="center"><img src="docs/screenshots/home.png" width="48%"> <img src="docs/screenshots/live.png" width="48%"></p> -->

## Highlights

- **Sources:** M3U / M3U8 (URL, local file, "open with"), Xtream Codes (account check, expiry, max connections), several sources at once, XMLTV guide (plain or gzip).
- **Live TV:** folders with automatic country and quality detection, **favourite folders** (shown by default), folder sorting (provider order, A-Z, custom), SD/HD/FHD/4K duplicate merge, favourites, custom groups, hide / rename / renumber, PIN lock, channel numbers, info banner with now/next.
- **TV guide:** 30-hour grid, catch-up replay (Xtream and M3U templates), reminders, scheduled and instant recording.
- **Movies and series:** Discover view with *continue watching*, *recent releases* and *recently added*, then filters (genre, rating, year, sort); resume, watched flags, next-episode countdown, skip intro, similar titles. Posters, synopsis, cast and trailers from TMDB.
- **Per-screen search:** each screen only searches its own content (channels in TV, movies in Movies, series in Series), with voice input.
- **Player:** Media3 / ExoPlayer, audio / subtitle / quality selection, aspect ratios, speed, sleep timer, automatic retry with m3u8 <-> ts fallback, picture-in-picture, external player hand-off, multi-view (up to 4 channels), pause and rewind on live.
- **Safety net for your library:** an empty or truncated server answer never replaces a working library, sources are backed up and restored, and Settings > Diagnostic shows what happened.
- **Everything else:** profiles with their own favourites and progress, kids profile, adult-content filter, backup / restore, French and English UI.

## Install

Grab the APK from the [latest release](../../releases/latest) and side-load it (USB stick, the *Downloader* app, or `adb install`). Android 8.0 (API 26) or newer.

## Getting started

1. Open Kivora and add an **Xtream** account or an **M3U** list.
2. A progress screen shows the import (download, parsing, classification). The app unlocks when it is done, or shows the error with *Retry*.
3. *(Optional)* Settings > System > **TMDB key**: paste your own key to get posters, synopsis and cast. Get one for free at [themoviedb.org](https://www.themoviedb.org/settings/api). The key stays on your device.

## Build from source

Requirements: JDK 17, Android SDK 35 (Android Studio Ladybug or newer works out of the box).

```bash
git clone https://github.com/OWNER/REPO.git
cd REPO
cp local.properties.example local.properties   # set sdk.dir (TMDB entries are optional)
./gradlew :app:testDebugUnitTest                # parsers, classifier, Room import, FTS, safety net
./gradlew :app:assembleRelease                  # app/build/outputs/apk/release/app-release.apk
```

`local.properties` is git-ignored. Never commit it, and never ship an APK built with your own TMDB credentials in it: they can be extracted from the APK.

### Releases and signing

Pushing a tag builds and publishes a release automatically:

```bash
git tag v1.1.3 && git push origin v1.1.3
```

By default the APK is signed with the debug key (fine for side-loading). To sign with your own key, add these repository secrets (Settings > Secrets and variables > Actions): `KIVORA_KEYSTORE_B64` (`base64 -w0 my.jks`), `KIVORA_KEYSTORE_PASSWORD`, `KIVORA_KEY_ALIAS`, `KIVORA_KEY_PASSWORD`. Keep the same key for every release, otherwise users must uninstall before updating.

## Architecture

| Layer | What | Why |
|---|---|---|
| UI | Jetpack Compose + `androidx.tv:tv-material`, fixed side rail | Native TV focus handling, no legacy views |
| Player | Media3 ExoPlayer (HLS, DASH, OkHttp data source) | Hardware decoding, tuned live buffering |
| Data | Room (WAL) + FTS4 + Paging 3 | Lists of 100k+ entries stay smooth, instant search |
| Import | Streaming parsers (M3U, XMLTV, Xtream JSON), one transaction, batches of 2000 | Low memory, atomic: a failed import changes nothing |
| DI | Hand-written `ServiceLocator` | Fastest cold start, no reflection |
| Detail pages | Separate `DetailActivity` | The list underneath is never rebuilt: Back restores the exact focus |

Source layout: `data/` (db, parse, remote, repo), `domain/` (classifier, catch-up), `player/`, `ui/` (screens, components, theme), `work/`.

## Known limits

- Rewind on live is limited to the provider's HLS window or about 1 minute of buffer on raw TS streams.
- Scheduled recordings use Android alarms (inexact) and need the app not to be force-stopped.
- Stalker / MAG portals are not supported.
- Tested with unit and Robolectric tests and a full Gradle build; real-TV testing is ongoing, so please report issues with your device model.

## Contributing

Issues and pull requests are welcome. Run `./gradlew :app:testDebugUnitTest` before opening a PR. For a bug report, include the device model, Android version, source type (M3U / Xtream) and the lines from Settings > Diagnostic.

## Credits and legal

- This product uses the TMDB API but is not endorsed or certified by TMDB.
- Logo and palette: coral `#F43F5E` on deep violet-black `#0C0B11`.
- Kivora is licensed under the [MIT License](LICENSE). The authors do not host, provide or endorse any content played with it.
