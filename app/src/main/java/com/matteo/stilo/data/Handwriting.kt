package com.matteo.stilo.data

import com.matteo.stilo.ink.HandShapes
import com.matteo.stilo.ink.HandSplit
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.roundToInt

/**
 * Una parola scritta a mano e riconosciuta nelle note. Le coordinate sono in unità dell'altezza della
 * x: la linea di base è y = 0, in su è negativo, x = 0 è il bordo sinistro. I tratti hanno gruppi di
 * [InkStroke.STRIDE] valori come in [InkStroke.points].
 */
class HandWord(
    val text: String,
    val strokes: List<FloatArray>,
    /** Per ogni tratto e punto, la lettera di [text] a cui appartiene. */
    val owner: List<IntArray>,
    /** Lettere divise con sicurezza: solo accanto a queste la parola si può tagliare. */
    val sure: BooleanArray,
    /** Pagina da cui viene: se la pagina cambia, le sue parole si imparano di nuovo. */
    val page: String,
    /** Altezza della x sulla pagina, in punti. */
    val size: Float,
    /** Spazio prima della parola seguente, in unità della x; -1 se non c'è. */
    val space: Float,
) {
    /** I pezzi di tratto della lettera [i]. */
    fun inkOf(i: Int): List<FloatArray> = strokes.mapIndexedNotNull { k, s ->
        val from = owner[k].indexOf(i)
        if (from < 0) null else s.copyOfRange(from * InkStroke.STRIDE, (owner[k].lastIndexOf(i) + 1) * InkStroke.STRIDE)
    }
}

/** La scrittura imparata finora. Immutabile: ogni aggiunta ne crea una nuova. */
class HandStyle(val words: List<HandWord> = emptyList()) {
    val letters: Set<Char> by lazy {
        words.flatMapTo(HashSet()) { w -> w.text.filterIndexed { i, _ -> w.sure[i] }.toList() }
    }

    /** Altezza abituale della x, in punti di pagina. */
    val size: Float by lazy { median(words.map { it.size }) ?: 6.5f }
    val space: Float by lazy { median(words.map { it.space }.filter { it > 0f })?.coerceIn(0.5f, 2.2f) ?: 1.1f }

    val shapes: HandShapes by lazy { shapesOf(words) }

    /** Abbastanza lettere per scrivere un testo qualsiasi senza troppi buchi. */
    val ready: Boolean get() = letters.count { it.isLetter() } >= MIN_LETTERS

    /** Sostituisce le parole di [page] con [fresh], tenendo gli esempi più recenti e più vari. */
    fun with(page: String, fresh: List<HandWord>): HandStyle {
        val all = words.filter { it.page != page } + fresh
        val seen = HashMap<String, Int>()
        val kept = all.asReversed().filter { w -> seen.merge(w.text, 1, Int::plus)!! <= PER_TEXT }.asReversed()
        return HandStyle(trim(kept))
    }

    /** Ridivide tutte le parole con le forme imparate: gli errori dei primi giri si correggono da soli. */
    fun refined(): HandStyle {
        val shapes = shapes
        return HandStyle(
            words.map { w ->
                val s = HandSplit.split(w.strokes, w.text, 1f, 0f, shapes) ?: return@map w
                HandWord(w.text, w.strokes, s.owner, sure(s), w.page, w.size, w.space)
            },
        )
    }

    companion object {
        const val MAX_WORDS = 1200
        const val PER_TEXT = 4
        const val MIN_LETTERS = 16
        private const val SURE = 4.5f

        fun sure(s: HandSplit.Split) = BooleanArray(s.cost.size) { s.cost[it] < SURE }

        private fun median(v: List<Float>): Float? = v.sorted().let { it.getOrNull(it.size / 2) }

        /** Oltre il limite escono le parole più vecchie, ma mai quelle con lettere rare. */
        private fun trim(words: List<HandWord>): List<HandWord> {
            var extra = words.size - MAX_WORDS
            if (extra <= 0) return words
            val count = HashMap<Char, Int>()
            for (w in words) for (c in w.text) count.merge(c, 1, Int::plus)
            return words.filter { w ->
                if (extra <= 0 || w.text.any { count.getValue(it) <= 12 }) return@filter true
                for (c in w.text) count.merge(c, -1, Int::plus)
                extra--
                false
            }
        }

        private fun shapesOf(words: List<HandWord>): HandShapes {
            val samples = HashMap<Char, MutableList<FloatArray>>()
            for (w in words.takeLast(500)) {
                val s = HandSplit.split(w.strokes, w.text, 1f, 0f) ?: continue
                for (i in w.text.indices) {
                    if (s.cost[i] < SURE) s.shapes[i]?.let { samples.getOrPut(HandSplit.plain(w.text[i])) { ArrayList() } += it }
                }
            }
            return HandShapes.learn(samples)
        }
    }
}

/** Formato compatto della scrittura imparata: migliaia di tratti in poche centinaia di KB. */
object HandCodec {
    private const val MAGIC = 0x53544857 // "STHW"
    private const val VERSION = 1
    private const val K = 1000f

    fun encode(style: HandStyle): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeInt(MAGIC)
            writeInt(VERSION)
        }
        DataOutputStream(DeflaterOutputStream(bytes)).use { out ->
            out.writeInt(style.words.size)
            for (w in style.words) {
                out.writeUTF(w.text)
                out.writeUTF(w.page)
                out.writeFloat(w.size)
                out.writeFloat(w.space)
                w.sure.forEach(out::writeBoolean)
                out.writeShort(w.strokes.size)
                w.strokes.forEachIndexed { k, s ->
                    val n = s.size / InkStroke.STRIDE
                    out.writeShort(n)
                    for (i in 0 until n) {
                        val o = i * InkStroke.STRIDE
                        out.writeShort((s[o] * K).roundToInt().coerceIn(-32768, 32767))
                        out.writeShort((s[o + 1] * K).roundToInt().coerceIn(-32768, 32767))
                        out.writeShort(s[o + 2].roundToInt().coerceIn(0, 65535))
                        out.writeByte(if (s[o + 3] < 0f) 255 else (s[o + 3] * 250).roundToInt().coerceIn(0, 250))
                        out.writeByte(w.owner[k][i])
                    }
                }
            }
        }
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): HandStyle {
        val raw = ByteArrayInputStream(bytes)
        val head = DataInputStream(raw)
        if (head.readInt() != MAGIC || head.readInt() > VERSION) throw IOException("Scrittura non riconosciuta")
        DataInputStream(InflaterInputStream(raw)).use { inp ->
            return HandStyle(
                List(inp.readInt()) {
                    val text = inp.readUTF()
                    val page = inp.readUTF()
                    val size = inp.readFloat()
                    val space = inp.readFloat()
                    val sure = BooleanArray(text.length) { inp.readBoolean() }
                    val owner = ArrayList<IntArray>()
                    val strokes = List(inp.readUnsignedShort()) {
                        val n = inp.readUnsignedShort()
                        val own = IntArray(n)
                        val pts = FloatArray(n * InkStroke.STRIDE)
                        for (i in 0 until n) {
                            val o = i * InkStroke.STRIDE
                            pts[o] = inp.readShort() / K
                            pts[o + 1] = inp.readShort() / K
                            pts[o + 2] = inp.readUnsignedShort().toFloat()
                            pts[o + 3] = inp.readUnsignedByte().let { p -> if (p == 255) -1f else p / 250f }
                            own[i] = inp.readUnsignedByte()
                        }
                        owner += own
                        pts
                    }
                    HandWord(text, strokes, owner, sure, page, size, space)
                },
            )
        }
    }
}
