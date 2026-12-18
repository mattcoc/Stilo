package com.matteo.stilo.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** Le release pubblicate su GitHub e il confronto tra versioni. Niente Android qui: si prova con i test. */
object Releases {
    data class Release(
        val version: String,
        val title: String,
        val page: String,
        val apkUrl: String,
        val apkSize: Long,
    )

    /** La risposta di `GET /repos/{repo}/releases/latest`; null se non c'è un APK da installare. */
    fun parse(text: String): Release? {
        val o = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        if (o.bool("draft") == true || o.bool("prerelease") == true) return null
        val tag = o.str("tag_name") ?: return null
        val apk = (o["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("name").orEmpty().endsWith(".apk", ignoreCase = true) } ?: return null
        val url = apk.str("browser_download_url")?.takeIf { it.startsWith("https://") } ?: return null
        return Release(
            version = tag.trim().removePrefix("v").removePrefix("V"),
            title = o.str("name")?.takeIf { it.isNotBlank() } ?: tag,
            page = o.str("html_url").orEmpty(),
            apkUrl = url,
            apkSize = (apk["size"] as? JsonPrimitive)?.longOrNull ?: -1L,
        )
    }

    /** "v1.10.2-beta" → [1, 10, 2]. */
    fun numbers(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
            .split('.').map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }

    fun isNewer(remote: String, current: String): Boolean {
        val a = numbers(remote)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
}
