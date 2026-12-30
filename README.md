# Pharmacy Pocket

Pharmacy Pocket is a native Android application written in Kotlin with Jetpack Compose. The native app in `native-android/` is the canonical and only application in this repository.

## Repository layout

- `native-android/` — Android application, tests and Gradle configuration.
- `scripts/ship.py`, `ship.toml` — test, build and release from anywhere.
- `docs/CI.md` — what CI checks, and what it keeps between runs.
- `docs/RELEASING.md` — previews, signing and releases.
- `.agents/skills/` — `app-craft` and `ui-hillclimb`, for coding agents; `.claude/skills/` links to them. `docs/design/hillclimb.md` says how this app is captured and checked.

The Android project intentionally remains under `native-android/`. Removing the obsolete Expo application makes the repository unambiguous without a path-only move that would add migration risk and noisy history.

## Build locally

Requirements:

- JDK 17
- Android SDK platform 37
- Android Build Tools 36.0.0

From the repository root:

```sh
cd native-android
./gradlew testDebugUnitTest lintDebug assembleDebug
```

The debug build uses `com.aqsama.pharmacypocket.debug` so it can be installed beside the production app.

## Data compatibility

The production application ID remains `com.aqsama.pharmacypocket`.

The native storage layer deliberately retains the final migration path from the old Expo application: it opens the existing `SQLite/pharmacy-pocket.db` database in place, upgrades its schema, and imports the old Expo preference store when present. JSON backups from earlier Pharmacy Pocket versions remain supported.

Android will preserve the old app's private data during an in-place update only when the new APK has a higher version code **and is signed with the same certificate as the installed legacy package**. See `docs/RELEASING.md` before the first production release.

## Releases

Every merge becomes a preview on the [releases page](https://github.com/AQSAMAworks/Pharmacy-Pocket/releases), an app of its own that stands beside the production one. `scripts/ship.py release` signs and publishes a production version. See `docs/RELEASING.md`.
