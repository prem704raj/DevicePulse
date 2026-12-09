# Charge Monitor 1.5.0 release audit — 2026-12-09

**Signed bundle prepared for internal testing; production release still requires Console and real-device checks.** No store publication was performed. Package `com.fastmobilecharge.testapp`, code 21, min API 26, target/compile API 36. Publisher confirmed the first upload for this package. Console declarations and production access were not verified.

## Verified checks

- Full stable-source Gradle run: `testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug assembleRelease bundleRelease` succeeded, including R8/resource shrinking and release vital lint.
- **65 JVM tests** with zero failures/errors and **14 API 36 Android tests**, all passed after the final build. Includes schema 6→7 preservation, recorder archive/JSON round trip/settings/deduplication and drain notification rendering/cooldown. Existing regressions cover measurements, continuity, restore and alarms.
- Lint: **0 errors, 46 warnings**. Remaining warnings include dependency updates, convenience APIs/style, unused resources, legacy icon shape, future target-API guidance and PiP guidance. Detectors were not disabled to obtain this result.
- Official bundletool 1.18.3 validates the final AAB. All eight native libraries across four ABIs have ELF LOAD alignment of at least 16 KB. Release APK passes `zipalign -c -P 16 4`. This is static alignment validation, not execution on a 16 KB phone.
- Debug APK signature verified. A COPY of the minified release APK was signed with the standard **debug key for local testing only**, installed over debug data, and opened existing Room history, Live, Chargers, Tools and Settings. A 15-second charger test completed with 16 emulator readings. The final AAB and APK were subsequently signed with the dedicated upload key and independently verified. The final signed APK installed and opened on a fresh emulator. The debug-signed smoke copy is not a Play upload artifact.
- Manifest has no INTERNET, MANAGE_EXTERNAL_STORAGE, QUERY_ALL_PACKAGES, camera, microphone or location permissions. Monitoring service is private, user-started and uses specialUse with a descriptive subtype. The system-bound tile is permission protected. Notifications/Usage Access remain optional. No accounts, ads or analytics SDKs observed. Manual export/share can use another provider, including a cloud-backed picker.

## Features and design

| Area | Verified / remaining limit |
|---|---|
| Live | Synthetic charging readings, 80% target and approximate finish clock displayed. Hardware accuracy cannot be established by emulator values. |
| Six additions | Learned idle-drain warning, health suitability explanations, between-charge archive, seven-day facts, finish clock and Live targets implemented. Guard tests plus recorder, restore and notification integration tests passed. |
| History | Seeded test records showed six completed charges averaging 30 recorded minutes, health detail, and unplugged periods with six recorded hours / 75% coverage. These records are not bundled production data. |
| Alarms / recording | Live 80% and Off controls updated preferences; Start/Stop worked. Drain notification/cooldown exercised by instrumentation. Final upload-key-signed build also started monitoring, displayed an ongoing notification while backgrounded, and accepted its Stop action. A local demonstration video shows Start, background status and its visible Stop control. Prolonged screen-off delivery, audible alarms and OEM restrictions require a phone. |
| Charger tests | Minified build completed a 15-second test. Persistence/backup covered by tests; real cable comparisons and external-meter accuracy remain unverified. |
| Percentage range | Existing analysis/regression tests retained. Usage Access reports foreground time, not app energy. Full grant/revoke/OEM matrix pending. |
| Backup | Database/JSON round trip, incremental restore and settings covered by Android tests. System document picker opened in minified build; provider behavior varies. |
| Tools / specifications | Main screen opened. Guided checks require actual hardware/user interaction and do not certify device health. |
| Widgets / tile / mini-window | Implemented and statically reviewed; full launcher/OEM refresh and PiP matrix pending. |
| Visual/accessibility | Light gauge, dark health details and 150% text history inspected. Fixed clipped “Between charges” choice by wrapping labels with minimum 48 dp height. Large text stacks metrics. Replaced the text-style All history control with a standard back icon and verified it returns to the session list. Full TalkBack, 200% text, RTL, landscape, tablet/foldable and contrast audit pending. |

## Final layout polish

- Brand/logo/recording/settings header appears only on Live. History, Chargers, Tools and Settings start with their own titles, reclaiming approximately 68 dp on the reviewed phone. Scaffold insets keep content below the status bar; no placeholder header remains.
- All five routes were checked in the signed build: brand present on Live and absent on the four other screens. The History heading moved from y=369 to y=181 on the same 1080×2340 emulator.
- Explicit resize handling keeps the charger form and Save/Cancel controls above the keyboard. Preset chips wrap as whole items, avoiding broken words. Screenshots and layout assertions are under `artifacts/release-audit/header-*` and `keyboard-charger-final.*`.
- Full unit/build/lint/release checks passed after the UI polish. The 14 Android persistence/notification tests passed after the header/inset change; the subsequent chip-only FlowRow adjustment was verified in the signed UI and full build.

## Remaining Console / production gates

1. **Signing completed locally:** dedicated RSA 3072-bit upload key outside Git, Windows-encrypted password; see `SIGNING.md`. Final AAB signature verified; enroll in Play App Signing on first upload and securely back up the keystore/password. Upload `ChargeMonitor-v1.5.0-upload.aab`, not the older unsigned/debug artifacts.
2. **Privacy completed:** publisher **Realbon**, support/privacy **developeraisteps@gmail.com**. [Public policy](https://prem704raj.github.io/DevicePulse/privacy.html) is deployed with HTTP 200 and verified identity. Final release BuildConfig includes that exact URL. Tapping the Settings link handed off to Chrome; the fresh emulator browser displayed its own first-run setup, while the public webpage was verified independently with HTTP 200. Enter the URL in the Play listing too.
3. **Console:** the publisher confirmed this is the package's first upload. Complete Data Safety, audience/content rating, no-ads/app-access and specialUse declaration. Provide a Start → ongoing notification/background → Stop demonstration video. Google reviews the use case; source review is not approval.
4. **Listing:** supply support contacts and real store graphics/screenshots. Production listing assets were not certified in this audit.
5. **Testing:** use internal testing and Play pre-launch checks, then physical-phone upgrade/restore and overnight tests. Check your account's closed-testing requirements. Same-day production release cannot be promised.

## Assessment and next work

Subjective engineering assessment: **7/10 as a focused beta**, not a store rating or competitor benchmark. Everyday features and clearer data limits are in place. The main gap is demonstrated reliability across phones, followed by accessibility and visual consistency. Design priorities next: shorten the initial permission explanation, make history lists more compact, and complete accessibility checks. Before adding features, measure overnight recording, alarm delivery and monitoring overhead on Samsung, Xiaomi/Redmi, OnePlus and Pixel. Fix confirmed failures first, then improve translations and store presentation.

## Local artifacts

Files are under ignored `artifacts/release-audit/`; reports/screenshots also exist under `artifacts/six-features/`.

- `ChargeMonitor-v1.5.0-debug.apk`: 21,507,354 bytes, SHA-256 `30b937541c3d5b34ba7129038433dfc129fabebc6153279bf9cb6401bf7fb047`.
- `ChargeMonitor-v1.5.0-release.apk`: 2,124,855 bytes, SHA-256 `c7423af20af215aa9cb149d4f32ca97eef403ff397a848d62811251db9e3ef3c`.
- `ChargeMonitor-v1.5.0-upload.aab`: 4,656,305 bytes, SHA-256 `8b0846f5b9504ddc661d5c8902e29857c87effd9c49c8957bc084051e324c212`.

Signing keys, caches, artifacts and unused private reference screenshots are excluded from Git. Source includes prior battery fixes, six additions, schemas, tests, docs and Android CI. GitHub Android checks passed on commits a66c405 and 116cb89; Pages deployment also passed. Final documentation-only changes do not alter application code.

## Official requirements checked today

- [API target](https://support.google.com/googleplay/android-developer/answer/11926878): API 36 for new phone apps/updates from August 31, 2026.
- [Review/privacy](https://support.google.com/googleplay/android-developer/answer/9859455): policy link in app and listing.
- [Foreground services](https://support.google.com/googleplay/android-developer/answer/13392821): Console declaration, interruption impact and demonstration video.
- [Preview assets](https://support.google.com/googleplay/android-developer/answer/9866151): required icon, feature graphic and device screenshots.
- [Personal account testing](https://support.google.com/googleplay/android-developer/answer/14151465): applicable accounts need 12 continuously opted-in testers for 14 days before applying for production access.
