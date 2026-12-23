# Clairvoyance

Skyrim-themed RPG quest log & smoothed compass for **Android** and **Pebble** (`emery`).

## Layout
- `android/` — Standalone Android app (`:app`) and shared protocol/sync library (`:core`)
- `pebble/` — Pebble watchapp in C (`emery`)
- `Releases/` — Built `clairvoyance.apk`, `clairvoyance.pbw`, and `manifest.json`
- `scripts/stage_releases.ps1` — Stages releases and updates SHA-256 hashes

## Build
```powershell
# Android
cd android
.\gradlew.bat :core:test :app:assembleRelease

# Pebble (via Docker)
cd pebble
docker run --rm -v "${PWD}:/pebble" -w /pebble keepebble-builder pebble build
```

## Release Channels
- `main` — Production releases
- `dev` — Development builds

Both Clairvoyance Android and [RxDev Core](https://github.com/gcfrxbots/rxdev-core) check `Releases/manifest.json` on the selected branch for updates.
