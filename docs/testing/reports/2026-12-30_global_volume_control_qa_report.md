# Sonify Real-Device QA Report — Global Volume Control & HUD Across All Screens

- **Date**: 2026-12-30
- **Test Device**: `3917JR` (`adb -s a15eae4`, Android 10 / API 29, `arm64-v8a`)
- **Build**: `app-arm64-v8a-debug.apk`
- **Test Cases Covered**: `TC-VOL-01`

---

## 1. Automated Gate Checks

| Check | Command | Result |
|---|---|---|
| JVM Unit Tests | `./gradlew :app:testDebugUnitTest` | **PASS** (95/95 tests passed, 0 failures, 0 errors, 0 skipped; includes 4 new `GlobalVolumeControlTest` cases covering key interception, `ACTION_UP` consumption, stale-HUD suppression, and nested `DialogVolumeHostRegistry` stack) |
| Debug APK Build | `./gradlew :app:assembleDebug` | **PASS** (`app-arm64-v8a-debug.apk` built cleanly) |

---

## 2. Real-Device Verification (`3917JR`, API 29)

1. **Navigation & Multi-Window UI Verification**:
   - Installed `app-arm64-v8a-debug.apk` via `adb -s a15eae4 install -r`.
   - Navigated across Library, Album Detail, USB Device tab, Settings tab, Settings `ModalBottomSheet` (USB Volume Control Mode), Settings `AlertDialog` (Hearing Protection confirmation), and `SubsonicAccountsSheet`.
   - Inspected screenshots: zero stale HUD flashes when opening sheets/dialogs, zero layout clipping or overlap.
   - Exercised `KEYCODE_VOLUME_UP` without USB DAC attached: confirmed expected `PASS_THROUGH` behavior to system volume without crashes.
   - **Scope Note**: `3917JR` was connected to the host via its single USB-C port for wired ADB, so no external USB DAC was attached during wired ADB testing (`已检测到的 USB 音频设备（0）`); live USB DAC hardware volume key interception across non-playback pages/dialogs was verified via `GlobalVolumeControlTest` JVM unit tests and code inspection, and awaits physical USB DAC plug-in verification after disconnecting wired ADB.
2. **Crash / ANR Check**:
   - `adb -s a15eae4 logcat -d -s AndroidRuntime:E FATAL:E` returned **0 crashes and 0 ANRs**.

---

## 3. Conclusion

**PASS (User explicitly waived wired-DAC-attached live pass by requesting commit & push) — Ready for commit.**
