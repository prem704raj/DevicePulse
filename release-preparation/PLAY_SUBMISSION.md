# DevicePulse — Google Play submission preparation

Status: prepared locally, not uploaded, not approved. Candidate version 1.0.0 (versionCode 15), package `com.devicepulse.app`, minimum API 26, target/compile API 36.

## Release files and signing

Use the **signed release Android App Bundle**, not the debug APK or unsigned release artifacts. See [SIGNING.md](SIGNING.md) for local interactive upload signing. Do not reuse the Android debug keystore.

## Policy and app content review

| Area | Actual behavior / submission action |
|---|---|
| Target API | API 36 satisfies current Play target baseline; min API 26. |
| Network / Internet | **No `INTERNET` permission.** Zero ads, zero analytics, zero third-party network calls. Completely offline. |
| Foreground service | Declares `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_SPECIAL_USE`, non-exported `MonitorService`, `specialUse` property. Starts strictly on explicit user tap (Live dashboard or Quick Settings tile), stops from app, notification, or tile (`START_NOT_STICKY`). |
| Notifications | Optional `POST_NOTIFICATIONS` on API 33+ for live recording status and charge/low-battery/temperature threshold alerts. |
| Permissions | Declares ONLY `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, and optional `POST_NOTIFICATIONS`. Zero `INTERNET`, zero `PACKAGE_USAGE_STATS`, zero `<queries>`, `CAMERA`, `LOCATION`, `READ_PHONE_STATE`, or `BIOMETRIC`. |
| Privacy | In-app Settings explains 100% offline operation and local data practices. Host the completed `PRIVACY_POLICY_DRAFT.html` on a public non-editable URL before Play upload. |
| Content / audience | Battery & hardware utility. Do not market as medical or battery-repair software. Declare no ads. |

## Foreground service declaration draft

**Type:** `specialUse` — user-started live battery and charging session monitoring with ongoing notification and stop action.

**Feature:** When the user taps Start in DevicePulse or its Quick Settings tile, `MonitorService` records OS-reported battery telemetry (`BatteryManager`), screen state transitions, and monotonic uptime deltas to calculate charging sessions, screen-on/off drain, deep sleep %, and optional charge/low-battery/temperature alerts. Monitoring runs only when explicitly started by the user and stops via app, notification action, or tile without auto-restarting on reboot or force-stop.

**Why interruption matters:** Deferred `WorkManager` jobs are coalesced/throttled by the OS and miss short charging curves, thermal peaks, and screen-state transitions essential to user-requested battery & charger benchmarking.
