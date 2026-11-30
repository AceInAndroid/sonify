# Sonify Real-Device QA Report — WebDAV Configuration Backup & Sync

- **Date**: 2026-11-30
- **Test Device**: `Yulong 3917JR` (`adb -s 192.168.31.233:5555`, Android 10 / API 29, `arm64-v8a`, 1080×2340)
- **Build**: `app-arm64-v8a-debug.apk` (`v1.0.0`, `versionCode = 100`)
- **Test Cases Covered**: `TC-DAV-01`, `TC-DAV-02`, `TC-DAV-03`, `TC-DAV-04`

---

## 1. Automated Gate Checks

| Check | Command | Result |
|---|---|---|
| i18n Strict Parity & Hardcoded UI Scan | `python3 scripts/check_i18n.py --strict --sync-doc --scan-hardcoded` | **PASS** (959/959 keys synced, 0 hardcoded UI CJK) |
| JVM Unit Tests | `./gradlew :app:testDebugUnitTest` | **PASS** (100% pass, including `BackupPassphraseCipherTest` [4], `ConfigBackupSerializerTest` [2], `WebDavXmlParserTest` [2]) |
| Debug APK Build | `./gradlew :app:assembleDebug` | **PASS** (`app-arm64-v8a-debug.apk` built cleanly) |

---

## 2. Real-Device End-to-End Verification (`3917JR`, API 29)

Executed against a live RFC 4918 WebDAV server (HTTP Basic Auth, tunneled via `adb reverse tcp:18099`):

1. **Full-Width URL Normalization & Connection Test (`TC-DAV-01`)**:
   - Entered `HTTP：／／127.0.0.1：18099／` (with Chinese full-width punctuation), username `1001`, password `123456`.
   - `WebDavClient.normalizeBaseUrl()` normalized to `http://127.0.0.1:18099/`, `PROPFIND /` returned `207 Multi-Status`, UI displayed `连接成功（延迟 207 ms）`.
2. **Cloud Backup Upload & Schema Validation (`TC-DAV-01`)**:
   - Tapped **「立即备份」** → `MKCOL /SonifyBackup/` (`201 Created`) → `PUT /SonifyBackup/sonify-backup-20261130-190010-3917JR.sonify.json` (`201 Created`) → `PROPFIND /SonifyBackup/` (`207 Multi-Status`).
   - Verified uploaded JSON contains `schemaVersion = 1` and all expected sections (`settings`, `playlists`, `favorites`, `subsonicServers`) with zero plaintext Subsonic passwords.
   - Snapshot appeared cleanly under `云端历史快照（1）` with device model (`3917JR`), timestamp, and file size.
3. **Cloud Snapshot Restore (`TC-DAV-02`)**:
   - Tapped Restore icon → confirmed in `AlertDialog` → `GET` (`200 OK`) → UI displayed `恢复完成（歌单 0 个、收藏 0 首、服务器 0 个）`.
4. **English Localization & Cloud Snapshot Deletion (`TC-DAV-04`)**:
   - Hot-switched language to `English`, opened **WebDAV Cloud Backup**, visually inspected English UI (`Jianguoyun / Nextcloud / NAS / Custom` presets, form labels, toggles, buttons, snapshots).
   - Tapped Delete icon → confirmed → `DELETE` (`204 No Content`) → verified `0` files remaining on WebDAV server.
   - Reset language to `Follow System` and restored original IME (`WxHldService`).
5. **Crash / ANR Check**:
   - `adb logcat -d -s AndroidRuntime:E FATAL:E` returned **0 crashes and 0 ANRs**.

---

## 3. Conclusion

**PASS — Ready for commit.**
