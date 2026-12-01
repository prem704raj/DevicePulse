# Data Safety worksheet — DevicePulse 1.0.0

Draft for publisher review; not submitted. Google Play defines collection as transmitting data off the device; data processed only on the device generally is not collection. DevicePulse **does not declare the `INTERNET` permission** and has no developer backend, ads, or analytics SDKs. Inspect the final signed bundle before confirming answers in Play Console. Source: https://support.google.com/googleplay/android-developer/answer/10787469

| Data handled | Local purpose | Stored / transmitted |
|---|---|---|
| Battery readings, charging history, screen state, uptime/deep sleep | Battery monitoring, health estimation & drain analytics | Room (`pulse.db`) and local DataStore preferences only; exported/restored solely via user-chosen file |
| Charger labels & session attributions | Charger & cable benchmarking | Stored locally in Room; included only in user-triggered JSON backups or CSV session exports |
| Device model, OS, memory, display specs | Device summary & share report | Queried locally on demand via standard public OS APIs; never stored |

**Proposed Data Safety review for v1.0.0:**
- **No off-device developer collection or sharing:** DevicePulse has no `INTERNET` permission, no accounts, no ads, and no telemetry SDKs.
- **User-initiated document export/import:** JSON backups, CSV session exports, and JSON restores use Android's Storage Access Framework (`CreateDocument` / `OpenDocument`); the chosen provider may be cloud-backed independently of DevicePulse. Exports are unencrypted.
- **Backups excluded:** `android:allowBackup="false"`, `android:fullBackupContent="false"`, and `data_extraction_rules.xml` exclude app storage from cloud backups and device transfers.
- **Deletion:** Users can clear all battery history in Settings → Data & backup, delete individual charger profiles, or uninstall/clear app storage to remove all local data.
