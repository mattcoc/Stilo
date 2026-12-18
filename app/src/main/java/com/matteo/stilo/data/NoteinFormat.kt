package com.matteo.stilo.data

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Tratti di Notein salvati in binario (colonna `ink_stroke_blob`): un messaggio protobuf con
 * spessore (4), colore (5), nome del pennino (7), coordinate x,y (10), cinque valori per punto
 * (11: tempo, pressione e altri) e due matrici 3x3 (12, 13) che insieme portano i punti sulla pagina.
 * Niente Android qui: si prova con i test.
 */
object NoteinFormat {
    class Stroke(
        val brush: String,
        val width: Float,
        val color: Int,
        /** Coordinate già sulla pagina di Notein, a coppie x,y. */
        val xy: FloatArray,
        val times: FloatArray?,
        val pressures: FloatArray?,
    )

    private val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    fun parseStroke(blob: ByteArray): Stroke? {
        var width = 1f
        var color = 0xFF000000.toInt()
        var brush = ""
        var xy: FloatArray? = null
        var attrs: FloatArray? = null
        var m12: FloatArray? = null
        var m13: FloatArray? = null
        val r = Reader(blob)
        try {
            while (r.more()) {
                val key = r.varint()
                val field = (key ushr 3).toInt()
                when ((key and 7).toInt()) {
                    0 -> r.varint().let { if (field == 5) color = argb(it) }
                    1 -> r.skip(8)
                    5 -> r.float().let { if (field == 4) width = it }
                    2 -> {
                        val bytes = r.bytes()
                        when (field) {
                            7 -> brush = bytes.decodeToString()
                            10 -> xy = floats(bytes)
                            11 -> attrs = floats(bytes)
                            12 -> m12 = floats(bytes).takeIf { it.size == 9 }
                            13 -> m13 = floats(bytes).takeIf { it.size == 9 }
                        }
                    }
                    else -> return null
                }
            }
        } catch (_: IndexOutOfBoundsException) {
            return null
        }
        val raw = xy?.takeIf { it.size >= 2 } ?: return null
        val m = multiply(m13 ?: IDENTITY, m12 ?: IDENTITY)
        val n = raw.size / 2
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            val x = raw[i * 2]
            val y = raw[i * 2 + 1]
            out[i * 2] = m[0] * x + m[1] * y + m[2]
            out[i * 2 + 1] = m[3] * x + m[4] * y + m[5]
        }
        val scale = sqrt(abs(m[0] * m[4] - m[1] * m[3])).takeIf { it > 0f } ?: 1f
        val a = attrs?.takeIf { it.size == n * ATTRS }
        return Stroke(
            brush, width * scale, color, out,
            a?.let { FloatArray(n) { i -> it[i * ATTRS] } },
            a?.let { FloatArray(n) { i -> it[i * ATTRS + 1] } },
        )
    }

    /** Il colore arriva come intero ARGB o come colore di Compose (ARGB nei 32 bit alti). */
    fun argb(v: Long): Int = if (v in Int.MIN_VALUE.toLong()..0xFFFFFFFFL) v.toInt() else (v ushr 32).toInt()

    /** Prodotto di matrici 3x3 per righe: prima [b], poi [a]. */
    fun multiply(a: FloatArray, b: FloatArray) = FloatArray(9) { i ->
        val row = i / 3
        val col = i % 3
        a[row * 3] * b[col] + a[row * 3 + 1] * b[3 + col] + a[row * 3 + 2] * b[6 + col]
    }

    /**
     * Notein salva un'ellisse come i quattro estremi dei suoi assi, a volte ripetuti: sinistra, alto,
     * destra, basso (anche ruotati). Restituisce i punti del contorno, o null se i dati non bastano.
     */
    fun ellipse(xy: FloatArray, segments: Int = 72): FloatArray? {
        if (xy.size < 8) return null
        val cx = (xy[0] + xy[4]) / 2
        val cy = (xy[1] + xy[5]) / 2
        val ux = (xy[4] - xy[0]) / 2
        val uy = (xy[5] - xy[1]) / 2
        val vx = (xy[6] - xy[2]) / 2
        val vy = (xy[7] - xy[3]) / 2
        if (abs(ux * vy - uy * vx) < 1e-3f) return null
        return FloatArray(segments * 2) { j ->
            val t = 2 * Math.PI * (j / 2) / segments
            val c = kotlin.math.cos(t).toFloat()
            val s = kotlin.math.sin(t).toFloat()
            if (j % 2 == 0) cx + ux * c + vx * s else cy + uy * c + vy * s
        }
    }

    private const val ATTRS = 5

    private fun floats(b: ByteArray): FloatArray {
        val n = b.size / 4
        return FloatArray(n) { i ->
            val o = i * 4
            Float.fromBits((b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
                ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24))
        }
    }

    private class Reader(private val b: ByteArray) {
        private var i = 0
        fun more() = i < b.size
        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val x = b[i++].toInt() and 0xFF
                result = result or ((x and 0x7F).toLong() shl shift)
                if (x and 0x80 == 0) return result
                shift += 7
                if (shift > 63) throw IndexOutOfBoundsException()
            }
        }
        fun float(): Float {
            val v = floats(b.copyOfRange(i, i + 4))[0]
            i += 4
            return v
        }
        fun skip(n: Int) {
            if (i + n > b.size) throw IndexOutOfBoundsException()
            i += n
        }
        fun bytes(): ByteArray {
            val n = varint().toInt()
            if (n < 0 || i + n > b.size) throw IndexOutOfBoundsException()
            return b.copyOfRange(i, i + n).also { i += n }
        }
    }
}
