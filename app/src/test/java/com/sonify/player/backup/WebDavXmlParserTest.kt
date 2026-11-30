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
}
