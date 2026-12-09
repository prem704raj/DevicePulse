# Charge Monitor 1.5.0 — release preparation

Application ID `com.fastmobilecharge.testapp`, code 21, min API 26, target/compile API 36.

## Product description draft

Battery-side power, charging sessions, saved charger tests, `% Range` drain analysis, and opt-in charge/temperature alerts. Tools include guided hardware self-tests and device specifications. All monitoring and diagnostics run offline without `INTERNET` or `MANAGE_EXTERNAL_STORAGE` permissions. It does not speed charging, measure adapter protocols, or certify hardware.

## Publication gates

- Finalize Console Data Safety answers. Realbon policy is now publicly hosted and linked in the signed release; operation remains offline with zero `INTERNET` permission, ads, analytics, or automatic uploads.
- Retain user-started foreground-service justification and demo; notifications and Usage Access (`PACKAGE_USAGE_STATS` for `% Range`) remain optional. Launcher queries remain limited (`ACTION_MAIN` / `CATEGORY_LAUNCHER`); `QUERY_ALL_PACKAGES` is not added.
- Validate physical charging/OEM behavior, background recording, and accessibility before a production release.
- Configure authorized release signing, build/test the minified release bundle and run Play pre-launch checks. Final upload-key-signed APK/AAB passed signature and bundle validation. A fresh emulator install opened successfully; no Play upload has been performed.

Permission setup is consolidated at first launch, with a skip option and a single checklist in Settings. Android approvals remain individual and optional; setup does not start recording or enable alarms.

Version 1.4.0 added learned battery time-left scenarios, a completed-charge recap and an overnight report with recording coverage. No additional permissions are introduced. Estimates and partial data are labeled.

Version 1.5.0 adds learned idle-drain warnings, per-charge health explanations, persistent between-charge history, factual seven-day summaries, finish clock estimates and quick Live reminder targets. Room migration 6-to-7 preserves existing data; the archive travels in JSON backups. No new permissions or external data transmission. Validate real OEM notification and background behavior before production release.

## Foreground-service declaration draft

Functionality: The user taps Start to continuously record battery readings and charging sessions while using other apps. An ongoing Charge Monitor notification displays battery/charging status and provides Stop. Recording supports charging history, observed battery drain and optional user-enabled battery alerts. It does not start automatically at installation.

Impact if delayed/interrupted: Readings and intervals would be missing from the requested session and battery-use history, and active reminders could be delayed. The app marks missing coverage rather than reconstructing measurements. The user can stop from Live or the notification; Android can also stop the service.

Use case: `specialUse` — user-started continuous battery and charging-session monitoring. Google determines eligibility; this draft is not an approval.

Demo file: `artifacts/release-audit/ChargeMonitor-monitoring-demo.mp4` shows Start, backgrounding, ongoing status and the visible notification Stop control on the disposable emulator. Host it as an accessible reviewer video and put that URL in Console. Emulator readings are synthetic, not physical accuracy evidence.

## Required publisher inputs before upload

1. Publisher confirmed the first upload for this package. Use code 21 and verify the package selection in Console; application IDs cannot be changed after publishing. Complete any account/device verification required by Console.
2. Publisher **Realbon**, support/privacy **developeraisteps@gmail.com**. Public policy: **https://prem704raj.github.io/DevicePulse/privacy.html** (HTTP 200 verified). Set `PRIVACY_POLICY_URL` to this URL before rebuilding; Settings opens it in the browser. The final signing helper accepts this URL explicitly.
3. Dedicated first-release upload key is prepared privately as described in `SIGNING.md`. Upload the verified `ChargeMonitor-v1.5.0-upload.aab` and enroll in Play App Signing. Securely back up the keystore and recoverable password; do not use old unsigned/debug artifacts.
4. Complete App content: Data Safety, no ads, unrestricted app access/no account, target audience, IARC content rating, and foreground-service specialUse declaration. Provide a reviewer video showing Start, the ongoing notification, background monitoring and Stop. Google decides whether the declared use case is eligible.
5. Prepare real listing screenshots, 512×512 store icon and 1024×500 feature graphic; complete support contact and country/pricing choices. Test-data screenshots in local QA artifacts are not evidence of real measurements.
6. Upload to internal testing, run Play pre-launch checks and test a physical phone: notifications, background/screen-off recording, charger unplug/replug, import/export and upgrade with retained history. Some new personal accounts need 12 opted-in testers for 14 consecutive days and approved production access; inspect your Console’s requirements before promising a same-day launch.

Official references checked 2026-12-09:
- [Target API](https://support.google.com/googleplay/android-developer/answer/11926878): this phone app targets API 36.
- [Review/privacy requirements](https://support.google.com/googleplay/android-developer/answer/9859455).
- [Foreground service declarations and video](https://support.google.com/googleplay/android-developer/answer/13392821).
- [Personal account production testing](https://support.google.com/googleplay/android-developer/answer/14151465).
