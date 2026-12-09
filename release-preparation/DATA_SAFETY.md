# Data Safety preparation — Charge Monitor 1.5.0 (21)

Charge Monitor does not declare `INTERNET` or `MANAGE_EXTERNAL_STORAGE`. No device files, battery records, telemetry, ads, or analytics SDKs are collected or transmitted off-device.

`POST_NOTIFICATIONS`, foreground service (`FOREGROUND_SERVICE_SPECIAL_USE`), `VIBRATE`, and optional Usage Access (`PACKAGE_USAGE_STATS` for foreground app-time summaries in `% Range`) stay strictly local on-device. No `QUERY_ALL_PACKAGES`, camera, microphone, or location permissions are declared.

User-initiated JSON/CSV exports and shares send selected records through Android's system document picker or share sheet under the target provider's own policy. The public privacy policy draft must be finalized and hosted by the publisher before release.

New summaries, between-charge records, battery-health explanations and opt-in unusual idle-drain alerts use the same local measurements. No external collection is introduced. The optional privacy-policy button opens the configured public webpage in the user's browser; browser traffic follows that browser/provider's policy.
