package com.matteo.stilo.data

import java.io.StringReader
import java.net.URLDecoder
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.w3c.dom.Element
import org.xml.sax.InputSource

/** Indirizzi, nomi dei file e risposte WebDAV di Nextcloud. Niente Android qui: si prova con i test. */
object WebDav {
    /** Cartella del Nextcloud dell'utente in cui finiscono i backup. */
    const val FOLDER = "Stilo"

    class Entry(val name: String, val size: Long, val modified: Long)

    private const val DAV = "DAV:"
    private val NAME = Regex("""Stilo-\d{4}-\d{2}-\d{2}-\d{6}\.zip""")
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

    const val PROPFIND = """<?xml version="1.0" encoding="utf-8"?>""" +
        """<d:propfind xmlns:d="DAV:"><d:prop><d:getlastmodified/><d:getcontentlength/><d:resourcetype/></d:prop></d:propfind>"""

    /**
     * Da quello che scrive l'utente all'indirizzo base del server: aggiunge https, toglie le parti di
     * pagina copiate dal browser. Restituisce null se l'indirizzo non va bene, anche se è http: la
     * password viaggerebbe in chiaro.
     */
    fun normalizeServer(input: String): String? {
        var s = input.trim()
        if (s.isEmpty() || s.startsWith("http://", ignoreCase = true)) return null
        s = if (s.startsWith("https://", ignoreCase = true)) "https://" + s.substring(8) else if ("://" in s) return null else "https://$s"
        s = s.substringBefore('?').substringBefore('#')
        for (cut in listOf("/index.php", "/remote.php", "/ocs/", "/apps/", "/login")) {
            val i = s.indexOf(cut, 8, ignoreCase = true)
            if (i >= 0) s = s.substring(0, i)
        }
        s = s.trimEnd('/')
        val host = s.substring(8).substringBefore('/')
        if (host.isEmpty() || s.any { it.isWhitespace() }) return null
        return s.takeIf { it.toHttpUrlOrNull() != null }
    }

    fun folder(server: String, user: String): HttpUrl =
        server.toHttpUrl().newBuilder().addPathSegments("remote.php/dav/files").addPathSegment(user).addPathSegment(FOLDER).build()

    fun backupName(time: LocalDateTime) = "Stilo-${time.format(STAMP)}.zip"

    fun isBackup(name: String) = NAME.matches(name)

    /** Backup fatti da Stilo da cancellare per tenerne solo [keep]: il nome contiene la data. */
    fun toPrune(names: List<String>, keep: Int) = names.filter(::isBackup).sortedDescending().drop(keep)

    /** Risposta di PROPFIND (Depth 1): i file della cartella, senza le sottocartelle. */
    fun parseListing(xml: String): List<Entry> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val responses = doc.getElementsByTagNameNS(DAV, "response")
        val out = ArrayList<Entry>()
        for (i in 0 until responses.length) {
            val r = responses.item(i) as? Element ?: continue
            if (r.getElementsByTagNameNS(DAV, "collection").length > 0) continue
            val href = r.text("href") ?: continue
            val name = decode(href.trimEnd('/').substringAfterLast('/'))
            if (name.isEmpty()) continue
            val size = r.text("getcontentlength")?.toLongOrNull() ?: 0L
            val modified = r.text("getlastmodified")?.let {
                runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
            } ?: 0L
            out += Entry(name, size, modified)
        }
        return out
    }

    private fun Element.text(tag: String): String? =
        getElementsByTagNameNS(DAV, tag).item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }

    private fun decode(s: String) = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
}
