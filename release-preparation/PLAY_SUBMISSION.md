# Charge Monitor 1.5.0 — release preparation

Application ID `com.fastmobilecharge.testapp`, code 21, min API 26, target/compile API 36.

## Product description draft

Battery-side power, charging sessions, saved charger tests, `% Range` drain analysis, and opt-in charge/temperature alerts. Tools include guided hardware self-tests and device specifications. All monitoring and diagnostics run offline without `INTERNET` or `MANAGE_EXTERNAL_STORAGE` permissions. It does not speed charging, measure adapter protocols, or certify hardware.

## Publication gates

- Confirm Data Safety and host a completed privacy policy reflecting offline-only operation with zero `INTERNET` permission, ads, analytics, or uploads.
- Retain user-started foreground-service justification and demo; notifications and Usage Access (`PACKAGE_USAGE_STATS` for `% Range`) remain optional. Launcher queries remain limited (`ACTION_MAIN` / `CATEGORY_LAUNCHER`); `QUERY_ALL_PACKAGES` is not added.
- Validate physical charging/OEM behavior, background recording, and accessibility before a production release.
- Configure authorized release signing, build/test the minified release bundle and run Play pre-launch checks. The locally validated AAB is unsigned until the publisher configures their upload key; no publishing has been performed.

Permission setup is consolidated at first launch, with a skip option and a single checklist in Settings. Android approvals remain individual and optional; setup does not start recording or enable alarms.

Version 1.4.0 added learned battery time-left scenarios, a completed-charge recap and an overnight report with recording coverage. No additional permissions are introduced. Estimates and partial data are labeled.

Version 1.5.0 adds learned idle-drain warnings, per-charge health explanations, persistent between-charge history, factual seven-day summaries, finish clock estimates and quick Live reminder targets. Room migration 6-to-7 preserves existing data; the archive travels in JSON backups. No new permissions or external data transmission. Validate real OEM notification and background behavior before production release.

## Required publisher inputs before upload

1. Confirm this exact package is your Play Console app and code 21 exceeds all uploaded versions. Application IDs cannot be changed after publishing.
2. Finalize publisher identity, privacy contact and effective date in `PRIVACY_POLICY_DRAFT.html`; publish it on a public HTTPS webpage without login. Set `PRIVACY_POLICY_URL` to that URL **before rebuilding**. Settings shows the external Privacy policy button only when configured. An unconfigured build does not satisfy Play’s in-app link requirement.
3. Configure the existing authorized upload key and passwords privately as described in `SIGNING.md`. Do not upload the unsigned AAB or a debug-signed test artifact.
4. Complete App content: Data Safety, no ads, unrestricted app access/no account, target audience, IARC content rating, and foreground-service specialUse declaration. Provide a reviewer video showing Start, the ongoing notification, background monitoring and Stop. Google decides whether the declared use case is eligible.
5. Prepare real listing screenshots, 512×512 store icon and 1024×500 feature graphic; complete support contact and country/pricing choices. Test-data screenshots in local QA artifacts are not evidence of real measurements.
6. Upload to internal testing, run Play pre-launch checks and test a physical phone: notifications, background/screen-off recording, charger unplug/replug, import/export and upgrade with retained history. Some new personal accounts need 12 opted-in testers for 14 consecutive days and approved production access; inspect your Console’s requirements before promising a same-day launch.

Official references checked 2026-12-09:
- [Target API](https://support.google.com/googleplay/android-developer/answer/11926878): this phone app targets API 36.
- [Review/privacy requirements](https://support.google.com/googleplay/android-developer/answer/9859455).
- [Foreground service declarations and video](https://support.google.com/googleplay/android-developer/answer/13392821).
- [Personal account production testing](https://support.google.com/googleplay/android-developer/answer/14151465).
