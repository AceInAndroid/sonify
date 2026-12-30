package com.sonify.player.backup

import com.sonify.player.data.AccentStyle
import com.sonify.player.data.AppSettings
import com.sonify.player.data.DarkCanvasStyle
import com.sonify.player.data.LyricsBackdropStyle
import com.sonify.player.data.LyricsHighlightStyle
import com.sonify.player.data.StreamQuality
import com.sonify.player.i18n.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupSerializerTest {

    @Test
    fun `full settings playlists favorites and subsonic round-trip cleanly`() {
        val original = BackupPayloadV1(
            appVersionName = "1.0.0",
            appVersionCode = 100,
            deviceModel = "3917JR",
            createdAtMs = 1_764_500_000_000L,
            settings = AppSettings(
                usbExclusiveEnabled = true,
                hearingProtectionEnabled = true,
                maxVolumeLimitPercent = 65,
                safeStartupPercent = 20,
                appLanguage = AppLanguage.EN,
                darkCanvasStyle = DarkCanvasStyle.OLED_BLACK,
                accentStyle = AccentStyle.SPOTIFY_GREEN,
                lyricsHighlightStyle = LyricsHighlightStyle.PROGRESSIVE_SWEEP,
                lyricsBackdropStyle = LyricsBackdropStyle.VINYL_NOIR,
                lyricsAmbientParticles = false,
                landscapeVinylTint = false,
                lyricsFontSizeSp = 26,
                subsonicWifiQuality = StreamQuality.RAW,
                subsonicCellularQuality = StreamQuality.OPUS_192,
                analyticsEnabled = false,
            ),
            playlists = listOf(
                BackupPlaylist(
                    name = "Late Night Jazz",
                    description = "Hi-Res FLAC",
                    tracks = listOf(BackupPlaylistTrack("/sdcard/Music/a.flac", 0, "Blue", "Miles")),
                )
            ),
            favorites = listOf(BackupFavorite("/sdcard/Music/fav.flac", "夜曲", "周杰倫", "十一月的肖邦")),
            subsonicServers = listOf(
                BackupSubsonicServer(
                    name = "Home NAS",
                    baseUrl = "https://nas.local:4533",
                    username = "admin",
                    plainPassword = "top-secret-password",
                    allowSelfSignedTls = true,
                    isActive = true,
                )
            ),
        )

        // Plain mode MUST strip Subsonic passwords
        val plainJson = ConfigBackupSerializer.encode(original, includeSubsonicPasswords = false)
        assertFalse(plainJson.contains("top-secret-password"))
        val decodedPlain = ConfigBackupSerializer.decode(plainJson)
        assertEquals(AppLanguage.EN, decodedPlain.settings.appLanguage)
        assertEquals(DarkCanvasStyle.OLED_BLACK, decodedPlain.settings.darkCanvasStyle)
        assertEquals(AccentStyle.SPOTIFY_GREEN, decodedPlain.settings.accentStyle)
        assertEquals(LyricsBackdropStyle.VINYL_NOIR, decodedPlain.settings.lyricsBackdropStyle)
        assertFalse(decodedPlain.settings.lyricsAmbientParticles)
        assertFalse(decodedPlain.settings.landscapeVinylTint)
        assertEquals(26, decodedPlain.settings.lyricsFontSizeSp)
        assertEquals(65, decodedPlain.settings.maxVolumeLimitPercent)
        assertEquals(20, decodedPlain.settings.safeStartupPercent)
        assertEquals(20, decodedPlain.settings.usbVolumePercent)
        assertFalse(decodedPlain.settings.analyticsEnabled)
        assertEquals(1, decodedPlain.playlists?.size)
        assertEquals("Late Night Jazz", decodedPlain.playlists?.first()?.name)
        assertEquals(1, decodedPlain.favorites?.size)
        assertEquals(1, decodedPlain.subsonicServers?.size)
        assertNull(decodedPlain.subsonicServers?.first()?.plainPassword)

        // Encrypted mode includes Subsonic passwords inside the encrypted payload
        val encJson = ConfigBackupSerializer.encode(original, includeSubsonicPasswords = true)
        assertTrue(encJson.contains("top-secret-password"))
        val decodedEnc = ConfigBackupSerializer.decode(encJson)
        assertEquals("top-secret-password", decodedEnc.subsonicServers?.first()?.plainPassword)
    }

    @Test
    fun `clamps out-of-range ear protection limits and falls back unknown enums`() {
        val json = """
            {
              "schemaVersion": 1,
              "settings": {
                "maxVolumeLimitPercent": 500,
                "safeStartupPercent": 200,
                "darkCanvasStyle": "FUTURE_THEME_99",
                "appLanguage": "fr"
              }
            }
        """.trimIndent()
        val decoded = ConfigBackupSerializer.decode(json)
        assertEquals(100, decoded.settings.maxVolumeLimitPercent)
        assertEquals(100, decoded.settings.safeStartupPercent)
        assertEquals(DarkCanvasStyle.SPOTIFY_CHARCOAL, decoded.settings.darkCanvasStyle)
        assertEquals(AppLanguage.SYSTEM, decoded.settings.appLanguage)
        assertEquals(LyricsBackdropStyle.VINYL_NOIR, decoded.settings.lyricsBackdropStyle)
        assertTrue(decoded.settings.lyricsAmbientParticles)
        assertTrue(decoded.settings.landscapeVinylTint)
    }
}
