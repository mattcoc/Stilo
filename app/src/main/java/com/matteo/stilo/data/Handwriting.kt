package com.matteo.stilo.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Un carattere scritto a mano durante l'addestramento. Le coordinate sono in unità della riga guida:
 * la linea di base è y = 0, quella delle maiuscole y = -1 (in su è negativo, come sullo schermo) e
 * x = 0 è il bordo sinistro dell'inchiostro. Ogni tratto ha gruppi di [InkStroke.STRIDE] valori:
 * x, y, tempo dall'inizio del tratto (ms), pressione (-1 se assente).
 */
@Serializable
class Glyph(val strokes: List<FloatArray>, val width: Float)

/** La calligrafia imparata: per ogni carattere, fino a [HandwritingStore.MAX_SAMPLES] esempi. */
@Serializable
data class HandStyle(val glyphs: Map<String, List<Glyph>> = emptyMap()) {
    val learned: Int get() = glyphs.count { it.value.isNotEmpty() }
    fun samples(c: String): Int = glyphs[c]?.size ?: 0
}

/** I caratteri da insegnare, a gruppi che stanno in una schermata. Prima le minuscole: sono le più usate. */
object HandAlphabet {
    val groups: List<String> = listOf(
        "abcdefgh", "ijklmnop", "qrstuvwx", "yzàèéìòù",
        "ABCDEFGH", "IJKLMNOP", "QRSTUVWX", "YZ.,;:!?",
        "01234567", "89'\"-()/", "+=%&@€*#",
    )
    val all: String = groups.joinToString("")
}

class HandwritingStore(context: Context, private val scope: CoroutineScope) {
    /** Sta nella cartella della libreria, così entra nei backup insieme ai quaderni. */
    private val file = File(context.filesDir, "library/handwriting.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val writing = Mutex()

    var value by mutableStateOf(load())
        private set

    private fun load(): HandStyle = runCatching {
        if (file.exists()) json.decodeFromString(HandStyle.serializer(), file.readText()) else null
    }.getOrNull() ?: HandStyle()

    /** Rilegge da disco, per esempio dopo il ripristino di un backup. */
    fun reload() {
        value = load()
    }

    /** Aggiunge nuovi esempi; per ogni carattere si tengono gli ultimi [MAX_SAMPLES]. */
    fun add(samples: Map<String, Glyph>) {
        if (samples.isEmpty()) return
        val next = value.glyphs.toMutableMap()
        for ((c, g) in samples) next[c] = ((next[c] ?: emptyList()) + g).takeLast(MAX_SAMPLES)
        save(HandStyle(next))
    }

    fun forget(c: String) = save(HandStyle(value.glyphs - c))

    fun clear() = save(HandStyle())

    private fun save(style: HandStyle) {
        value = style
        scope.launch(Dispatchers.IO) {
            writing.withLock {
                file.parentFile?.mkdirs()
                val tmp = File(file.path + ".tmp")
                tmp.writeText(json.encodeToString(HandStyle.serializer(), style))
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
        }
    }

    companion object {
        const val MAX_SAMPLES = 3
        const val FILE_NAME = "handwriting.json"
    }
}
