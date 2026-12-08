# RCX GG Bot — Android

Personal, single-user Android app for the RCX BR Rank Glory bot.
The original Python engine (`main.py`, `br_engine.py`, `guest_generator.py`,
`homor_rudp.py`, `message_ids.py`, `*_pb2.py`) ships **unmodified** inside the
APK via Chaquopy; a small bridge module (`app/src/main/python/rcx_runner.py`)
drives it headlessly, and the UI is native Kotlin / Jetpack Compose with a
neon "cyber terminal" design. No Termux, no terminal, no login, no credits.

## Build

APKs are built by GitHub Actions (`.github/workflows/build.yml`):
JDK 17 + Gradle 8.7 → `assembleRelease` (debug-signed, installable) → APK
uploaded as the `RCX-GG-Bot-APK` workflow artifact.

Local build (needs a JDK 17 + Android SDK machine):

```
gradle wrapper --gradle-version 8.7   # one time, generates gradlew + jar
./gradlew assembleRelease
```

## Layout

- `app/src/main/python/` — original engine sources + `rcx_runner.py` bridge
- `app/src/main/java/com/salman/rcxggbot/` — Kotlin app
  - `MainActivity.kt` — Compose shell, 5 tabs (Home · Live · Bots · Glory · Settings)
  - `EngineService.kt` — foreground service + live-stats notification
  - `PythonBridge.kt` — Chaquopy calls into `rcx_runner`
  - `StateFiles.kt` — state JSON seeding + ZIP export/import

See `../BUILD_NOTES.md` for design decisions, deviations and known risks.
