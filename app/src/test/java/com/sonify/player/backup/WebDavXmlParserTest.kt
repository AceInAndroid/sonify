package com.sonify.player.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavXmlParserTest {

    @Test
    fun `parses jianguoyun and nextcloud multistatus xml and sorts newest first`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/dav/SonifyBackup/</d:href>
                <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/SonifyBackup/sonify-backup-20261129-100000-3917JR.sonify.json</d:href>
                <d:propstat>
                  <d:prop>
                    <d:getcontentlength>4120</d:getcontentlength>
                    <d:getlastmodified>Sun, 29 Nov 2026 02:00:00 GMT</d:getlastmodified>
                  </d:prop>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/SonifyBackup/sonify-backup-20261130-183000-Pixel_9.sonify.enc</d:href>
                <d:propstat>
                  <d:prop>
                    <d:getcontentlength>5380</d:getcontentlength>
                    <d:getlastmodified>Mon, 30 Nov 2026 10:30:00 GMT</d:getlastmodified>
                  </d:prop>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/SonifyBackup/unrelated-readme.txt</d:href>
                <d:propstat><d:prop><d:getcontentlength>128</d:getcontentlength></d:prop></d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        val list = WebDavXmlParser.parseBackupEntries(xml)
        assertEquals(2, list.size)
        // Newest first
        assertEquals("sonify-backup-20261130-183000-Pixel_9.sonify.enc", list[0].fileName)
        assertTrue(list[0].isEncrypted)
        assertEquals("Pixel 9", list[0].deviceHint)
        assertEquals(5380L, list[0].sizeBytes)

        assertEquals("sonify-backup-20261129-100000-3917JR.sonify.json", list[1].fileName)
        assertFalse(list[1].isEncrypted)
        assertEquals("3917JR", list[1].deviceHint)
        assertEquals(4120L, list[1].sizeBytes)
    }

    @Test
    fun `handles uppercase D namespace and default namespace xml`() {
        val xml = """
            <multistatus xmlns="DAV:">
              <response>
                <href>/SonifyBackup/sonify-backup-20261130-120000-Mi14.sonify.json</href>
                <propstat>
                  <prop>
                    <getcontentlength>2048</getcontentlength>
                    <getlastmodified>2026-11-30T12:00:00Z</getlastmodified>
                  </prop>
                </propstat>
              </response>
            </multistatus>
        """.trimIndent()

        val list = WebDavXmlParser.parseBackupEntries(xml)
        assertEquals(1, list.size)
        assertEquals("Mi14", list[0].deviceHint)
        assertEquals(2048L, list[0].sizeBytes)
        assertTrue(list[0].lastModifiedMs > 0L)
    }

    @Test
    fun `normalizes full-width punctuation and encodes remote directory path segments`() {
        val client = WebDavClient()
        assertEquals("http://100.90.173.74:5005/", client.normalizeBaseUrl("HTTP：／／100。90。173。74：5005／"))
        assertEquals(
            "http://100.90.173.74:5005/home/Sonify%20Backup/",
            client.buildDirectoryUrl("http://100.90.173.74:5005", "/home/Sonify Backup/"),
        )
    }

    @Test
    fun `ensureDirectory skips MKCOL on existing NAS parent share and sends bodyless MKCOL`() {
        val methodsSeen = java.util.Collections.synchronizedList(mutableListOf<String>())
        val existingDirs = java.util.Collections.synchronizedSet(mutableSetOf("/", "/home/"))
        val server = java.net.ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        val worker = Thread {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                sock.use { s ->
                    val reader = s.getInputStream().bufferedReader(Charsets.UTF_8)
                    val reqLine = reader.readLine() ?: return@use
                    val parts = reqLine.split(" ")
                    val method = parts.getOrElse(0) { "" }
                    val path = parts.getOrElse(1) { "/" }
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        val idx = line.indexOf(':')
                        if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                    val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
                    if (contentLen > 0) {
                        val buf = CharArray(contentLen)
                        var read = 0
                        while (read < contentLen) {
                            val r = reader.read(buf, read, contentLen - read)
                            if (r <= 0) break
                            read += r
                        }
                    }
                    methodsSeen += "$method $path"
                    val out = s.getOutputStream()
                    val norm = if (path.endsWith("/")) path else "$path/"
                    when (method) {
                        "PROPFIND" -> {
                            if (norm in existingDirs) {
                                val body = "<d:multistatus xmlns:d=\"DAV:\"/>".toByteArray()
                                out.write("HTTP/1.1 207 Multi-Status\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                                out.write(body)
                            } else {
                                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                            }
                        }
                        "MKCOL" -> {
                            // Simulate strict Synology/NAS WebDAV: reject MKCOL on existing /home or with Content-Length header
                            if (norm in existingDirs || headers.containsKey("content-length")) {
                                out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                            } else {
                                existingDirs += norm
                                out.write("HTTP/1.1 201 Created\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                            }
                        }
                        else -> out.write("HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                    out.flush()
                }
            }
        }
        worker.isDaemon = true
        worker.start()
        try {
            val client = WebDavClient()
            val cfg = WebDavConfig(
                serverUrl = "http://127.0.0.1:${server.localPort}",
                username = "nas",
                remoteDir = "home/SonifyBackup",
            )
            client.ensureDirectory(cfg, "secret")
            assertTrue("/home/SonifyBackup/" in existingDirs)
            assertFalse(methodsSeen.any { it.startsWith("MKCOL /home") && !it.contains("SonifyBackup") })
        } finally {
            server.close()
        }
    }
}
