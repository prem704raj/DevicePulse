# Charge Monitor 1.5.0 release audit — 2026-12-09

**Local engineering checks passed; not ready for Play upload yet.** No store publication was performed. Package `com.fastmobilecharge.testapp`, code 21, min API 26, target/compile API 36. Console settings, version-code availability and production access were not verified.

## Verified checks

- Full stable-source Gradle run: `testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug assembleRelease bundleRelease` succeeded, including R8/resource shrinking and release vital lint.
- **65 JVM tests** with zero failures/errors and **14 API 36 Android tests**, all passed after the final build. Includes schema 6→7 preservation, recorder archive/JSON round trip/settings/deduplication and drain notification rendering/cooldown. Existing regressions cover measurements, continuity, restore and alarms.
- Lint: **0 errors, 46 warnings**. Remaining warnings include dependency updates, convenience APIs/style, unused resources, legacy icon shape, future target-API guidance and PiP guidance. Detectors were not disabled to obtain this result.
- Official bundletool 1.18.3 validates the final AAB. All eight native libraries across four ABIs have ELF LOAD alignment of at least 16 KB. Release APK passes `zipalign -c -P 16 4`. This is static alignment validation, not execution on a 16 KB phone.
- Debug APK signature verified. A COPY of the minified release APK was signed with the standard **debug key for local testing only**, installed over debug data, and opened existing Room history, Live, Chargers, Tools and Settings. A 15-second charger test completed with 16 emulator readings. The production AAB is **UNSIGNED**; the smoke APK is not a Play upload artifact.
- Manifest has no INTERNET, MANAGE_EXTERNAL_STORAGE, QUERY_ALL_PACKAGES, camera, microphone or location permissions. Monitoring service is private, user-started and uses specialUse with a descriptive subtype. The system-bound tile is permission protected. Notifications/Usage Access remain optional. No accounts, ads or analytics SDKs observed. Manual export/share can use another provider, including a cloud-backed picker.

## Features and design

| Area | Verified / remaining limit |
|---|---|
| Live | Synthetic charging readings, 80% target and approximate finish clock displayed. Hardware accuracy cannot be established by emulator values. |
| Six additions | Learned idle-drain warning, health suitability explanations, between-charge archive, seven-day facts, finish clock and Live targets implemented. Guard tests plus recorder, restore and notification integration tests passed. |
| History | Seeded test records showed six completed charges averaging 30 recorded minutes, health detail, and unplugged periods with six recorded hours / 75% coverage. These records are not bundled production data. |
| Alarms / recording | Live 80% and Off controls updated preferences; Start/Stop worked. Drain notification/cooldown exercised by instrumentation. Prolonged screen-off delivery, audible alarms and OEM restrictions require a phone. |
| Charger tests | Minified build completed a 15-second test. Persistence/backup covered by tests; real cable comparisons and external-meter accuracy remain unverified. |
| Percentage range | Existing analysis/regression tests retained. Usage Access reports foreground time, not app energy. Full grant/revoke/OEM matrix pending. |
| Backup | Database/JSON round trip, incremental restore and settings covered by Android tests. System document picker opened in minified build; provider behavior varies. |
| Tools / specifications | Main screen opened. Guided checks require actual hardware/user interaction and do not certify device health. |
| Widgets / tile / mini-window | Implemented and statically reviewed; full launcher/OEM refresh and PiP matrix pending. |
| Visual/accessibility | Light gauge, dark health details and 150% text history inspected. Fixed clipped “Between charges” choice by wrapping labels with minimum 48 dp height. Large text stacks metrics. Replaced the text-style All history control with a standard back icon and verified it returns to the session list. Full TalkBack, 200% text, RTL, landscape, tablet/foldable and contrast audit pending. |

## Upload blockers

1. **Signing:** the publisher confirmed a first release with no previous upload key. A dedicated local key is now prepared outside Git, with a Windows-encrypted password; see `SIGNING.md`. Rebuild and verify the final signed AAB after the public policy URL is available. Do not submit the unsigned AAB or debug-signed APK.
2. **Privacy:** the page in `docs/privacy.html` now identifies Charge Monitor and the supplied support/privacy email, `developeraisteps@gmail.com`. Public hosting is awaiting the publisher's choice; rebuild with its final `PRIVACY_POLICY_URL`. Current QA build has no public URL; its offline notice alone does not meet Play's external-link requirement.
3. **Console:** the publisher confirmed this is the package's first upload. Complete Data Safety, audience/content rating, no-ads/app-access and specialUse declaration. Provide a Start → ongoing notification/background → Stop demonstration video. Google reviews the use case; source review is not approval.
4. **Listing:** supply support contacts and real store graphics/screenshots. Production listing assets were not certified in this audit.
5. **Testing:** use internal testing and Play pre-launch checks, then physical-phone upgrade/restore and overnight tests. Check your account's closed-testing requirements. Same-day production release cannot be promised.

## Assessment and next work

Subjective engineering assessment: **7/10 as a focused beta**, not a store rating or competitor benchmark. Everyday features and clearer data limits are in place. The main gap is demonstrated reliability across phones, followed by accessibility and visual consistency. Before adding features, measure overnight recording, alarm delivery and monitoring overhead on Samsung, Xiaomi/Redmi, OnePlus and Pixel. Fix confirmed failures first, then improve translations and store presentation.

## Local artifacts

Files are under ignored `artifacts/release-audit/`; reports/screenshots also exist under `artifacts/six-features/`.

- `ChargeMonitor-v1.5.0-debug.apk`: SHA-256 `1833d2f83c20a329280b3b04201bed8a9a770f5c44caa1f92ee6851a2af44f05`.
- `ChargeMonitor-v1.5.0-UNSIGNED.aab`: SHA-256 `d14f86003278ff9381847c7f804cf434e5bf8db7597766f643eb66e19417ec82`.

Signing keys, caches, artifacts and unused private reference screenshots are excluded from Git. Source includes prior battery fixes, six additions, schemas, tests, docs and Android CI.

## Official requirements checked today

- [API target](https://support.google.com/googleplay/android-developer/answer/11926878): API 36 for new phone apps/updates from August 31, 2026.
- [Review/privacy](https://support.google.com/googleplay/android-developer/answer/9859455): policy link in app and listing.
- [Foreground services](https://support.google.com/googleplay/android-developer/answer/13392821): Console declaration, interruption impact and demonstration video.
- [Preview assets](https://support.google.com/googleplay/android-developer/answer/9866151): required icon, feature graphic and device screenshots.
- [Personal account testing](https://support.google.com/googleplay/android-developer/answer/14151465): applicable accounts need 12 continuously opted-in testers for 14 days before applying for production access.
