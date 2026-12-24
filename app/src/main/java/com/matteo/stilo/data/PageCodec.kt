package com.matteo.stilo.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * Formato binario di una pagina. Si salvano i punti grezzi della penna e non il contorno: il file
 * resta piccolo e il tratto si può ricostruire a qualsiasi risoluzione.
 */
object PageCodec {
    private const val MAGIC = 0x53544C4F // "STLO"
    private const val VERSION = 2

    /**
     * Le pagine senza novità restano alla versione 1, che si apre anche con le Stilo più vecchie. Con la 2
     * un tratto può avere [EXTRA]: stile del contorno, riempimento e nastro.
     */
    private const val EXTRA = 8

    private fun extra(item: PageItem) = item is InkStroke && (item.style != LineStyle.SOLID || item.fill != 0 || item.tape)

    fun encode(items: List<PageItem>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeInt(MAGIC)
            writeInt(if (items.any(::extra)) VERSION else 1)
        }
        val deflater = Deflater(Deflater.BEST_SPEED)
        DataOutputStream(DeflaterOutputStream(bytes, deflater)).use { out ->
            out.writeInt(items.size)
            for (item in items) {
                when (item) {
                    is InkStroke -> {
                        out.writeByte(1)
                        out.writeLong(item.id)
                        out.writeByte(item.kind.ordinal)
                        out.writeInt(item.color)
                        out.writeFloat(item.size)
                        out.writeByte(item.sensitivity)
                        out.writeByte(item.smoothing)
                        out.writeByte((if (item.shape) 1 else 0) or (if (item.closed) 2 else 0) or (if (item.generated) 4 else 0) or (if (extra(item)) EXTRA else 0))
                        if (extra(item)) {
                            out.writeByte(item.style.ordinal)
                            out.writeInt(item.fill)
                            out.writeBoolean(item.tape)
                        }
                        out.writeFloat(item.unitCm)
                        out.writeInt(item.points.size)
                        val buf = ByteBuffer.allocate(item.points.size * 4)
                        buf.asFloatBuffer().put(item.points)
                        out.write(buf.array())
                    }
                    is ImageItem -> {
                        out.writeByte(2)
                        out.writeLong(item.id)
                        out.writeUTF(item.asset)
                        floatArrayOf(item.cx, item.cy, item.width, item.height, item.rotation).forEach(out::writeFloat)
                    }
                    is TextItem -> {
                        out.writeByte(3)
                        out.writeLong(item.id)
                        val text = item.text.toByteArray()
                        out.writeInt(text.size)
                        out.write(text)
                        floatArrayOf(item.x, item.y, item.width, item.textSize, item.rotation).forEach(out::writeFloat)
                        out.writeInt(item.color)
                        out.writeBoolean(item.bold)
                    }
                }
            }
        }
        deflater.end()
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): List<PageItem> {
        val raw = ByteArrayInputStream(bytes)
        val head = DataInputStream(raw)
        if (head.readInt() != MAGIC) throw IOException("File pagina non riconosciuto")
        if (head.readInt() > VERSION) throw IOException("Pagina creata da una versione più recente di Stilo")
        DataInputStream(InflaterInputStream(raw)).use { inp ->
            val n = inp.readInt()
            val list = ArrayList<PageItem>(n)
            repeat(n) {
                when (val type = inp.readByte().toInt()) {
                    1 -> {
                        val id = inp.readLong()
                        val kind = PenKind.entries[inp.readByte().toInt()]
                        val color = inp.readInt()
                        val size = inp.readFloat()
                        val sens = inp.readByte().toInt()
                        val smooth = inp.readByte().toInt()
                        val flags = inp.readByte().toInt()
                        val more = flags and EXTRA != 0
                        val style = if (more) LineStyle.entries[inp.readByte().toInt()] else LineStyle.SOLID
                        val fill = if (more) inp.readInt() else 0
                        val tape = more && inp.readBoolean()
                        val unit = inp.readFloat()
                        val data = ByteArray(inp.readInt() * 4).also(inp::readFully)
                        val pts = FloatArray(data.size / 4).also { ByteBuffer.wrap(data).asFloatBuffer().get(it) }
                        list += InkStroke(
                            id, kind, color, size, sens, smooth, unit, pts, flags and 1 != 0, flags and 2 != 0, generated = flags and 4 != 0,
                            style = style, fill = fill, tape = tape,
                        )
                    }
                    2 -> list += ImageItem(
                        inp.readLong(), inp.readUTF(), inp.readFloat(), inp.readFloat(),
                        inp.readFloat(), inp.readFloat(), inp.readFloat(),
                    )
                    3 -> {
                        val id = inp.readLong()
                        val text = ByteArray(inp.readInt()).also(inp::readFully).decodeToString()
                        val f = FloatArray(5) { inp.readFloat() }
                        list += TextItem(id, text, f[0], f[1], f[2], f[3], inp.readInt(), inp.readBoolean(), f[4])
                    }
                    else -> throw IOException("Elemento sconosciuto: $type")
                }
            }
            return list
        }
    }
}
