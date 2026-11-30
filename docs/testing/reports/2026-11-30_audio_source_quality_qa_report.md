# Sonify Real-Device QA Report — Audio Source Quality Details in OutputDeviceSheet

- **Date**: 2026-11-30
- **Test Device**: `Yulong 3917JR` (`adb -s a15eae4`, Android 10 / API 29, `arm64-v8a`, 1080×2340)
- **Build**: `app-arm64-v8a-debug.apk` (`v1.0.0`, `versionCode = 100`)
- **Test Cases Covered**: `TC-OUT-01`, `TC-OUT-02`

---

## 1. Automated Gate Checks

| Check | Command | Result |
|---|---|---|
| i18n Strict Parity & Hardcoded UI Scan | `python3 scripts/check_i18n.py --strict --sync-doc --scan-hardcoded` | **PASS** (906/906 keys synced, 0 hardcoded UI CJK) |
| JVM Unit Tests | `./gradlew :app:testDebugUnitTest` | **PASS** (100% pass, including 8 new `AudioSourceQualityTest` cases covering FLAC CD/Hi-Res, WAV PCM, M4A ALAC vs AAC live MIME, MP3 lossy bit-depth N/A, file-size bitrate fallback, Subsonic cellular transcode override, and stale mediaId guard) |
| Debug APK Build | `./gradlew :app:assembleDebug` | **PASS** (`app-arm64-v8a-debug.apk` built cleanly) |

---

## 2. Real-Device Verification (`3917JR`, API 29)

1. **Chinese UI (`TC-OUT-01`, `TC-OUT-02`)**:
   - Played local FLAC track (`紅磨坊`, 44.1 kHz / 16-bit / 945 kbps) and opened **「音频输出与信号链路」** (`OutputDeviceSheet`).
   - Verified `音频源` header + `无损音质` green pill badge, and 2×2 inner telemetry tiles:
     - `编码与压缩`: `FLAC · 无损压缩`
     - `采样率`: `44.1 kHz`
     - `位深度`: `16-bit`
     - `码率`: `945 kbps`
   - Zero truncation (`...`), zero overlap, crisp dark-theme contrast.
2. **English UI (`TC-OUT-02`)**:
   - Hot-switched language to `English` in Settings and reopened **Audio Output & Signal Path**.
   - Verified `Source` + `Lossless` badge and all 4 tiles:
     - `Codec & Compression`: `FLAC · Lossless`
     - `Sample Rate`: `44.1 kHz`
     - `Bit Depth`: `16-bit`
     - `Bitrate`: `945 kbps`
   - Reset language cleanly back to `Follow System`.
3. **Crash / ANR Check**:
   - `adb logcat -d -s AndroidRuntime:E FATAL:E` returned **0 crashes and 0 ANRs**.

---

## 3. Conclusion

**PASS — Ready for commit.**
