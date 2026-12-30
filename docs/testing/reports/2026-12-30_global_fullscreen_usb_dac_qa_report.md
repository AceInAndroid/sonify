# Sonify Real-Device QA Report — Global Fullscreen Edge-to-Edge & USB DAC Soul Verification

- **Date**: 2026-12-30
- **Test Device**: `3917JR` (`adb -s 192.168.31.233:5555` WiFi ADB, Android 10 / API 29, `1080x2340`, `arm64-v8a`)
- **USB DAC**: **Moondrop MOONRIVER 3** (`VID 0x35D8 · PID 0x43DA`, UAC2 High-Speed)
- **Build**: `app-universal-debug.apk`
- **Test Cases Covered**: `TC-IMM-FULL-01`

---

## 1. Automated Gate Checks

| Check | Command | Result |
|---|---|---|
| i18n & CJK Scan | `python3 scripts/check_i18n.py --strict --sync-doc --scan-hardcoded` | **PASS** (975 keys synchronized `en`/`zh`, 0 placeholder mismatches, 0 hardcoded CJK literals in `ui/`) |
| JVM Unit Tests | `./gradlew :app:testDebugUnitTest` | **PASS** (101/101 tests passed across 25 suites, 0 failures, 0 errors, 0 skipped; includes new `defaultAppSettings_enablesGlobalFullscreenAcrossAllNonPlayerTabs` in `ImmersiveBarRuleTest`) |
| Debug APK Build | `./gradlew :app:assembleDebug` | **PASS** (`app-universal-debug.apk` built cleanly) |

---

## 2. Real-Device Verification (`3917JR` + `MOONRIVER 3` via WiFi ADB)

1. **Global Full-Screen Immersion Across All Pages (`TC-IMM-FULL-01`)**:
   - Default `ImmersiveScope.GLOBAL` applied cleanly across the entire app with zero system status bar or navigation bar leaks:
     - **USB Device Screen (Soul Page)**: Verified `MOONRIVER 3` exclusive lock (`44100 Hz`, `32b / 4B`, `Feedback 44099.6 Hz`, `176ms · 0/0/0` underruns) + expanded Engineering Diagnostics (`UAC2 AC 接口 2 · Clock ID 1`, `alt=1..4`) completely full-screen.
     - **Library (Local Songs & Subsonic Remote)**, **Global Search**, **Settings**: All verified edge-to-edge full-screen with crisp bottom tab spacing and zero system navigation bar.
     - **ModalBottomSheets (`OutputDeviceSheet`)**: Verified `contentWindowInsets = { sonifyBottomSheetWindowInsets() }` + Dialog window focus re-application on Android 10 (API 29) eliminated the bottom navigation bar leak completely.
     - **Now Playing (Portrait & Landscape)** + **Vinyl Noir Lyrics** + **Hardware Ear-Guard Volume HUD (`60% / -32.0 dB` ceiling)**: All verified full-screen with live `MOONRIVER 3` audio streaming.
2. **Crash / ANR Check**:
   - `adb -s 192.168.31.233:5555 logcat -d -s AndroidRuntime:E FATAL:E` returned **0 crashes and 0 ANRs**.

---

## 3. Conclusion

**PASS — Global full-screen immersion across all pages & bottom sheets and live MOONRIVER 3 USB DAC telemetry verified cleanly on `3917JR` (Android 10 / API 29).**
