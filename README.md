# DevicePulse 1.0.0

100% offline Android battery lab, charger benchmark, and device hardware summary. Zero `INTERNET` permission, zero `PACKAGE_USAGE_STATS` special app access, zero ads, zero analytics, and no account, root, or ADB required.

## Build

Install Android SDK Platform 36 and Build Tools 36.0.0. Use JDK 17. Set `ANDROID_HOME` or configure `sdk.dir` in `local.properties`.

Windows PowerShell:

    $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
    .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug --max-workers=1
    .\gradlew.bat :app:assembleRelease :app:bundleRelease --max-workers=1
    .\gradlew.bat :app:connectedDebugAndroidTest

## Core Features

- **Live**: Context-aware battery ring (plug source, charging speed tier badge such as Slow/Standard/Fast/Super fast charge, Android 14+ charging policy, target limit & 100% ETA, active charge wear cost vs **"Since last charge"** auto-resetting cycle card with manual Reset, SOT, screen-off time, deep sleep %, drained mAh/Wh, and remaining time estimate), dual-cell (`2S`) compensation mode, live 30-second rolling cable meter (`Min / Avg / Max W` & `mA` with Reset), Picture-in-Picture mini telemetry window (`API 26+`), net battery power (`W`), instant current (`mA`), voltage (`V`), temperature (`°C` / `°F`), OS + logged drain cycle counts, guided 3-session calibration progress with one-tap 80% Partial health switch, estimated capacity (`mAh`) & session health trend chart, interactive 24h scrubbable charts (`Level`, `Power`, `Temp`), and user-started `MonitorService` (`specialUse`) with live notification charging progress bar and optional live `%` or temp status-bar icon.
- **History**:
  - **Summary**: Day, 7-day, and 30-day windows with observed coverage, connected/unplugged energy (`Wh`), screen-on/off drain, deep sleep %, interactive scrubbable charts, capacity trend chart, daily bars, and breakdowns.
  - **Sessions**: Retained charging sessions with plug-source filter (`All | AC | USB | Wireless`), 0–100 quality scores, Li-Ion cycle wear score (`0.22` cycles 0→80% vs `0.78` cycles 80→100%), overall + screen-off avg/peak wattage, wattage-vs-% tapering curves, interactive multi-metric session charts, and individual noisy-session deletion.
- **Chargers Lab**: Save chargers, tag completed sessions, and compare real-world speeds (`>=15%` gain, `>=10 min`) by median wattage, peak wattage, screen-off wattage, minutes per +10%, and max temperature (`°C` / `°F`).
- **Device**: Clean system & hardware overview with shareable summary report, safe Android Settings shortcuts (About phone, Storage, Battery usage/Saver, Display), RAM & storage bars, uptime & deep sleep since boot, battery thermal/health status, and display resolution/refresh modes.
- **Settings**: Single-page Settings covering `°C` / `°F` temperature unit, recording interval & status-bar `%`/temp icon, `1%`/`1°` charge/low-battery/heat/cold alarms plus `100% Full` alert, optional 60s repeating charge alarm reminder, quiet hours, unplug auto-dismiss & native channel sound link, design capacity presets + dual-cell (`2S`) + Partial (`>=20%`) / Standard (`>=40%`) capacity mode, Dark/Light/Transparent widget appearance, Material You dynamic color & AMOLED black theme, restorable JSON backup & clean sessions CSV export, and permissions/privacy overview.
- **System surfaces**: Adaptive monochrome launcher icon, `4x2` `BatteryWidget`, `2x1` `CompactBatteryWidget`, `1x1` `TinyBatteryWidget` (each supporting Dark/Light/Transparent themes and interactive `Start live` / `Stop live` toggle), and Quick Settings `PulseTileService`.

## Schema & Migrations

Room `PulseDb` (`v5`, schemas `1.json`–`5.json`) supports `v1 → v2 → v3 → v4 → v5` and direct upgrades, preserving all battery samples, sessions (with screen-off wattage columns), daily summaries, gaps, charger profiles, and persistent `discharge_cycle` tracking.
