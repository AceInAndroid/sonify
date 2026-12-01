package com.sonify.player.backup

import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLDecoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * 标准 RFC 4918 WebDAV 客户端（基于项目已有 OkHttp 4.12.0，零新增依赖）。
 * 兼容坚果云、Nextcloud / OwnCloud、Synology / QNAP / 极空间 / 飞牛 NAS、Alist / OpenList 等服务。
 */
class WebDavClient {

    private val defaultClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val trustAllClient: OkHttpClient by lazy {
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
        defaultClient.newBuilder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    private fun http(allowSelfSigned: Boolean): OkHttpClient =
        if (allowSelfSigned) trustAllClient else defaultClient

    private fun authHeader(username: String, password: String): String =
        Credentials.basic(username, password, Charsets.UTF_8)

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim()
            .replace('：', ':')
            .replace('／', '/')
            .replace('。', '.')
        if (trimmed.isEmpty()) return ""
        val withScheme = when {
            trimmed.startsWith("http://", true) -> "http://" + trimmed.substring(7)
            trimmed.startsWith("https://", true) -> "https://" + trimmed.substring(8)
            else -> "https://$trimmed"
        }
        return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
    }

    fun normalizeRemoteDir(raw: String): String =
        raw.trim().replace('\\', '/').trim('/')

    fun buildDirectoryUrl(baseUrl: String, remoteDir: String): String {
        val base = normalizeBaseUrl(baseUrl)
        val dir = normalizeRemoteDir(remoteDir)
        if (dir.isEmpty()) return base
        val parsed = base.toHttpUrlOrNull() ?: return "$base$dir/"
        val builder = parsed.newBuilder()
        dir.split("/").filter { it.isNotBlank() }.forEach { seg ->
            builder.addPathSegment(seg)
        }
        val built = builder.build().toString()
        return if (built.endsWith("/")) built else "$built/"
    }

    private fun buildFileUrl(baseUrl: String, remoteDir: String, fileName: String): String {
        val dirUrl = buildDirectoryUrl(baseUrl, remoteDir)
        val parsed = dirUrl.toHttpUrlOrNull() ?: return "$dirUrl$fileName"
        return parsed.newBuilder().addPathSegment(fileName).build().toString()
    }

    fun testConnection(config: WebDavConfig, plainPassword: String): WebDavTestResult {
        val base = normalizeBaseUrl(config.serverUrl)
        if (base.isEmpty() || config.username.isBlank()) {
            return WebDavTestResult(ok = false, errorKind = WebDavErrorKind.INVALID_CONFIG)
        }
        val start = System.currentTimeMillis()
        val body = PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE)
        val req = Request.Builder()
            .url(base)
            .header("Authorization", authHeader(config.username, plainPassword))
            .header("Depth", "0")
            .method("PROPFIND", body)
            .build()

        return try {
            http(config.allowSelfSignedTls).newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                when (resp.code) {
                    200, 204, 207 -> WebDavTestResult(ok = true, httpCode = resp.code, latencyMs = latency)
                    401, 403 -> WebDavTestResult(ok = false, httpCode = resp.code, latencyMs = latency, errorKind = WebDavErrorKind.AUTH_FAILED)
                    404 -> WebDavTestResult(ok = false, httpCode = resp.code, latencyMs = latency, errorKind = WebDavErrorKind.NOT_FOUND)
                    else -> WebDavTestResult(ok = false, httpCode = resp.code, latencyMs = latency, errorKind = WebDavErrorKind.SERVER_ERROR, detail = resp.message)
                }
            }
        } catch (e: SSLException) {
            WebDavTestResult(ok = false, errorKind = WebDavErrorKind.TLS_ERROR, detail = e.message.orEmpty())
        } catch (e: Exception) {
            WebDavTestResult(ok = false, errorKind = WebDavErrorKind.NETWORK_ERROR, detail = e.message.orEmpty())
        }
    }

    private fun directoryExists(url: String, config: WebDavConfig, plainPassword: String): Boolean {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", authHeader(config.username, plainPassword))
            .header("Depth", "0")
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
            .build()
        return runCatching {
            http(config.allowSelfSignedTls).newCall(req).execute().use { resp ->
                resp.code in setOf(200, 204, 207)
            }
        }.getOrDefault(false)
    }

    /**
     * 逐级确保远端目录存在：
     * 1. 先 PROPFIND Depth:0 探测目标目录是否已存在（避免群晖/极空间/Apache 对已存在目录或共享根发 MKCOL 返回 400/405）；
     * 2. 使用 RFC 4918 纯无请求体 MKCOL（body = null），避免携带 Content-Length: 0 触发 400 Bad Request；
     * 3. 若带末尾 `/` 返回 400，则自动尝试不带末尾 `/` 的 MKCOL。
     */
    fun ensureDirectory(config: WebDavConfig, plainPassword: String) {
        val base = normalizeBaseUrl(config.serverUrl)
        val dir = normalizeRemoteDir(config.remoteDir)
        if (dir.isEmpty()) return

        // 快速路径：最终目标目录已存在，直接跳过 MKCOL
        val finalDirUrl = buildDirectoryUrl(base, dir)
        if (directoryExists(finalDirUrl, config, plainPassword)) return

        val baseParsed = base.toHttpUrlOrNull() ?: throw IOException("Invalid WebDAV URL: $base")
        val segments = dir.split("/").filter { it.isNotBlank() }
        val builtSegments = mutableListOf<String>()
        for (seg in segments) {
            builtSegments += seg
            val builder = baseParsed.newBuilder()
            builtSegments.forEach { builder.addPathSegment(it) }
            val urlNoSlash = builder.build().toString().trimEnd('/')
            val urlWithSlash = "$urlNoSlash/"

            // 父级共享目录（如群晖 /home、/music）已存在则直接跳过
            if (directoryExists(urlWithSlash, config, plainPassword)) continue

            val code1 = sendMkcol(urlNoSlash, config, plainPassword)
            if (code1 in setOf(200, 201, 204, 301, 302, 405)) continue

            val code2 = if (code1 == 400) sendMkcol(urlWithSlash, config, plainPassword) else code1
            if (code2 in setOf(200, 201, 204, 301, 302, 405)) continue

            if (directoryExists(urlWithSlash, config, plainPassword)) continue
            throw IOException("MKCOL $urlNoSlash failed: HTTP $code2")
        }
    }

    private fun sendMkcol(url: String, config: WebDavConfig, plainPassword: String): Int {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", authHeader(config.username, plainPassword))
            .method("MKCOL", null)
            .build()
        return http(config.allowSelfSignedTls).newCall(req).execute().use { it.code }
    }

    fun listBackups(config: WebDavConfig, plainPassword: String): List<RemoteBackupEntry> {
        val dirUrl = buildDirectoryUrl(config.serverUrl, config.remoteDir)
        val req = Request.Builder()
            .url(dirUrl)
            .header("Authorization", authHeader(config.username, plainPassword))
            .header("Depth", "1")
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
            .build()

        return http(config.allowSelfSignedTls).newCall(req).execute().use { resp ->
            when (resp.code) {
                404 -> emptyList()
                200, 207 -> {
                    val xml = resp.body?.string().orEmpty()
                    WebDavXmlParser.parseBackupEntries(xml)
                }
                401, 403 -> throw IOException("WebDAV authentication failed (HTTP ${resp.code})")
                else -> throw IOException("PROPFIND failed: HTTP ${resp.code} ${resp.message}")
            }
        }
    }

    fun uploadBackup(config: WebDavConfig, plainPassword: String, fileName: String, content: ByteArray) {
        ensureDirectory(config, plainPassword)
        val targetUrl = buildFileUrl(config.serverUrl, config.remoteDir, fileName)
        val req = Request.Builder()
            .url(targetUrl)
            .header("Authorization", authHeader(config.username, plainPassword))
            .put(content.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        http(config.allowSelfSignedTls).newCall(req).execute().use { resp ->
            if (resp.code !in 200..299) {
                throw IOException("PUT $fileName failed: HTTP ${resp.code} ${resp.message}")
            }
        }
    }

    fun downloadBackup(config: WebDavConfig, plainPassword: String, fileName: String): String {
        val targetUrl = buildFileUrl(config.serverUrl, config.remoteDir, fileName)
        val req = Request.Builder()
            .url(targetUrl)
            .header("Authorization", authHeader(config.username, plainPassword))
            .get()
            .build()

        return http(config.allowSelfSignedTls).newCall(req).execute().use { resp ->
            if (resp.code !in 200..299) {
                throw IOException("GET $fileName failed: HTTP ${resp.code} ${resp.message}")
            }
            resp.body?.string().orEmpty()
        }
    }

    fun deleteBackup(config: WebDavConfig, plainPassword: String, fileName: String) {
        val targetUrl = buildFileUrl(config.serverUrl, config.remoteDir, fileName)
        val req = Request.Builder()
            .url(targetUrl)
            .header("Authorization", authHeader(config.username, plainPassword))
            .delete()
            .build()

        http(config.allowSelfSignedTls).newCall(req).execute().use { resp ->
            if (resp.code !in setOf(200, 202, 204, 404)) {
                throw IOException("DELETE $fileName failed: HTTP ${resp.code} ${resp.message}")
            }
        }
    }

    companion object {
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:">
  <d:prop>
    <d:getcontentlength/>
    <d:getlastmodified/>
    <d:resourcetype/>
  </d:prop>
</d:propfind>"""
    }
}

/**
 * 轻量 RFC 4918 WebDAV PROPFIND 多命名空间 XML 解析器（无 Android 框架依赖，便于 JVM 单元测试）。
 * 兼容坚果云 (`d:`)、Nextcloud (`d:`)、Apache/Nginx (`D:`)、Alist (`D:` / 默认命名空间) 等格式。
 */
object WebDavXmlParser {

    private val RESPONSE_REGEX = Regex(
        """<(?:[A-Za-z0-9_-]+:)?response\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?response>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val HREF_REGEX = Regex(
        """<(?:[A-Za-z0-9_-]+:)?href\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?href>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val LENGTH_REGEX = Regex(
        """<(?:[A-Za-z0-9_-]+:)?getcontentlength\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?getcontentlength>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val MODIFIED_REGEX = Regex(
        """<(?:[A-Za-z0-9_-]+:)?getlastmodified\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?getlastmodified>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val FILENAME_META_REGEX = Regex(
        """^sonify-backup-(\d{8}-\d{6})(?:-([A-Za-z0-9._-]+))?\.sonify\.(json|enc)$"""
    )

    fun parseBackupEntries(xml: String): List<RemoteBackupEntry> {
        val result = mutableListOf<RemoteBackupEntry>()
        for (match in RESPONSE_REGEX.findAll(xml)) {
            val block = match.groupValues[1]
            val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim() ?: continue
            if (rawHref.endsWith("/")) continue
            val decodedHref = runCatching { URLDecoder.decode(rawHref, "UTF-8") }.getOrDefault(rawHref)
            val fileName = decodedHref.substringAfterLast('/').trim()
            val isJson = fileName.endsWith(".sonify.json", ignoreCase = true)
            val isEnc = fileName.endsWith(".sonify.enc", ignoreCase = true)
            if (!isJson && !isEnc) continue

            val sizeBytes = LENGTH_REGEX.find(block)?.groupValues?.get(1)?.trim()?.toLongOrNull() ?: 0L
            val modRaw = MODIFIED_REGEX.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            var lastModifiedMs = parseHttpDate(modRaw)

            var deviceHint = ""
            val nameMatch = FILENAME_META_REGEX.matchEntire(fileName)
            if (nameMatch != null) {
                deviceHint = nameMatch.groupValues[2].replace('_', ' ')
                if (lastModifiedMs <= 0L) {
                    lastModifiedMs = parseFilenameTimestamp(nameMatch.groupValues[1])
                }
            }

            result += RemoteBackupEntry(
                fileName = fileName,
                href = rawHref,
                sizeBytes = sizeBytes,
                lastModifiedMs = lastModifiedMs,
                isEncrypted = isEnc,
                deviceHint = deviceHint,
            )
        }
        return result.sortedWith(
            compareByDescending<RemoteBackupEntry> { it.lastModifiedMs }
                .thenByDescending { it.fileName }
        )
    }

    internal fun parseHttpDate(raw: String): Long {
        if (raw.isBlank()) return 0L
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd-MMM-yy HH:mm:ss zzz",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
        )
        for (p in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(p, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                }.parse(raw)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }

    private fun parseFilenameTimestamp(ts: String): Long = runCatching {
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse(ts)?.time ?: 0L
    }.getOrDefault(0L)
}
