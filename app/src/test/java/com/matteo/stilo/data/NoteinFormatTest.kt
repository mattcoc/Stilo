package com.matteo.stilo.data

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NoteinFormatTest {
    private class Proto {
        val out = ByteArrayOutputStream()
        fun varint(v: Long) {
            var x = v
            while (true) {
                if (x and 0x7FL.inv() == 0L) { out.write(x.toInt()); return }
                out.write(((x and 0x7F) or 0x80).toInt())
                x = x ushr 7
            }
        }
        fun key(field: Int, type: Int) = varint(((field shl 3) or type).toLong())
        fun f32(field: Int, v: Float) {
            key(field, 5)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(v).array())
        }
        fun bytes(field: Int, b: ByteArray) { key(field, 2); varint(b.size.toLong()); out.write(b) }
        fun floats(field: Int, vararg v: Float) {
            val b = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            v.forEach { b.putFloat(it) }
            bytes(field, b.array())
        }
        fun int(field: Int, v: Long) { key(field, 0); varint(v) }
    }

    @Test fun decodesPointsThroughBothMatrices() {
        val p = Proto()
        p.bytes(1, "id".toByteArray())
        p.int(3, 1_700_000_000_000)
        p.f32(4, 2f)
        p.int(5, 0xFF2040A0L shl 32)
        p.bytes(7, "notein-ballpoint-v1".toByteArray())
        p.floats(10, 0f, 0f, 10f, 5f)
        p.floats(11, 0f, 0.4f, 0f, 0f, 0f, 16f, 0.8f, 0f, 0f, 0f)
        p.floats(12, 2f, 0f, 0f, 0f, 2f, 0f, 0f, 0f, 1f) // zoom x2
        p.floats(13, 1f, 0f, 100f, 0f, 1f, 50f, 0f, 0f, 1f) // poi spostamento
        val s = NoteinFormat.parseStroke(p.out.toByteArray())
        assertNotNull(s)
        s!!
        assertArrayEquals(floatArrayOf(100f, 50f, 120f, 60f), s.xy, 1e-4f)
        assertEquals(4f, s.width, 1e-4f)
        assertEquals(0xFF2040A0.toInt(), s.color)
        assertEquals("notein-ballpoint-v1", s.brush)
        assertArrayEquals(floatArrayOf(0f, 16f), s.times, 1e-4f)
        assertArrayEquals(floatArrayOf(0.4f, 0.8f), s.pressures, 1e-4f)
    }

    @Test fun plainArgbColorAndNoMatrices() {
        val p = Proto()
        p.int(5, 0xFFFF0000L)
        p.floats(10, 3f, 4f)
        val s = NoteinFormat.parseStroke(p.out.toByteArray())!!
        assertEquals(0xFFFF0000.toInt(), s.color)
        assertArrayEquals(floatArrayOf(3f, 4f), s.xy, 0f)
        assertNull(s.times)
    }

    @Test fun colorEncodings() {
        assertEquals(0xFFF8E384.toInt(), NoteinFormat.argb(0xFFF8E384L)) // ARGB senza segno
        assertEquals(0xFFF8E384.toInt(), NoteinFormat.argb(0xFFF8E384.toInt().toLong())) // ARGB con segno
        assertEquals(0xFFF8E384.toInt(), NoteinFormat.argb(0xFFF8E384L shl 32)) // colore di Compose
    }

    @Test fun truncatedBlobIsRejected() {
        val p = Proto()
        p.floats(10, 1f, 2f, 3f, 4f)
        val b = p.out.toByteArray()
        assertNull(NoteinFormat.parseStroke(b.copyOf(b.size - 3)))
        assertNull(NoteinFormat.parseStroke(ByteArray(0)))
    }

    @Test fun ellipseFromAxisEnds() {
        // cerchio di raggio 10 centrato in (50, 60): sinistra, alto, destra, basso
        val e = NoteinFormat.ellipse(floatArrayOf(40f, 60f, 50f, 50f, 60f, 60f, 50f, 70f, 40f, 60f, 50f, 50f))!!
        for (i in 0 until e.size / 2) {
            val d = kotlin.math.hypot(e[i * 2] - 50f, e[i * 2 + 1] - 60f)
            assertEquals(10f, d, 1e-3f)
        }
        assertNull(NoteinFormat.ellipse(floatArrayOf(0f, 0f, 1f, 1f)))
    }

    @Test fun matrixOrder() {
        val scale = floatArrayOf(2f, 0f, 0f, 0f, 2f, 0f, 0f, 0f, 1f)
        val move = floatArrayOf(1f, 0f, 10f, 0f, 1f, 20f, 0f, 0f, 1f)
        // prima scala poi sposta: lo spostamento non viene scalato
        val m = NoteinFormat.multiply(move, scale)
        assertEquals(10f, m[2], 0f)
        assertEquals(20f, m[5], 0f)
        assertEquals(2f, m[0], 0f)
    }
}
