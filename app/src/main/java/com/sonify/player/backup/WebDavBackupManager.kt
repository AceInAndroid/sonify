package com.sonify.player.backup

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.sonify.player.BuildConfig
import com.sonify.player.HiFiApp
import com.sonify.player.R
import com.sonify.player.data.LibraryDatabase
import com.sonify.player.data.PlaylistEntity
import com.sonify.player.data.PlaylistItemEntity
import com.sonify.player.data.SubsonicServerEntity
import com.sonify.player.data.UserPreferences
import com.sonify.player.subsonic.CredentialCipher
import com.sonify.player.subsonic.SubsonicRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WebDavUiState(
    val isBusy: Boolean = false,
    val isTesting: Boolean = false,
    val isLoadingList: Boolean = false,
    val snapshots: List<RemoteBackupEntry> = emptyList(),
    val testResult: WebDavTestResult? = null,
    val statusMessage: String? = null,
    val isError: Boolean = false,
    val lastRestoreSummary: RestoreSummary? = null,
)

/**
 * WebDAV 配置云备份与跨设备恢复统一调度器。
 */
class WebDavBackupManager(
    private val context: Context,
    private val prefs: UserPreferences,
    private val db: LibraryDatabase,
    private val subsonicRepo: SubsonicRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = WebDavClient()

    private val _state = MutableStateFlow(WebDavUiState())
    val state: StateFlow<WebDavUiState> = _state.asStateFlow()

    val config: StateFlow<WebDavConfig> = prefs.webDavConfig

    private fun s(resId: Int, vararg args: Any): String {
        val ctx = HiFiApp.from(context).localizedContext()
        return if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
    }

    private fun resolvePassword(cfg: WebDavConfig, overridePlain: String? = null): String {
        if (!overridePlain.isNullOrEmpty()) return overridePlain
        if (cfg.encryptedPassword.isBlank()) return ""
        return runCatching { CredentialCipher.decrypt(cfg.encryptedPassword) }.getOrDefault("")
    }

    fun clearTransientMessages() {
        _state.update { it.copy(statusMessage = null, isError = false, testResult = null) }
    }

    fun testConnection(
        draftConfig: WebDavConfig,
        overridePlainPassword: String?,
    ) {
        scope.launch {
            _state.update { it.copy(isTesting = true, testResult = null, statusMessage = null, isError = false) }
            val pwd = resolvePassword(draftConfig, overridePlainPassword)
            val res = client.testConnection(draftConfig, pwd)
            val msg = if (res.ok) {
                s(R.string.webdav_test_ok, res.latencyMs)
            } else {
                formatError(res)
            }
            _state.update {
                it.copy(
                    isTesting = false,
                    testResult = res,
                    statusMessage = msg,
                    isError = !res.ok,
                )
            }
        }
    }

    fun refreshSnapshots(
        overrideConfig: WebDavConfig? = null,
        overridePlainPassword: String? = null,
    ) {
        scope.launch {
            val cfg = overrideConfig ?: prefs.webDavConfig.value
            if (!cfg.isConfigured) {
                _state.update { it.copy(snapshots = emptyList(), isLoadingList = false) }
                return@launch
            }
            _state.update { it.copy(isLoadingList = true) }
            val pwd = resolvePassword(cfg, overridePlainPassword)
            runCatching { client.listBackups(cfg, pwd) }
                .onSuccess { list ->
                    _state.update { it.copy(isLoadingList = false, snapshots = list) }
                }
                .onFailure { e ->
                    Log.w(TAG, "refreshSnapshots failed", e)
                    _state.update {
                        it.copy(
                            isLoadingList = false,
                            statusMessage = s(R.string.webdav_list_failed, e.message ?: "error"),
                            isError = true,
                        )
                    }
                }
        }
    }

    fun backupNow(
        draftConfig: WebDavConfig,
        overridePlainPassword: String?,
        passphrase: String?,
        silent: Boolean = false,
    ) {
        scope.launch {
            if (!draftConfig.isConfigured) {
                if (!silent) {
                    _state.update {
                        it.copy(statusMessage = s(R.string.webdav_err_invalid_config), isError = true)
                    }
                }
                return@launch
            }
            if (!silent) {
                _state.update { it.copy(isBusy = true, statusMessage = null, isError = false) }
            }
            try {
                // 先持久化最新配置
                prefs.saveWebDavConfig(
                    serverUrl = draftConfig.serverUrl,
                    username = draftConfig.username,
                    plainPassword = overridePlainPassword,
                    remoteDir = draftConfig.remoteDir,
                    allowSelfSignedTls = draftConfig.allowSelfSignedTls,
                    includePlaylistsAndFavorites = draftConfig.includePlaylistsAndFavorites,
                    includeSubsonicServers = draftConfig.includeSubsonicServers,
                    autoBackupWifiDaily = draftConfig.autoBackupWifiDaily,
                )
                val savedCfg = prefs.webDavConfig.value
                val pwd = resolvePassword(savedCfg, overridePlainPassword)
                val cleanPassphrase = passphrase?.trim().orEmpty()
                val encryptedMode = cleanPassphrase.isNotEmpty()

                val payload = collectPayload(savedCfg, includeSubsonicPasswords = encryptedMode)
                val plainJson = ConfigBackupSerializer.encode(
                    payload = payload,
                    includeSubsonicPasswords = encryptedMode,
                )
                val finalText = if (encryptedMode) {
                    BackupPassphraseCipher.encrypt(plainJson, cleanPassphrase)
                } else {
                    plainJson
                }

                val ts = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                val safeModel = (Build.MODEL ?: "Android")
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .take(24)
                    .ifBlank { "Android" }
                val ext = if (encryptedMode) "sonify.enc" else "sonify.json"
                val fileName = "sonify-backup-$ts-$safeModel.$ext"

                client.uploadBackup(savedCfg, pwd, fileName, finalText.toByteArray(Charsets.UTF_8))
                val now = System.currentTimeMillis()
                prefs.recordWebDavBackupResult(now, fileName)

                val list = runCatching { client.listBackups(savedCfg, pwd) }.getOrDefault(_state.value.snapshots)
                if (!silent) {
                    _state.update {
                        it.copy(
                            isBusy = false,
                            snapshots = list,
                            statusMessage = s(R.string.webdav_backup_success, fileName),
                            isError = false,
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "backupNow failed", e)
                if (!silent) {
                    _state.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = s(R.string.webdav_backup_failed, e.message ?: "error"),
                            isError = true,
                        )
                    }
                }
            }
        }
    }

    fun restoreSnapshot(
        entry: RemoteBackupEntry,
        passphrase: String?,
        onCompleted: ((RestoreSummary) -> Unit)? = null,
    ) {
        scope.launch {
            val cfg = prefs.webDavConfig.value
            val pwd = resolvePassword(cfg)
            _state.update { it.copy(isBusy = true, statusMessage = null, isError = false) }
            try {
                val raw = client.downloadBackup(cfg, pwd, entry.fileName)
                val jsonText = if (entry.isEncrypted || BackupPassphraseCipher.isEncryptedEnvelope(raw)) {
                    val pass = passphrase?.trim().orEmpty()
                    if (pass.isEmpty()) {
                        _state.update {
                            it.copy(
                                isBusy = false,
                                statusMessage = s(R.string.webdav_err_passphrase_required),
                                isError = true,
                            )
                        }
                        return@launch
                    }
                    BackupPassphraseCipher.decrypt(raw, pass)
                } else {
                    raw
                }

                val payload = ConfigBackupSerializer.decode(jsonText)
                val summary = applyPayload(payload)

                _state.update {
                    it.copy(
                        isBusy = false,
                        lastRestoreSummary = summary,
                        statusMessage = s(
                            R.string.webdav_restore_success,
                            summary.playlistsRestored,
                            summary.favoritesRestored,
                            summary.subsonicServersRestored,
                        ),
                        isError = false,
                    )
                }
                if (onCompleted != null) {
                    withContext(Dispatchers.Main) { onCompleted(summary) }
                }
            } catch (e: InvalidPassphraseException) {
                _state.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = s(R.string.webdav_err_wrong_passphrase),
                        isError = true,
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "restoreSnapshot failed", e)
                _state.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = s(R.string.webdav_restore_failed, e.message ?: "error"),
                        isError = true,
                    )
                }
            }
        }
    }

    fun deleteSnapshot(entry: RemoteBackupEntry) {
        scope.launch {
            val cfg = prefs.webDavConfig.value
            val pwd = resolvePassword(cfg)
            _state.update { it.copy(isBusy = true, statusMessage = null, isError = false) }
            runCatching {
                client.deleteBackup(cfg, pwd, entry.fileName)
                client.listBackups(cfg, pwd)
            }.onSuccess { list ->
                _state.update {
                    it.copy(
                        isBusy = false,
                        snapshots = list,
                        statusMessage = s(R.string.webdav_delete_success),
                        isError = false,
                    )
                }
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = s(R.string.webdav_delete_failed, e.message ?: "error"),
                        isError = true,
                    )
                }
            }
        }
    }

    /**
     * 前台启动时按需执行 Wi-Fi 下每日静默自动备份（24 小时节流）。
     */
    fun maybeRunDailyAutoBackup() {
        val cfg = prefs.webDavConfig.value
        if (!cfg.autoBackupWifiDaily || !cfg.isConfigured) return
        val now = System.currentTimeMillis()
        if (now - cfg.lastBackupAt < DAILY_INTERVAL_MS) return
        if (!isOnWifi()) return
        backupNow(
            draftConfig = cfg,
            overridePlainPassword = null,
            passphrase = null,
            silent = true,
        )
    }

    private suspend fun collectPayload(
        cfg: WebDavConfig,
        includeSubsonicPasswords: Boolean,
    ): BackupPayloadV1 {
        val playlists = if (cfg.includePlaylistsAndFavorites) {
            val dao = db.playlistDao()
            val trackDao = db.trackDao()
            dao.getAllPlaylists().map { pl ->
                val items = dao.getItems(pl.id).map { item ->
                    val t = trackDao.findByPath(item.trackPath)
                    BackupPlaylistTrack(
                        trackPath = item.trackPath,
                        position = item.position,
                        title = t?.title.orEmpty(),
                        artist = t?.artist.orEmpty(),
                    )
                }
                BackupPlaylist(
                    name = pl.name,
                    description = pl.description,
                    sortField = pl.sortField,
                    sortAscending = pl.sortAscending,
                    tracks = items,
                )
            }
        } else null

        val favorites = if (cfg.includePlaylistsAndFavorites) {
            db.trackDao().getFavorites().map { t ->
                BackupFavorite(
                    trackPath = t.path,
                    title = t.title,
                    artist = t.artist,
                    album = t.album,
                )
            }
        } else null

        val subsonicServers = if (cfg.includeSubsonicServers) {
            db.subsonicServerDao().getAll().map { srv ->
                val plainPwd = if (includeSubsonicPasswords && srv.encryptedPassword.isNotBlank()) {
                    runCatching { CredentialCipher.decrypt(srv.encryptedPassword) }.getOrNull()
                } else null
                BackupSubsonicServer(
                    name = srv.name,
                    baseUrl = srv.baseUrl,
                    username = srv.username,
                    plainPassword = plainPwd,
                    useLegacyAuth = srv.useLegacyAuth,
                    allowSelfSignedTls = srv.allowSelfSignedTls,
                    musicFolderId = srv.musicFolderId,
                    isActive = srv.isActive,
                )
            }
        } else null

        return BackupPayloadV1(
            schemaVersion = BackupPayloadV1.CURRENT_SCHEMA_VERSION,
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            deviceModel = Build.MODEL ?: "Android",
            createdAtMs = System.currentTimeMillis(),
            settings = prefs.current,
            playlists = playlists,
            favorites = favorites,
            subsonicServers = subsonicServers,
        )
    }

    private suspend fun applyPayload(payload: BackupPayloadV1): RestoreSummary {
        // 1. 恢复全部可迁移 AppSettings 并同步多语言
        prefs.applyRestoredSettings(payload.settings)
        HiFiApp.from(context).onLanguageChanged(payload.settings.appLanguage)

        // 2. 合并本地歌单（同名歌单保留并补齐曲目，不存在则新建）
        var playlistsCount = 0
        payload.playlists?.let { list ->
            val plDao = db.playlistDao()
            val trackDao = db.trackDao()
            for (pl in list) {
                val existing = plDao.findPlaylistByName(pl.name)
                val plId = existing?.id ?: plDao.upsertPlaylist(
                    PlaylistEntity(
                        name = pl.name,
                        description = pl.description,
                        sortField = pl.sortField,
                        sortAscending = pl.sortAscending,
                    )
                )
                val items = pl.tracks.mapIndexed { idx, item ->
                    val resolvedPath = if (trackDao.findByPath(item.trackPath) != null) {
                        item.trackPath
                    } else if (item.title.isNotBlank() && item.artist.isNotBlank()) {
                        trackDao.findByTitleAndArtist(item.title, item.artist)?.path ?: item.trackPath
                    } else {
                        item.trackPath
                    }
                    PlaylistItemEntity(
                        playlistId = plId,
                        trackPath = resolvedPath,
                        position = item.position.coerceAtLeast(idx),
                    )
                }
                if (items.isNotEmpty()) {
                    plDao.insertItemsIgnore(items)
                }
                playlistsCount++
            }
        }

        // 3. 恢复收藏标记（按路径优先，路径变动时按 title+artist 兜底匹配）
        var favoritesCount = 0
        payload.favorites?.let { favs ->
            val trackDao = db.trackDao()
            for (fav in favs) {
                val match = trackDao.findByPath(fav.trackPath)
                    ?: if (fav.title.isNotBlank() && fav.artist.isNotBlank()) {
                        trackDao.findByTitleAndArtist(fav.title, fav.artist)
                    } else null
                if (match != null) {
                    trackDao.setFavorite(match.path, true)
                    favoritesCount++
                }
            }
        }

        // 4. 合并 Subsonic 服务器配置（按 baseUrl + username 去重）
        var serversCount = 0
        var needsPasswordCount = 0
        payload.subsonicServers?.let { servers ->
            val srvDao = db.subsonicServerDao()
            val existingAll = srvDao.getAll()
            for (srv in servers) {
                val match = existingAll.firstOrNull {
                    it.baseUrl.equals(srv.baseUrl, ignoreCase = true) &&
                        it.username.equals(srv.username, ignoreCase = true)
                }
                val encPwd = if (!srv.plainPassword.isNullOrEmpty()) {
                    CredentialCipher.encrypt(srv.plainPassword)
                } else {
                    match?.encryptedPassword.orEmpty()
                }
                if (encPwd.isBlank()) needsPasswordCount++

                val entity = SubsonicServerEntity(
                    id = match?.id ?: 0L,
                    name = srv.name.ifBlank { srv.baseUrl },
                    baseUrl = srv.baseUrl,
                    username = srv.username,
                    encryptedPassword = encPwd,
                    useLegacyAuth = srv.useLegacyAuth,
                    allowSelfSignedTls = srv.allowSelfSignedTls,
                    musicFolderId = srv.musicFolderId,
                    isActive = srv.isActive,
                )
                val id = srvDao.upsert(entity)
                if (srv.isActive) {
                    srvDao.setActive(if (entity.id > 0L) entity.id else id)
                }
                serversCount++
            }
            subsonicRepo.preloadCredentials()
        }

        return RestoreSummary(
            settingsRestored = true,
            playlistsRestored = playlistsCount,
            favoritesRestored = favoritesCount,
            subsonicServersRestored = serversCount,
            subsonicNeedsPasswordCount = needsPasswordCount,
        )
    }

    private fun isOnWifi(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)

    private fun formatError(res: WebDavTestResult): String = when (res.errorKind) {
        WebDavErrorKind.INVALID_CONFIG -> s(R.string.webdav_err_invalid_config)
        WebDavErrorKind.AUTH_FAILED -> s(R.string.webdav_err_auth)
        WebDavErrorKind.NOT_FOUND -> s(R.string.webdav_err_not_found)
        WebDavErrorKind.TLS_ERROR -> s(R.string.webdav_err_tls)
        WebDavErrorKind.NETWORK_ERROR -> s(R.string.webdav_err_network, res.detail)
        else -> s(R.string.webdav_err_server, res.httpCode, res.detail)
    }

    companion object {
        private const val TAG = "WebDavBackup"
        private const val DAILY_INTERVAL_MS = 24L * 60 * 60 * 1000
    }
}
