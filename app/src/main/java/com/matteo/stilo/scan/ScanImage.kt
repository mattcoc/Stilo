package com.matteo.stilo.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import androidx.annotation.StringRes
import androidx.core.graphics.scale
import com.matteo.stilo.R
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ScanLook(@StringRes val label: Int) { CLEAN(R.string.scan_clean), INK(R.string.scan_ink), PHOTO(R.string.scan_photo) }

/** La foto di un foglio: dalle posizioni degli angoli alla pagina dritta. */
object ScanImage {
    private const val MAX_PHOTO = 3200
    private const val MAX_PAGE = 2400
    private const val SEARCH = 260

    /** Legge la foto già dritta: [ImageDecoder] applica la rotazione scritta dalla fotocamera. */
    suspend fun load(file: File): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val k = MAX_PHOTO.toFloat() / max(info.size.width, info.size.height)
            if (k < 1f) decoder.setTargetSize((info.size.width * k).roundToInt(), (info.size.height * k).roundToInt())
        }
    }

    suspend fun corners(photo: Bitmap): FloatArray = withContext(Dispatchers.Default) {
        val k = SEARCH.toFloat() / max(photo.width, photo.height)
        val small = photo.scale((photo.width * k).roundToInt().coerceAtLeast(1), (photo.height * k).roundToInt().coerceAtLeast(1))
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        PaperScan.corners(px, small.width, small.height)
    }

    /** Ritaglia il foglio, lo raddrizza e lo ripulisce. [limit] è il lato più lungo del risultato, in pixel. */
    suspend fun page(photo: Bitmap, corners: FloatArray, look: ScanLook, limit: Int = MAX_PAGE): Bitmap = withContext(Dispatchers.Default) {
        val q = FloatArray(8) { corners[it] * if (it % 2 == 0) photo.width else photo.height }
        fun side(a: Int, b: Int) = hypot(q[a * 2] - q[b * 2], q[a * 2 + 1] - q[b * 2 + 1])
        val (w, h) = size(max(side(0, 1), side(3, 2)), max(side(0, 3), side(1, 2)), limit)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.WHITE)
        val m = Matrix().apply { setPolyToPoly(q, 0, floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat()), 0, 4) }
        Canvas(out).drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        if (look != ScanLook.PHOTO) {
            val px = IntArray(w * h)
            out.getPixels(px, 0, w, 0, 0, w, h)
            PaperScan.clean(px, w, h, ink = look == ScanLook.INK)
            out.setPixels(px, 0, w, 0, 0, w, h)
        }
        out
    }

    /** Ripreso di sbieco un A4 sembra più largo o più stretto: se ci va vicino, gli si ridanno le sue proporzioni. */
    fun size(w: Float, h: Float, limit: Int): Pair<Int, Int> {
        val long = max(w, h).coerceAtMost(limit.toFloat())
        val ratio = (max(w, h) / minOf(w, h).coerceAtLeast(1f)).let { if (it in 1.24f..1.6f) A4 else it }
        val short = (long / ratio).roundToInt().coerceAtLeast(1)
        return if (w > h) long.roundToInt() to short else short to long.roundToInt()
    }

    private const val A4 = 1.4142f
}
