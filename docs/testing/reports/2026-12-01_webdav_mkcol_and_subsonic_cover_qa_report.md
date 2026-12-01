# Sonify Real-Device QA Report — WebDAV MKCOL 400 Fix & Subsonic Cover/Lyrics Fix

- **Date**: 2026-12-01
- **Test Device**: `Yulong 3917JR` (`adb -s 192.168.31.233:5555`, Android 10 / API 29, `arm64-v8a`) + **TANCHJIM-SPACE II** USB DAC + **极空间** (`zmusicv2`, Subsonic API 1.16.1)
- **Build**: `app-arm64-v8a-debug.apk`

---

## 1. Root Causes & Fixes

1. **WebDAV `MKCOL` HTTP 400 Bad Request on NAS (Port 5005)**:
   - `WebDavClient.ensureDirectory()` previously sent `MKCOL` with `EMPTY_BODY` (`Content-Length: 0`) unconditionally to every path segment without checking existence first.
   - Fixed in `WebDavClient.kt`: probes `PROPFIND (Depth: 0)` first to skip existing NAS parent shares/directories, sends RFC 4918 bodyless `MKCOL` (`body = null`), falls back between no-trailing-slash and trailing-slash on `400`, and URL-encodes path segments via `HttpUrl.Builder.addPathSegment()`.
   - Added raw `ServerSocket` unit test in `WebDavXmlParserTest.kt` simulating a strict NAS WebDAV server rejecting `MKCOL` on `/home/` or with `Content-Length`.
2. **Subsonic Covers Missing in All Coil `AsyncImage` Views**:
   - `SubsonicCoverFetcher.Factory` implemented `Fetcher.Factory<String>`, but Coil 2.7's built-in `StringMapper` maps every `String` to `android.net.Uri` before invoking `Fetcher.Factory`, causing `SubsonicCoverFetcher` to be skipped across Library, Albums, Artists, Playlists, MiniPlayer, and VinylDisc.
   - Fixed in `CoverArtSupport.kt`: changed `SubsonicCoverFetcher.Factory` to `Fetcher.Factory<android.net.Uri>` matching `data.scheme == SubsonicUri.COVER_SCHEME`, and updated `resolveCoilModel()` to return `Uri.parse(coverPath)`.
3. **Subsonic & LRCLIB Lyrics Matching Resilience**:
   - Enhanced `SubsonicClient.getLyricsForSong()` to handle English `"Unknown Artist"`, split multi-artist strings (`/`, `,`, `、`, `&`), and fall back cleanly to title-only `getLyrics`.
   - Enhanced `LyricsRepository` LRCLIB fallback with title/artist normalization (stripping `.flac`/`.mp3` extensions and `(feat. ...)`/`(Live)` suffixes).

---

## 2. Verification Results

- **JVM Unit Tests**: `./gradlew :app:testDebugUnitTest` — **100% PASS**.
- **Real-Device Verification on `3917JR` with 极空间 (`zmusicv2`)**:
  - Switched to **极空间** in Library → high-res album covers loaded immediately across the entire album grid (`cache/subsonic_covers` populated to 15 cached cover files).
  - Played `Rich & Sad` (`Post Malone · beerbongs & bentleys`) over **TANCHJIM-SPACE II** (`FLAC → USB 独占 44.1k/32b`) → spinning vinyl cover + dynamic ambient glow + live single-line lyric preview + full-screen synced **`Subsonic`** lyrics all rendered cleanly.
  - Zero crashes and zero ANRs in `logcat`.

**PASS — Ready for commit.**
