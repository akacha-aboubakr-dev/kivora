# Changelog

## 1.1.3
- TMDB key is now entered in Settings (Settings > System) instead of being compiled into the APK, so public builds carry no credentials.
- GitHub Actions: CI on every push, automatic release on version tags.

## 1.1.2
- Import safety net: an empty or truncated server answer no longer replaces a working library.
- Sources are backed up and restored; a source that lost its content is rebuilt at launch.
- Refresh runs at launch (quietly) instead of overnight; folder and channel selections survive a refresh.
- Settings > Diagnostic (sources, counts, event log). Database upgrades can no longer wipe sources silently.

## 1.1.1
- Full-screen import progress (steps, percentage, counters); the app is locked until the import ends or fails.
- Fixed clipped focus on chips and buttons; responsive Home hero.

## 1.1.0
- Renamed to Kivora. Fixed side rail, double-Back to exit, detail pages as separate screens (exact focus on return).
- TV: favourite folders by default, folder sorting, per-screen search. Movies and series: Discover view with recents and recent releases, filters.
- Zoom splash screen. Live buffering fixes (no more stutter after a few seconds).

## 1.0.0
- First release (as Zaply): M3U and Xtream, classification, guide, catch-up, recording, multi-view, profiles.
