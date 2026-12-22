# Pilot

**Status:** Working app, v1.0.1. Built for my own InstaBox machine; you need an InstaBox account and API key to use it.

**Stack:** Kotlin, Jetpack Compose, Material 3. minSdk 26, targetSdk 37, package `host.nakib.pilot`.

Native Android companion for an InstaBox machine. Kotlin + Jetpack Compose,
no WebView. v1.0 "Night Rack": graphite dark, amber = alive/power, cool
blue = instrument readings, giant mono cap countdown, touchable server
rack figure, dock + More sheet, Material Symbols Rounded icons.
Screens: overview, containers, terminal, ports, files, processes, logs,
snapshots, activity, settings.

- Instant UI from local cache, realtime background refresh, swipe down to reload.
- No loading wheel, no visible refresh indicator: data updates in place.
- Realtime-fast polling (InstaBox has no push stream for state/metrics:
  SSE is exec output and desktop watch, WebSockets are terminal/VNC, and
  lifecycle webhooks need a public HTTPS server): every visible-screen
  fetch runs every 3s, transitions included; only the visible screen
  fetches, requests coalesce, polling stops when backgrounded, 429/5xx
  back off exponentially (Retry-After honoured).
- Native notifications plus optional Telegram and webhook channels for
  sleep / awake / cooldown / disk / egress / container exit, cap
  protection and keep-awake schedule. Channels default off.
- API key and channel secrets entered in the app, encrypted with Android
  Keystore, masked in UI, never in code or logs.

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

## License

No license file — all rights reserved. The code is public to read; reuse needs permission.

## Author

Al Sami Sadman Nakib — get.nakib@gmail.com
