package com.matteo.stilo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasesTest {
    private val sample = """
        {"tag_name":"v1.2","name":"Stilo 1.2","draft":false,"prerelease":false,
         "html_url":"https://github.com/esempio/Stilo/releases/tag/v1.2",
         "assets":[
           {"name":"note.txt","size":3,"browser_download_url":"https://github.com/esempio/Stilo/releases/download/v1.2/note.txt"},
           {"name":"Stilo-1.2.apk","size":9122800,"browser_download_url":"https://github.com/esempio/Stilo/releases/download/v1.2/Stilo-1.2.apk"}
         ]}
    """.trimIndent()

    @Test fun readsTheApkOfTheRelease() {
        val r = Releases.parse(sample)!!
        assertEquals("1.2", r.version)
        assertEquals("Stilo 1.2", r.title)
        assertEquals("https://github.com/esempio/Stilo/releases/download/v1.2/Stilo-1.2.apk", r.apkUrl)
        assertEquals(9122800L, r.apkSize)
    }

    @Test fun ignoresReleasesWithoutApkOrNotFinal() {
        assertNull(Releases.parse("""{"tag_name":"v2","assets":[]}"""))
        assertNull(Releases.parse(sample.replace("\"prerelease\":false", "\"prerelease\":true")))
        assertNull(Releases.parse(sample.replace("https://github.com/esempio/Stilo/releases/download/v1.2/Stilo", "http://x/Stilo")))
        assertNull(Releases.parse("non è json"))
    }

    @Test fun comparesVersionsByNumber() {
        assertTrue(Releases.isNewer("v1.10", "1.9"))
        assertTrue(Releases.isNewer("1.1", "1.0"))
        assertTrue(Releases.isNewer("2", "1.9.9"))
        assertFalse(Releases.isNewer("v1.0", "1.0"))
        assertFalse(Releases.isNewer("1.0.0", "1.0"))
        assertFalse(Releases.isNewer("1.1-beta", "1.1"))
        assertFalse(Releases.isNewer("0.9", "1.0"))
    }
}
