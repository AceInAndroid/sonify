# Sonify Real-Device QA Report — Lyrics Vinyl Noir Particles, Minimalist Exit & Landscape Vinyl × Lyrics

- **Date**: 2026-12-30
- **Test Device**: `3917JR` (`adb -s a15eae4`, Android 10 / API 29, `1080x2340`, `arm64-v8a`)
- **Build**: `app-universal-debug.apk`
- **Test Cases Covered**: `TC-LYR-LAND-01`, `TC-LYR-LAND-02`, `TC-LYR-LAND-03`, `TC-LYR-LAND-04`

---

## 1. Automated Gate Checks

| Check | Command | Result |
|---|---|---|
| i18n & CJK Scan | `python3 scripts/check_i18n.py --strict --sync-doc --scan-hardcoded` | **PASS** (975 keys synchronized `en`/`zh`, 0 placeholder mismatches, 0 hardcoded CJK literals in `ui/`) |
| JVM Unit Tests | `./gradlew :app:testDebugUnitTest` | **PASS** (100/100 tests across 25 suites passed, 0 failures, 0 errors, 0 skipped; includes new `VinylParticleEngineTest`, updated `ImmersiveBarRuleTest`, and updated `ConfigBackupSerializerTest`) |
| Debug APK Build | `./gradlew :app:assembleDebug` | **PASS** (`app-universal-debug.apk` built cleanly) |

---

## 2. Real-Device Verification (`3917JR`, API 29)

1. **Portrait NowPlaying Header & Landscape Entry (`TC-LYR-LAND-02`)**:
   - Installed `app-universal-debug.apk` via `adb -s a15eae4 install -r`.
   - Verified `NowPlayingScreen` portrait top bar: `正在播放自 / 全部歌曲` centered cleanly above the spinning vinyl disc with the new Landscape icon button on the top-right.
2. **Portrait Lyrics Vinyl Noir Atmosphere & Minimalist Exit (`TC-LYR-LAND-01`)**:
   - Switched backdrop style via live style panel to `黑胶微尘` (`LyricsBackdropStyle.VINYL_NOIR`) and verified pitch-black obsidian backdrop with gentle peripheral cover-colored glow and subtle edge dust particles avoiding the central lyric reading zone.
   - Verified minimalist top-left `<` exit button in expanded state and ultra-subtle ghost `<` icon in Zen hidden-controls state; tapping the ghost `<` icon returned immediately to `NowPlayingScreen`.
3. **Landscape Vinyl × Lyrics Split Layout & Interactions (`TC-LYR-LAND-02`, `TC-LYR-LAND-03`)**:
   - Entered landscape from both `NowPlayingScreen` and `LyricsOverlayView` (`mCurrentRotation=ROTATION_90`, `2340x1080`, zero Activity recreation, zero audio interruption).
   - Verified full-screen landscape layout: left `<` + `千里之外 - 周杰倫`, synced left-aligned lyrics with smooth progressive sweep and vertical fade, cover-accent slim progress bar, prev / capsule play-pause / next + heart; right oversized cover-tinted rotating vinyl disc, rim dust particles, and 3 top-right utility icons (Keep Screen On, Style Drawer, Exit Landscape).
   - Verified Keep Screen On toggle toast (`已开启横屏常亮`), Style Drawer open/dismiss, live toggling `黑胶封面氛围着色` OFF (classic charcoal vinyl) and back ON, hardware `KEYCODE_VOLUME_UP` handling, and exiting landscape via `<` back to `ROTATION_0` portrait `NowPlayingScreen` and collapsing cleanly to Library without stuck orientation.
4. **Crash / ANR Check**:
   - `adb -s a15eae4 logcat -d -s AndroidRuntime:E FATAL:E` returned **0 crashes and 0 ANRs**.

---

## 3. Live USB DAC Addendum (`192.168.31.233:5555` WiFi ADB + MOONRIVER 3)

- **Connection**: Enabled WiFi ADB (`192.168.31.233:5555`), unplugged wired ADB, and attached **Moondrop MOONRIVER 3** USB DAC.
- **Verified Live Telemetry (`logcat -s HiFiAudio`)**:
  - `AC Header: bcdADC=0x0200 → UAC2`, `Feature Unit: id=10 src=3 masterVol=0 chVol=2`
  - Negotiated live stream: `48kHz / 32-bit` (`feedback[16.16 shift=0]: raw=0x00060000 → 设备 48000.0 Hz`)
  - Subsonic NAS streaming (`极空间`) → `USB 独占 48k/32b` verified on `NowPlayingScreen` (`25% / -60.0 dB`, `护耳上限 60%`).
  - Pressed `KEYCODE_VOLUME_UP` in `LandscapeVinylLyricsView`: Sonify in-app **Hardware Ear-Guard Volume HUD** rendered cleanly at top (`硬件音量 · MOONRIVER 3 · 27% · -58.4 dB`) with zero system volume bar bleed-through and **0 crashes / 0 ANRs** in `logcat`.

---

## 4. Conclusion

**PASS — All automated gates, portrait/landscape UI flows, and live `MOONRIVER 3` USB DAC hardware volume checks verified cleanly with zero crashes or layout defects.**
