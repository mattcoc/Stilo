package com.matteo.stilo.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.matteo.stilo.R
import com.matteo.stilo.scan.PaperScan
import com.matteo.stilo.scan.ScanImage
import com.matteo.stilo.scan.ScanLook
import com.matteo.stilo.str
import java.io.File
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Dopo lo scatto: si sistemano gli angoli del foglio e si sceglie come ripulirlo. */
@Composable
fun ScanDialog(
    file: File, onDismiss: () -> Unit, onRetake: () -> Unit, onPick: () -> Unit,
    onPlace: (Bitmap, FloatArray, ScanLook) -> Unit, onPage: (Bitmap, FloatArray, ScanLook) -> Unit,
) {
    var photo by remember(file) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(file) { mutableStateOf(false) }
    var corners by remember(file) { mutableStateOf(PaperScan.WHOLE) }
    var look by rememberSaveable { mutableStateOf(ScanLook.CLEAN) }
    var result by remember(file) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(file) {
        try {
            val p = ScanImage.load(file)
            corners = ScanImage.corners(p)
            photo = p
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Stilo", "Foto non leggibile", e)
            failed = true
        }
    }
    LaunchedEffect(photo, corners, look) {
        val p = photo ?: return@LaunchedEffect
        if (result != null) delay(90)
        result = ScanImage.page(p, corners, look, PREVIEW)
    }

    val p = photo
    StiloDialog(str(R.string.scan_title), onDismiss, 1000.dp, actions = {
        TextButton(onRetake) { Text(str(R.string.scan_retake)) }
        TextButton(onPick) { Text(str(R.string.scan_pick)) }
        Spacer(Modifier.weight(1f))
        TextButton({ p?.let { onPlace(it, corners, look) } }, enabled = p != null) { Text(str(R.string.scan_place)) }
        Button({ p?.let { onPage(it, corners, look) } }, enabled = p != null) { Text(str(R.string.scan_page)) }
    }) {
        Text(
            str(if (failed) R.string.image_read_failed else R.string.scan_hint), Modifier.padding(bottom = 12.dp),
            style = MaterialTheme.typography.bodyMedium, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val high = (LocalConfiguration.current.screenHeightDp * 0.52f).dp
        Row(Modifier.fillMaxWidth().height(high), Arrangement.spacedBy(20.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (p != null) CornerPicker(p, corners) { corners = it } else if (!failed) CircularProgressIndicator()
            }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                result?.let {
                    Image(
                        it.asImageBitmap(), str(R.string.scan_result), Modifier.aspectRatio(it.width.toFloat() / it.height, matchHeightConstraintsFirst = it.height > it.width)
                            .clip(MaterialTheme.shapes.small),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Segmented(ScanLook.entries, look, { str(it.label) }, Modifier.fillMaxWidth()) { look = it }
    }
}

private const val PREVIEW = 900

/** La foto con i quattro angoli del foglio da trascinare. */
@Composable
private fun CornerPicker(photo: Bitmap, corners: FloatArray, onChange: (FloatArray) -> Unit) {
    val now by rememberUpdatedState(corners)
    val accent = MaterialTheme.colorScheme.primary
    var held by remember { mutableStateOf(-1) }
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val ratio = photo.width.toFloat() / photo.height
        Box(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = maxWidth / maxHeight > ratio)) {
            Image(photo.asImageBitmap(), null, Modifier.matchParentSize().clip(MaterialTheme.shapes.small).background(Color.Black))
            Canvas(
                Modifier.matchParentSize().pointerInput(photo) {
                    val reach = 56.dp.toPx()
                    detectDragGestures(
                        onDragStart = { at ->
                            held = (0..3).minBy { hypot(now[it * 2] * size.width - at.x, now[it * 2 + 1] * size.height - at.y) }
                                .takeIf { hypot(now[it * 2] * size.width - at.x, now[it * 2 + 1] * size.height - at.y) < reach } ?: -1
                        },
                        onDragEnd = { held = -1 },
                        onDragCancel = { held = -1 },
                    ) { change, d ->
                        if (held < 0) return@detectDragGestures
                        change.consume()
                        val next = now.copyOf()
                        next[held * 2] = (next[held * 2] + d.x / size.width).coerceIn(0f, 1f)
                        next[held * 2 + 1] = (next[held * 2 + 1] + d.y / size.height).coerceIn(0f, 1f)
                        if (PaperScan.convex(next) && PaperScan.area(next) > 0.01f) onChange(next)
                    }
                },
            ) {
                fun at(i: Int) = Offset(corners[i * 2] * size.width, corners[i * 2 + 1] * size.height)
                val quad = Path().apply {
                    moveTo(at(0).x, at(0).y)
                    for (i in 1..3) lineTo(at(i).x, at(i).y)
                    close()
                }
                val shade = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
                    addPath(quad)
                }
                drawPath(shade, Color.Black.copy(alpha = 0.45f))
                drawPath(quad, accent, style = Stroke(2.5.dp.toPx()))
                for (i in 0..3) {
                    val r = (if (i == held) 16 else 11).dp.toPx()
                    drawCircle(Color.White.copy(alpha = if (i == held) 0.35f else 1f), r, at(i))
                    drawCircle(accent, r, at(i), style = Stroke(3.dp.toPx()))
                }
            }
        }
    }
}
