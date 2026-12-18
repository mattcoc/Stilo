package com.matteo.stilo.data

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebDavTest {
    @Test
    fun normalizesWhatPeopleType() {
        assertEquals("https://cloud.example.com", WebDav.normalizeServer("cloud.example.com"))
        assertEquals("https://cloud.example.com", WebDav.normalizeServer("  HTTPS://cloud.example.com/  "))
        assertEquals("https://cloud.example.com:8443", WebDav.normalizeServer("cloud.example.com:8443/login"))
        assertEquals(
            "https://example.com/nextcloud",
            WebDav.normalizeServer("https://example.com/nextcloud/index.php/apps/files/?dir=/Documenti"),
        )
    }

    @Test
    fun refusesUnsafeOrBrokenAddresses() {
        assertNull(WebDav.normalizeServer("http://cloud.example.com"))
        assertNull(WebDav.normalizeServer(""))
        assertNull(WebDav.normalizeServer("ftp://cloud.example.com"))
        assertNull(WebDav.normalizeServer("cloud example.com"))
    }

    @Test
    fun buildsTheBackupFolder() {
        assertEquals("https://cloud.example.com/remote.php/dav/files/anna/Stilo", WebDav.folder("https://cloud.example.com", "anna").toString())
        assertEquals(
            "https://example.com/nc/remote.php/dav/files/anna%20rossi/Stilo",
            WebDav.folder("https://example.com/nc", "anna rossi").toString(),
        )
    }

    @Test
    fun namesSortByTime() {
        assertEquals("Stilo-2026-12-18-090503.zip", WebDav.backupName(LocalDateTime.of(2026, 12, 18, 9, 5, 3)))
        val names = (1..12).map { WebDav.backupName(LocalDateTime.of(2026, 1, it, 10, 0)) } + "appunti.zip"
        val pruned = WebDav.toPrune(names, 10)
        assertEquals(listOf("Stilo-2026-01-02-100000.zip", "Stilo-2026-01-01-100000.zip"), pruned)
    }

    @Test
    fun readsTheFolderListing() {
        val xml = """<?xml version="1.0"?>
            <d:multistatus xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">
              <d:response>
                <d:href>/remote.php/dav/files/anna/Stilo/</d:href>
                <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
              </d:response>
              <d:response>
                <d:href>/remote.php/dav/files/anna/Stilo/Stilo-2026-12-18-133200.zip</d:href>
                <d:propstat><d:prop>
                  <d:getlastmodified>Fri, 18 Dec 2026 13:32:00 GMT</d:getlastmodified>
                  <d:getcontentlength>1048576</d:getcontentlength>
                  <d:resourcetype/>
                </d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
              </d:response>
              <d:response>
                <d:href>/remote.php/dav/files/anna/Stilo/vecchio%20backup.zip</d:href>
                <d:propstat><d:prop><d:resourcetype/></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
              </d:response>
            </d:multistatus>"""
        val entries = WebDav.parseListing(xml)
        assertEquals(listOf("Stilo-2026-12-18-133200.zip", "vecchio backup.zip"), entries.map { it.name })
        assertEquals(1_048_576L, entries[0].size)
        assertEquals(1_797_600_720_000L, entries[0].modified)
        assertEquals(0L, entries[1].modified)
    }
}
