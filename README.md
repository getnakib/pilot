# Pilot

Native Android companion for an InstaBox machine. Kotlin + Jetpack Compose,
no WebView. Dark dashboard: machine state and runtime ring, CPU / Memory /
Disk / Egress gauge tiles, usage bars, metrics chart, containers, terminal,
ports, files, processes, logs, snapshots, activity, settings.

- Instant UI from local cache, realtime background refresh, swipe down to reload.
- No loading wheel.
- Native notifications for sleep / awake / cooldown / disk / egress /
  container exit, cap protection and keep-awake schedule.
- API key entered in the app, encrypted with Android Keystore, never in code.

## Build

GitHub Actions builds `Pilot.apk` on every push to `main`
(`.github/workflows/android.yml`): unit tests, lint, release build
(R8 minified), APK uploaded as the `Pilot-apk` artifact. Tag `v*` also
publishes a GitHub Release with the APK.

Locally: `./gradlew assembleRelease` (JDK 17).

Signing: CI signs with a PKCS12 keystore from repo secrets
(`PILOT_KEYSTORE_B64`, `PILOT_KEYSTORE_PASSWORD`) so updates install in
place. Without the secrets it falls back to the debug key.

## Background limits (honest)

Android does not allow a normal app to poll every few seconds forever.
Pilot uses WorkManager periodic checks (15-minute floor) plus an optional
foreground "Background guard" service for near-realtime notifications and
cap-protection cycling while it runs. With the guard off and the app
closed, incident notifications can lag up to ~15 minutes and a protection
cycle can be missed; the web companion remains the always-on watcher.

Fonts: bundled subset of Noto Sans / Noto Sans Mono (SIL Open Font
License 1.1) in `app/src/main/res/font/`, so the app does not inherit
decorative system/theme fonts.
