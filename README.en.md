# C2 Monitor — Offline Ride Recorder for QiCYCLE C2 / EC2 (overseas version)

An **offline, read-only BLE** Android app that replaces the discontinued vendor app on your own bike: scan and connect → read speed/battery → record rides locally (BLE speed + GPS track) → review history, stats and export.

## Scope and boundaries

- **Bikes**: overseas QiCYCLE C2 / EC2 only (including EC2-G, EC2-CAN, EC2-UART). No EF1 / R1 / T2.
- **Read-only**: subscribes to the `0x86` status notification only. No vehicle control writes, no firmware flashing.
- **Offline**: **no `INTERNET` permission** in the manifest. No login, no cloud sync, no third-party runtime libraries.
- **Your data only**: intended for bikes and devices you legally own.
- **Version**: `v1.0-beta` (beta). See [docs/CHANGELOG.md](docs/CHANGELOG.md).

## Features

- Auto-scans and connects to a bike named `C2`; reads battery (`payload[2]`), speed (`payload[3]/4` km/h) and raw pulse from status frames every ~2 seconds.
- Live screen: speed, battery, trip distance, timer (seconds), GPS status with coordinates/accuracy, notification-bar connection state.
- Recording state machine: manual start/pause/resume/finish, plus auto-start, auto-pause/resume, auto-stop, leave-bike stop and process-kill recovery.
- Speed source is strictly BLE: GPS is used only for track drawing, leave-bike detection and stop assistance — never for speed/distance integration.
- History and stats: local SQLite persistence, ride details, dual speed/battery line chart with time axis, offline track sketch with replay, statistics screen.
- Settings: master switch for auto-record; thresholds are read-only.
- Export: CSV (samples) and GPX 1.1 (track) written as local files and shared via the system, from the ride summary screen.

Auto-record rules (also shown in Settings):
- Auto-start: BLE speed ≥8 km/h for 10 s (BLE only, no GPS fallback)
- Auto-pause/resume: ≤0.5 km/h for 15 s pauses; >2 km/h for 5 s resumes
- Auto-stop: ≤1 km/h for 2 minutes → notification first, save after 10 s with no action
- Leave-bike: ≥80 m for 45 s, requiring ≥5 GPS fixes with accuracy ≤25 m
- BLE disconnect for 20 s ends the ride; after a process kill, if the last sample is older than 60 s the ride ends at that sample

## Project layout

```
.
├── app/
│   ├── build.gradle.kts            # Android app build (zero third-party dependencies)
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml # permissions, service, activities; no INTERNET
│       │   ├── java/com/example/c2monitor/
│       │   │   ├── C2Protocol.java / C2FrameParser.java  # SLIP + CRC16 + 0x86 parsing
│       │   │   ├── data/           # SQLite contract, helper, repository
│       │   │   ├── domain/         # recording / auto logic / charts / track pure functions
│       │   │   ├── service/        # foreground service: BLE + GPS + 1 Hz recording
│       │   │   ├── ui/             # activities, charts, export, settings
│       │   │   └── debug/          # virtual demo ride
│       │   └── res/                # layouts, drawables, values
│       └── java_check/             # plain-Java assertions (run manually, see below)
├── docs/
│   ├── CHANGELOG.md                # release notes
│   └── ble-protocol.md             # statically analyzed protocol facts
├── scripts/build.sh                # downloads JDK 17 + Android SDK on first build
├── build.gradle.kts / settings.gradle.kts
└── README.md / README.en.md
```

## Build

Requires JDK 17, Android SDK 34 and Gradle 8.9. `scripts/build.sh` downloads the toolchain on first build (several hundred MB, network required for the toolchain only — the app itself is offline).

```bash
./scripts/build.sh
# output: out/c2-monitor-debug.apk
```

With a local toolchain:

```bash
cmd //c "tools\build_env.bat assembleDebug --no-daemon"   # Windows
cp app/build/outputs/apk/debug/app-debug.apk out/c2-monitor-debug.apk
```

## Install and permissions

1. Install `out/c2-monitor-debug.apk` (allow installation from unknown sources).
2. On first launch grant: Nearby devices (BLE scan/connect), precise location, notifications.
3. On some Chinese ROMs you must also enable auto-start, background running and unrestricted battery usage for reliable background recording.
4. Power on the bike; the app automatically scans for a device named `C2`. Speed and battery appear once connected.

## Regression checks

`app/src/java_check/` contains plain-Java assertion checks (no JUnit). Compile and run them; each should print `ALL PASS`:

```bash
javac -encoding UTF-8 -cp app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes \
  -d /tmp/c2check app/src/java_check/*.java
for f in app/src/java_check/*Check.java; do
  java -cp "/tmp/c2check:app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes" \
    "$(basename "$f" .java)"
done
```

## Known limitations

- Only supports bikes broadcasting the name `C2` with the UUIDs documented here; other firmware needs separate protocol analysis.
- Speed comes only from BLE status frames; on disconnect the live speed shows 0 and the ride ends after 20 s.
- The GPS track is an offline sketch (no map tiles, no navigation); accuracy depends on your phone and environment.
- Beta quality: validate long rides and background behavior on your own device.

## Protocol and safety

Protocol facts (service/characteristic UUIDs, SLIP, CRC16, status frame layout) are in [docs/ble-protocol.md](docs/ble-protocol.md). This repository contains no vehicle write commands, no OTA/firmware code and no cloud login. Use it only with bikes you legally own.

MIT licensed — see [LICENSE](LICENSE).
