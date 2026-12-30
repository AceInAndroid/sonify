package com.sonify.player.backup

import com.sonify.player.data.AccentStyle
import com.sonify.player.data.AppSettings
import com.sonify.player.data.AudioFocusPolicy
import com.sonify.player.data.BitDepthPref
import com.sonify.player.data.BufferSizePref
import com.sonify.player.data.CoverStyle
import com.sonify.player.data.DarkCanvasStyle
import com.sonify.player.data.DownloadStorageMode
import com.sonify.player.data.ImmersiveScope
import com.sonify.player.data.ImportMode
import com.sonify.player.data.LyricsAlignment
import com.sonify.player.data.LyricsBackdropStyle
import com.sonify.player.data.LyricsFontFamily
import com.sonify.player.data.LyricsFontSize
import com.sonify.player.data.LyricsHighlightStyle
import com.sonify.player.data.LyricsLineSpacing
import com.sonify.player.data.MinDurationFilter
import com.sonify.player.data.SampleRatePolicy
import com.sonify.player.data.StreamQuality
import com.sonify.player.data.VolumeMode
import com.sonify.player.i18n.AppLanguage
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sonify 配置备份 JSON 序列化与反序列化器（纯 Kotlin + org.json，100% JVM 可单测）。
 *
 * 安全与兼容设计：
 * 1. 所有枚举字段遇到未来未知值时平滑回退默认值；
 * 2. 强制钳位护耳音量上限 [10..100] 与安全起步音量 [5..maxLimit]，防止异常备份破坏护耳保护；
 * 3. `includeSubsonicPasswords = false` 时绝不序列化任何 Subsonic 密码字段。
 */
object ConfigBackupSerializer {

    fun encode(
        payload: BackupPayloadV1,
        includeSubsonicPasswords: Boolean = false,
    ): String {
        val root = JSONObject()
        root.put("schemaVersion", payload.schemaVersion)
        root.put("appVersionName", payload.appVersionName)
        root.put("appVersionCode", payload.appVersionCode)
        root.put("deviceModel", payload.deviceModel)
        root.put("createdAtMs", payload.createdAtMs)
        root.put("settings", encodeSettings(payload.settings))

        payload.playlists?.let { list ->
            val arr = JSONArray()
            list.forEach { pl ->
                val plObj = JSONObject().apply {
                    put("name", pl.name)
                    put("description", pl.description)
                    put("sortField", pl.sortField)
                    put("sortAscending", pl.sortAscending)
                    val tArr = JSONArray()
                    pl.tracks.forEach { t ->
                        tArr.put(JSONObject().apply {
                            put("trackPath", t.trackPath)
                            put("position", t.position)
                            put("title", t.title)
                            put("artist", t.artist)
                        })
                    }
                    put("tracks", tArr)
                }
                arr.put(plObj)
            }
            root.put("playlists", arr)
        }

        payload.favorites?.let { favs ->
            val arr = JSONArray()
            favs.forEach { fav ->
                arr.put(JSONObject().apply {
                    put("trackPath", fav.trackPath)
                    put("title", fav.title)
                    put("artist", fav.artist)
                    put("album", fav.album)
                })
            }
            root.put("favorites", arr)
        }

        payload.subsonicServers?.let { servers ->
            val arr = JSONArray()
            servers.forEach { srv ->
                arr.put(JSONObject().apply {
                    put("name", srv.name)
                    put("baseUrl", srv.baseUrl)
                    put("username", srv.username)
                    if (includeSubsonicPasswords && !srv.plainPassword.isNullOrEmpty()) {
                        put("password", srv.plainPassword)
                    }
                    put("useLegacyAuth", srv.useLegacyAuth)
                    put("allowSelfSignedTls", srv.allowSelfSignedTls)
                    if (srv.musicFolderId != null) put("musicFolderId", srv.musicFolderId)
                    put("isActive", srv.isActive)
                })
            }
            root.put("subsonicServers", arr)
        }

        return root.toString(2)
    }

    fun decode(jsonText: String): BackupPayloadV1 {
        val root = JSONObject(jsonText)
        val version = root.optInt("schemaVersion", 0)
        require(version >= 1) { "Unsupported backup schemaVersion: $version" }

        val settingsObj = root.optJSONObject("settings") ?: JSONObject()
        val settings = decodeSettings(settingsObj)

        val playlists = root.optJSONArray("playlists")?.let { arr ->
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                val tracksArr = obj.optJSONArray("tracks")
                val tracks = if (tracksArr != null) {
                    List(tracksArr.length()) { j ->
                        val t = tracksArr.getJSONObject(j)
                        BackupPlaylistTrack(
                            trackPath = t.optString("trackPath", ""),
                            position = t.optInt("position", j),
                            title = t.optString("title", ""),
                            artist = t.optString("artist", ""),
                        )
                    }.filter { it.trackPath.isNotBlank() }
                } else emptyList()
                BackupPlaylist(
                    name = obj.optString("name", "").trim(),
                    description = obj.optString("description", ""),
                    sortField = obj.optString("sortField", "CUSTOM"),
                    sortAscending = obj.optBoolean("sortAscending", true),
                    tracks = tracks,
                )
            }.filter { it.name.isNotBlank() }
        }

        val favorites = root.optJSONArray("favorites")?.let { arr ->
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                BackupFavorite(
                    trackPath = obj.optString("trackPath", ""),
                    title = obj.optString("title", ""),
                    artist = obj.optString("artist", ""),
                    album = obj.optString("album", ""),
                )
            }.filter { it.trackPath.isNotBlank() }
        }

        val subsonicServers = root.optJSONArray("subsonicServers")?.let { arr ->
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                BackupSubsonicServer(
                    name = obj.optString("name", "").trim(),
                    baseUrl = obj.optString("baseUrl", "").trim(),
                    username = obj.optString("username", "").trim(),
                    plainPassword = obj.optString("password", "").takeIf { it.isNotEmpty() },
                    useLegacyAuth = obj.optBoolean("useLegacyAuth", false),
                    allowSelfSignedTls = obj.optBoolean("allowSelfSignedTls", false),
                    musicFolderId = obj.optString("musicFolderId", "").takeIf { it.isNotEmpty() },
                    isActive = obj.optBoolean("isActive", false),
                )
            }.filter { it.baseUrl.isNotBlank() && it.username.isNotBlank() }
        }

        return BackupPayloadV1(
            schemaVersion = version,
            appVersionName = root.optString("appVersionName", ""),
            appVersionCode = root.optInt("appVersionCode", 0),
            deviceModel = root.optString("deviceModel", ""),
            createdAtMs = root.optLong("createdAtMs", 0L),
            settings = settings,
            playlists = playlists,
            favorites = favorites,
            subsonicServers = subsonicServers,
        )
    }

    private fun encodeSettings(s: AppSettings): JSONObject = JSONObject().apply {
        put("usbExclusiveEnabled", s.usbExclusiveEnabled)
        put("sampleRatePolicy", s.sampleRatePolicy.name)
        put("bitDepthPref", s.bitDepthPref.name)
        put("bufferSizePref", s.bufferSizePref.name)

        put("volumeMode", s.volumeMode.name)
        put("hearingProtectionEnabled", s.hearingProtectionEnabled)
        put("maxVolumeLimitPercent", s.maxVolumeLimitPercent)
        put("safeResetOnPlugEnabled", s.safeResetOnPlugEnabled)
        put("safeStartupPercent", s.safeStartupPercent)
        put("volumeStepPercent", s.volumeStepPercent)

        put("feedbackControlEnabled", s.feedbackControlEnabled)
        put("resetAltOnRateChange", s.resetAltOnRateChange)

        put("audioFocusPolicy", s.audioFocusPolicy.name)
        put("gaplessEnabled", s.gaplessEnabled)
        put("fadeEnabled", s.fadeEnabled)
        put("pauseOnUnplug", s.pauseOnUnplug)
        put("rememberPosition", s.rememberPosition)

        put("scanDirs", JSONArray(s.scanDirs))
        put("importMode", s.importMode.name)
        put("minDurationFilter", s.minDurationFilter.name)

        put("appLanguage", s.appLanguage.storageKey)
        put("coverStyle", s.coverStyle.name)
        put("darkCanvasStyle", s.darkCanvasStyle.name)
        put("accentStyle", s.accentStyle.name)
        put("ambientBackground", s.ambientBackground)
        put("immersiveMusicMode", s.immersiveMusicMode)
        put("immersiveScope", s.immersiveScope.name)
        put("immersiveHideStatusBar", s.immersiveHideStatusBar)
        put("immersiveHideNavBar", s.immersiveHideNavBar)
        put("immersiveKeepScreenOn", s.immersiveKeepScreenOn)

        put("lyricsShowMiniPreview", s.lyricsShowMiniPreview)
        put("lyricsAutoOnlineSearch", s.lyricsAutoOnlineSearch)
        put("lyricsFontSize", s.lyricsFontSize.name)
        put("lyricsFontSizeSp", s.lyricsFontSizeSp)
        put("lyricsFontFamily", s.lyricsFontFamily.name)
        put("lyricsHighlightStyle", s.lyricsHighlightStyle.name)
        put("lyricsBackdropStyle", s.lyricsBackdropStyle.name)
        put("lyricsAmbientParticles", s.lyricsAmbientParticles)
        put("landscapeVinylTint", s.landscapeVinylTint)
        put("lyricsLineSpacing", s.lyricsLineSpacing.name)
        put("lyricsAlignment", s.lyricsAlignment.name)
        put("lyricsBoldActive", s.lyricsBoldActive)
        put("lyricsShowTranslation", s.lyricsShowTranslation)
        put("lyricsAutoHideControls", s.lyricsAutoHideControls)

        put("lockScreenVinylEnabled", s.lockScreenVinylEnabled)
        put("notifShowAudioSpec", s.notifShowAudioSpec)
        put("wakeLockEnabled", s.wakeLockEnabled)

        put("subsonicWifiQuality", s.subsonicWifiQuality.name)
        put("subsonicCellularQuality", s.subsonicCellularQuality.name)
        put("subsonicScrobbleEnabled", s.subsonicScrobbleEnabled)
        put("downloadStorageMode", s.downloadStorageMode.name)
        put("downloadQuality", s.downloadQuality.name)
        put("downloadWifiOnly", s.downloadWifiOnly)
        put("librarySongSortField", s.librarySongSortField)
        put("librarySongSortAscending", s.librarySongSortAscending)

        put("wifiTransferPort", s.wifiTransferPort)
        put("wifiTransferPinEnabled", s.wifiTransferPinEnabled)
        put("wifiTransferAutoSkipDuplicate", s.wifiTransferAutoSkipDuplicate)

        put("autoCheckUpdate", s.autoCheckUpdate)
        put("autoUploadCrashLogs", s.autoUploadCrashLogs)
        put("analyticsEnabled", s.analyticsEnabled)
    }

    private fun decodeSettings(o: JSONObject): AppSettings {
        val d = AppSettings()
        val maxLimit = o.optInt("maxVolumeLimitPercent", d.maxVolumeLimitPercent).coerceIn(10, 100)
        val safeStart = o.optInt("safeStartupPercent", d.safeStartupPercent).coerceIn(5, maxLimit)
        val step = o.optInt("volumeStepPercent", d.volumeStepPercent).coerceIn(1, 10)
        val fontSizeSp = o.optInt("lyricsFontSizeSp", d.lyricsFontSizeSp).coerceIn(16, 32)
        val wifiPort = o.optInt("wifiTransferPort", d.wifiTransferPort).coerceIn(1024, 65535)

        val scanDirs = o.optJSONArray("scanDirs")?.let { arr ->
            List(arr.length()) { i -> arr.optString(i, "").trim() }.filter { it.isNotEmpty() }
        }?.takeIf { it.isNotEmpty() } ?: d.scanDirs

        return AppSettings(
            usbExclusiveEnabled = o.optBoolean("usbExclusiveEnabled", d.usbExclusiveEnabled),
            sampleRatePolicy = enumOrDefault(o.optString("sampleRatePolicy"), d.sampleRatePolicy),
            bitDepthPref = enumOrDefault(o.optString("bitDepthPref"), d.bitDepthPref),
            bufferSizePref = enumOrDefault(o.optString("bufferSizePref"), d.bufferSizePref),
            volumeMode = enumOrDefault(o.optString("volumeMode"), d.volumeMode),
            hearingProtectionEnabled = o.optBoolean("hearingProtectionEnabled", d.hearingProtectionEnabled),
            maxVolumeLimitPercent = maxLimit,
            safeResetOnPlugEnabled = o.optBoolean("safeResetOnPlugEnabled", d.safeResetOnPlugEnabled),
            safeStartupPercent = safeStart,
            volumeStepPercent = step,
            usbVolumePercent = safeStart, // 安全原则：恢复配置时永远遵循安全起步音量
            feedbackControlEnabled = o.optBoolean("feedbackControlEnabled", d.feedbackControlEnabled),
            resetAltOnRateChange = o.optBoolean("resetAltOnRateChange", d.resetAltOnRateChange),
            audioFocusPolicy = enumOrDefault(o.optString("audioFocusPolicy"), d.audioFocusPolicy),
            gaplessEnabled = o.optBoolean("gaplessEnabled", d.gaplessEnabled),
            fadeEnabled = o.optBoolean("fadeEnabled", d.fadeEnabled),
            pauseOnUnplug = o.optBoolean("pauseOnUnplug", d.pauseOnUnplug),
            rememberPosition = o.optBoolean("rememberPosition", d.rememberPosition),
            scanDirs = scanDirs,
            importMode = enumOrDefault(o.optString("importMode"), d.importMode),
            minDurationFilter = enumOrDefault(o.optString("minDurationFilter"), d.minDurationFilter),
            appLanguage = AppLanguage.fromStorageKey(o.optString("appLanguage", d.appLanguage.storageKey)),
            coverStyle = enumOrDefault(o.optString("coverStyle"), d.coverStyle),
            darkCanvasStyle = enumOrDefault(o.optString("darkCanvasStyle"), d.darkCanvasStyle),
            accentStyle = enumOrDefault(o.optString("accentStyle"), d.accentStyle),
            ambientBackground = o.optBoolean("ambientBackground", d.ambientBackground),
            immersiveMusicMode = o.optBoolean("immersiveMusicMode", d.immersiveMusicMode),
            immersiveScope = enumOrDefault(o.optString("immersiveScope"), d.immersiveScope),
            immersiveHideStatusBar = o.optBoolean("immersiveHideStatusBar", d.immersiveHideStatusBar),
            immersiveHideNavBar = o.optBoolean("immersiveHideNavBar", d.immersiveHideNavBar),
            immersiveKeepScreenOn = o.optBoolean("immersiveKeepScreenOn", d.immersiveKeepScreenOn),
            lyricsShowMiniPreview = o.optBoolean("lyricsShowMiniPreview", d.lyricsShowMiniPreview),
            lyricsAutoOnlineSearch = o.optBoolean("lyricsAutoOnlineSearch", d.lyricsAutoOnlineSearch),
            lyricsFontSize = enumOrDefault(o.optString("lyricsFontSize"), d.lyricsFontSize),
            lyricsFontSizeSp = fontSizeSp,
            lyricsFontFamily = enumOrDefault(o.optString("lyricsFontFamily"), d.lyricsFontFamily),
            lyricsHighlightStyle = enumOrDefault(o.optString("lyricsHighlightStyle"), d.lyricsHighlightStyle),
            lyricsBackdropStyle = enumOrDefault(o.optString("lyricsBackdropStyle"), d.lyricsBackdropStyle),
            lyricsAmbientParticles = o.optBoolean("lyricsAmbientParticles", d.lyricsAmbientParticles),
            landscapeVinylTint = o.optBoolean("landscapeVinylTint", d.landscapeVinylTint),
            lyricsLineSpacing = enumOrDefault(o.optString("lyricsLineSpacing"), d.lyricsLineSpacing),
            lyricsAlignment = enumOrDefault(o.optString("lyricsAlignment"), d.lyricsAlignment),
            lyricsBoldActive = o.optBoolean("lyricsBoldActive", d.lyricsBoldActive),
            lyricsShowTranslation = o.optBoolean("lyricsShowTranslation", d.lyricsShowTranslation),
            lyricsAutoHideControls = o.optBoolean("lyricsAutoHideControls", d.lyricsAutoHideControls),
            lockScreenVinylEnabled = o.optBoolean("lockScreenVinylEnabled", d.lockScreenVinylEnabled),
            notifShowAudioSpec = o.optBoolean("notifShowAudioSpec", d.notifShowAudioSpec),
            wakeLockEnabled = o.optBoolean("wakeLockEnabled", d.wakeLockEnabled),
            subsonicWifiQuality = enumOrDefault(o.optString("subsonicWifiQuality"), d.subsonicWifiQuality),
            subsonicCellularQuality = enumOrDefault(o.optString("subsonicCellularQuality"), d.subsonicCellularQuality),
            subsonicScrobbleEnabled = o.optBoolean("subsonicScrobbleEnabled", d.subsonicScrobbleEnabled),
            downloadStorageMode = enumOrDefault(o.optString("downloadStorageMode"), d.downloadStorageMode),
            downloadQuality = enumOrDefault(o.optString("downloadQuality"), d.downloadQuality),
            downloadWifiOnly = o.optBoolean("downloadWifiOnly", d.downloadWifiOnly),
            librarySongSortField = o.optString("librarySongSortField", d.librarySongSortField),
            librarySongSortAscending = o.optBoolean("librarySongSortAscending", d.librarySongSortAscending),
            wifiTransferPort = wifiPort,
            wifiTransferPinEnabled = o.optBoolean("wifiTransferPinEnabled", d.wifiTransferPinEnabled),
            wifiTransferAutoSkipDuplicate = o.optBoolean("wifiTransferAutoSkipDuplicate", d.wifiTransferAutoSkipDuplicate),
            autoCheckUpdate = o.optBoolean("autoCheckUpdate", d.autoCheckUpdate),
            autoUploadCrashLogs = o.optBoolean("autoUploadCrashLogs", d.autoUploadCrashLogs),
            analyticsEnabled = o.optBoolean("analyticsEnabled", d.analyticsEnabled),
        )
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T {
        if (name.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(name) }.getOrDefault(default)
    }
}
