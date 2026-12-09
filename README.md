# Charge Monitor

Android charging and battery monitoring. Version **1.5.0 (21)**; application ID `com.fastmobilecharge.testapp`; Android 8+ (API 26), target/compile API 36.

## Features

- **Live:** battery-side watts, current, voltage, temperature, Android/estimated ETA, and user-started background recording. Health, drain and charts expand on demand.
- **History:** charging sessions, observed screen-on/off drain, recording gaps, estimated capacity and trends.
- **Chargers:** 15-second tests with sustained valid sensor coverage; results and measurement conditions saved automatically. Name a setup, share or delete a result, compare completed charging sessions, and inspect custom percentage ranges.
- **Tools:** user-assisted hardware checks and device specifications.
- **Alarms:** charge/temperature reminders, quiet hours, custom sound and optional vibration. Disabling the relevant audible alert or unplugging stops active playback. Android/OEM restrictions can delay background work; monitoring does not guarantee uninterrupted sampling.
- **Backup:** JSON includes history, charger tests and portable settings/self-test results. Restore previews counts, checks that the backup did not change, and lets the user choose whether to restore settings. Custom ringtone access is not portable. CSV exports charging sessions.
- **Convenience:** three widget sizes, Quick Settings tile, picture-in-picture, Celsius/Fahrenheit, system/light/dark themes.

## Six simple additions (v1.5.0)

- **Unusual idle drain:** optional Settings switch. During user-started monitoring, the app compares roughly an hour of continuous screen-off drain against at least three prior recorded days / eight recorded idle hours. A notification requires at least three percentage points used and a rate above both 3%/hour and 2.5× the baseline. Quiet hours apply; a persisted six-hour cooldown reduces repeated warnings. It does not identify a culprit app. No added background service or permission.
- **Health reading explanations:** each charge uses the estimator's actual completion, duration, temperature, counter and percentage-gain rules to explain suitability. Suitable readings still need several consistent charges, and the estimator uses only its recent candidate window.
- **Between-charge history:** completed unplugged periods are saved when charging resumes; manual resets are labeled. Recorded screen-on/off durations and coverage distinguish missing time. Archives are bounded to 1,000 periods, included in JSON restore/export and removed by Clear history. Existing records are preserved through Room migration 6→7. Old unrecorded periods are not invented.
- **Seven-day facts:** History Summary counts completed, increasing charges recorded within the last seven local dates, averages their recorded durations and shows days with recording. Interrupted/incomplete charges are excluded; no extrapolated weekly totals.
- **Finish clock time:** Live shows an approximate local finish time alongside time-to-full when an ETA is available. Paused, full, unplugged and unavailable cases withhold it; tomorrow is labeled.
- **Live alarm targets:** Off / 80% / 90% / 100% reuse the saved alarm settings and existing cancellation logic. Selecting a reached target can alert immediately; background delivery requires monitoring and Android notification access. Temperature/low-battery controls are unaffected.

These additions use the existing screens and add no main navigation tabs or permission requests. New schema 7 adds the discharge archive without dropping history.

## Everyday battery insights (v1.4.0)

Live shows **Battery time left** while unplugged, using recorded use from the last seven local dates. Each estimate needs at least two recorded hours and three percentage points used. Screen-on and idle scenarios appear when each has enough data. Estimates are conditional, not promises. A recent completed **Last charge** recap shows the recorded battery increase, time and highest temperature, with a link to the session. Interrupted/stopped recordings are excluded.

History Summary adds **Last night**, the last completed local 10 pm–7 am window. It checks continuous intervals, handles daylight saving, separates plugged intervals, shows coverage and marks incomplete or corrected data. A full-night headline requires at least 80% observed and unplugged coverage, without observed charging or percentage correction. This clock window does not detect sleep. No new permissions, schedules or database tables are introduced. Unplugged Live puts these everyday answers before technical readings; current/voltage/power move under battery details. New summaries use hours/minutes, and charging session cards no longer show an unexplained numeric score.

Competitor research reviewed 2026-12-09 (official descriptions, not hands-on efficacy tests):

| Source | Useful feature | Implementation decision |
|---|---|---|
| [AccuBattery guide](https://accubattery.zendesk.com/hc/en-us/articles/210224685-Getting-started-guide) | Recent charge information and learned time remaining | Concise recap and learning state |
| [Battery Guru listing](https://play.google.com/store/apps/details?id=com.paget96.batteryguru&hl=en) | Morning overnight drain report | Clock-window report with recording coverage |
| [Ampere listing](https://play.google.com/store/apps/details?id=com.gombosdev.ampere&hl=en_US) | Charger/cable comparisons on the same phone | Keep existing saved tests and disclose sensor limits |

Charge alarms, temperature alerts, capacity estimates, charging history and widgets are already present. This iteration adds no tabs or complicated scores. Next: measured OEM reliability and low monitoring overhead, then feedback from ordinary users. No claim of being the best or matching competitor accuracy is made.

## One-time feature setup

On first launch (before recording), **Set up all features** runs one guided permission sequence: notifications, background battery settings, optional Usage Access for foreground app time, and mini-window access where disabled/supported. Android still presents separate system approvals. Already-enabled access is skipped; declining advances instead of repeatedly requesting. **Skip setup** is remembered and does not block basic battery features. No recording or alarms are automatically enabled by setup.

Live and percentage-range pages no longer show permission request buttons/banners. Settings → **Review feature permissions** reopens the checklist and reads actual system state, including revoked access. Notifications already requested once use Android settings rather than looping runtime requests. Widgets and Quick Settings tiles are added through their own Android user actions; normal permissions such as vibration/foreground service require no approval dialog. Storage scanning/cache cleanup remain removed; no internet or broad storage permissions are declared.

## Measurement limits

Power is **net battery power**, not adapter input wattage. The app does not identify PD/QC/PPS protocols or speed up charging. ETA changes with charge taper and activity. Capacity is an estimate from qualifying sessions, not a laboratory health measurement. Usage Access shows foreground app time, not per-app battery energy. Self-tests include user confirmation and do not certify a device for resale or repair.

## Privacy

Offline-only: no `INTERNET` or `MANAGE_EXTERNAL_STORAGE` permissions, accounts, ads or analytics. Room/DataStore records stay local; automatic cloud backup/device transfer remain disabled. Export/share can send selected records to another app/document provider.

Publisher: **Realbon**. Support/privacy: **developeraisteps@gmail.com**. [Public privacy policy](https://prem704raj.github.io/DevicePulse/privacy.html). Release builds use `PRIVACY_POLICY_URL` to expose this policy in Settings; see the signing guide for the final build command.

## Roadmap

1. **Release gate:** test API 26/30/33/36, five OEM families, 24-hour recording and overnight alarms; deny/revoke permissions, rotate/recreate screens, 200% font and dark/light layouts. Measure startup, memory and battery overhead; require no data loss and no critical crashes before release. Complete privacy and signing review.
2. **Battery differentiation:** controlled charger comparison with repeat runs and matching battery/temperature conditions; explain capacity confidence and outliers; weekly charge/drain trends, configurable recording retention and accessible widgets. Validate power against external measurements on supported devices and disclose that input and battery-side power differ. Focus the store message on trustworthy charge and battery insights.
3. **Polish and growth:** consistent component spacing/type, localization, tablet layouts, accessibility audit, onboarding task completion measurements with consent, store screenshots and beta feedback. Avoid RAM boosters, fake charging acceleration or hardware health certificates.

Benchmark sources reviewed 2026-12-09: [AccuBattery](https://accubatteryapp.com/) emphasizes battery health, charge alarms, live measurements and history.

## Build and checks

On Windows, set `ANDROID_HOME` to the installed Android SDK, then run:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

The second command requires an Android device/emulator. Debug builds use the standard Android debug key when no project debug key is supplied. Release signing still requires the publisher's upload key; see `release-preparation/SIGNING.md`. Room schema 7 retains saved charger tests and adds between-charge history through a non-destructive 6-to-7 migration.

Current verification evidence is recorded in `VALIDATION.md`. See [today’s release audit](release-preparation/RELEASE_AUDIT.md) and [Play submission checklist](release-preparation/PLAY_SUBMISSION.md) for outstanding publisher gates. Source snapshots and review artifacts are under ignored `artifacts/app-hardening/`.
