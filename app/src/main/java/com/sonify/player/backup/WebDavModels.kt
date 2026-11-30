package com.sonify.player.backup

import androidx.annotation.StringRes
import com.sonify.player.R
import com.sonify.player.data.AppSettings

/**
 * 常用 WebDAV 服务商快捷预设。
 */
enum class WebDavPreset(
    @StringRes val labelRes: Int,
    val defaultUrl: String,
    val defaultDir: String,
) {
    JIANGUOYUN(
        labelRes = R.string.webdav_preset_jianguoyun,
        defaultUrl = "https://dav.jianguoyun.com/dav/",
        defaultDir = "SonifyBackup",
    ),
    NEXTCLOUD(
        labelRes = R.string.webdav_preset_nextcloud,
        defaultUrl = "https://cloud.example.com/remote.php/dav/files/username/",
        defaultDir = "SonifyBackup",
    ),
    CUSTOM_NAS(
        labelRes = R.string.webdav_preset_custom,
        defaultUrl = "https://nas.local:5006/",
        defaultDir = "SonifyBackup",
    ),
}

/**
 * 持久化于 DataStore 的 WebDAV 配置（密码已由 Android Keystore AES-256-GCM 加密）。
 */
data class WebDavConfig(
    val serverUrl: String = "",
    val username: String = "",
    val encryptedPassword: String = "",
    val remoteDir: String = "SonifyBackup",
    val allowSelfSignedTls: Boolean = false,
    val includePlaylistsAndFavorites: Boolean = true,
    val includeSubsonicServers: Boolean = true,
    val autoBackupWifiDaily: Boolean = false,
    val lastBackupAt: Long = 0L,
    val lastBackupFile: String = "",
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && username.isNotBlank()
}

/**
 * 远端 WebDAV 目录中枚举出的单个备份快照条目。
 */
data class RemoteBackupEntry(
    val fileName: String,
    val href: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val isEncrypted: Boolean,
    val deviceHint: String = "",
)

/**
 * 备份包内的歌单条目。
 */
data class BackupPlaylistTrack(
    val trackPath: String,
    val position: Int,
    val title: String = "",
    val artist: String = "",
)

data class BackupPlaylist(
    val name: String,
    val description: String = "",
    val sortField: String = "CUSTOM",
    val sortAscending: Boolean = true,
    val tracks: List<BackupPlaylistTrack> = emptyList(),
)

/**
 * 备份包内的收藏曲目（附带 title/artist/album 便于跨机路径微调时兜底匹配）。
 */
data class BackupFavorite(
    val trackPath: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
)

/**
 * 备份包内的 Subsonic 服务器配置。
 * 安全约束：未加密备份时 [plainPassword] 必须为 null；仅在端到端加密包中才允许包含。
 */
data class BackupSubsonicServer(
    val name: String,
    val baseUrl: String,
    val username: String,
    val plainPassword: String? = null,
    val useLegacyAuth: Boolean = false,
    val allowSelfSignedTls: Boolean = false,
    val musicFolderId: String? = null,
    val isActive: Boolean = false,
)

/**
 * 完整版本化备份载荷（schemaVersion = 1）。
 */
data class BackupPayloadV1(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val appVersionName: String = "",
    val appVersionCode: Int = 0,
    val deviceModel: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val settings: AppSettings = AppSettings(),
    val playlists: List<BackupPlaylist>? = null,
    val favorites: List<BackupFavorite>? = null,
    val subsonicServers: List<BackupSubsonicServer>? = null,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * 恢复执行结果摘要。
 */
data class RestoreSummary(
    val settingsRestored: Boolean,
    val playlistsRestored: Int,
    val favoritesRestored: Int,
    val subsonicServersRestored: Int,
    val subsonicNeedsPasswordCount: Int,
)

/**
 * WebDAV 连接测试结果。
 */
data class WebDavTestResult(
    val ok: Boolean,
    val httpCode: Int = 0,
    val latencyMs: Long = 0L,
    val errorKind: WebDavErrorKind = WebDavErrorKind.NONE,
    val detail: String = "",
)

enum class WebDavErrorKind {
    NONE,
    INVALID_CONFIG,
    AUTH_FAILED,
    NOT_FOUND,
    TLS_ERROR,
    NETWORK_ERROR,
    SERVER_ERROR,
}
