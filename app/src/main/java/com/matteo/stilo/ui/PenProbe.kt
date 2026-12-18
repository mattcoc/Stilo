package com.matteo.stilo.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.matteo.stilo.data.PenButtonAction
import com.matteo.stilo.data.SettingsStore
import com.matteo.stilo.editor.EditorHost
import kotlin.math.roundToInt

private class Sample(
    val tool: String, val pressure: Float, val tilt: Int?, val rate: Int, val buttons: List<String>, val hovering: Boolean,
)

/** Foglio di prova: disegna ciò che arriva e racconta i segnali grezzi di penna e pulsanti. */
@SuppressLint("ViewConstructor")
private class ProbeView(
    context: Context, private val onSample: (Sample) -> Unit, private val onKey: (KeyEvent) -> Unit,
) : View(context) {
    private var bitmap: Bitmap? = null
    private var canvas: Canvas? = null
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val density = resources.displayMetrics.density
    private var lx = 0f
    private var ly = 0f
    private val times = ArrayDeque<Long>()

    init {
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { requestFocus() }
    }

    /** Come nell'editor: più avanti nella catena Pag↑/Pag↓ andrebbero persi. */
    override fun dispatchKeyEventPreIme(ev: KeyEvent): Boolean {
        if (ev.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEventPreIme(ev)
        onKey(ev)
        return EditorHost.penButtonOf(ev) != null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val next = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(next)
        bitmap?.let { c.drawBitmap(it, 0f, 0f, null) }
        bitmap = next
        canvas = c
    }

    fun clear() {
        bitmap?.eraseColor(0)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        bitmap?.let { c.drawBitmap(it, 0f, 0f, null) }
    }

    private fun line(x: Float, y: Float, p: Float) {
        paint.strokeWidth = (0.8f + p * 9f) * density
        canvas?.drawLine(lx, ly, x, y, paint)
        lx = x
        ly = y
    }

    private fun report(ev: MotionEvent, hovering: Boolean) {
        val buttons = buildList {
            if (ev.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) add("principale")
            if (ev.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY != 0) add("secondo")
            val other = ev.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY).inv()
            if (other != 0) add("codice $other")
        }
        val tool = when (ev.getToolType(0)) {
            MotionEvent.TOOL_TYPE_STYLUS -> "Penna"
            MotionEvent.TOOL_TYPE_ERASER -> "Gomma della penna"
            MotionEvent.TOOL_TYPE_FINGER -> "Dito"
            MotionEvent.TOOL_TYPE_MOUSE -> "Mouse"
            else -> "Sconosciuto"
        }
        val tilts = ev.device?.getMotionRange(MotionEvent.AXIS_TILT) != null
        val tilt = if (tilts) Math.toDegrees(ev.getAxisValue(MotionEvent.AXIS_TILT).toDouble()).roundToInt() else null
        val span = if (times.size > 1) times.last() - times.first() else 0L
        val rate = if (span > 0) ((times.size - 1) * 1000f / span).roundToInt() else 0
        onSample(Sample(tool, if (hovering) 0f else ev.pressure, tilt, rate, buttons, hovering))
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestFocus()
                requestUnbufferedDispatch(ev)
                times.clear()
                lx = ev.x
                ly = ev.y
                line(ev.x, ev.y, ev.pressure)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until ev.historySize) {
                    line(ev.getHistoricalX(i), ev.getHistoricalY(i), ev.getHistoricalPressure(i))
                    times += ev.getHistoricalEventTime(i)
                }
                line(ev.x, ev.y, ev.pressure)
                times += ev.eventTime
                while (times.size > 80) times.removeFirst()
            }
        }
        report(ev, false)
        invalidate()
        return true
    }

    override fun onGenericMotionEvent(ev: MotionEvent): Boolean {
        report(ev, true)
        return true
    }

    override fun onHoverEvent(ev: MotionEvent): Boolean {
        report(ev, true)
        return true
    }
}

@Composable
fun PenProbeScreen(store: SettingsStore, onProbe: (((KeyEvent) -> Unit)?) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var sample by remember { mutableStateOf<Sample?>(null) }
    var lastKey by remember { mutableStateOf<String?>(null) }
    var lastButton by remember { mutableStateOf<String?>(null) }
    val onKey = { ev: KeyEvent ->
        if (ev.action == KeyEvent.ACTION_DOWN && ev.keyCode != KeyEvent.KEYCODE_BACK) {
            val role = when (EditorHost.penButtonOf(ev)) {
                0 -> " (pulsante principale)"
                1 -> " (secondo pulsante)"
                else -> ""
            }
            lastKey = KeyEvent.keyCodeToString(ev.keyCode).removePrefix("KEYCODE_") + role
        }
    }
    val view = remember {
        ProbeView(context, { s ->
            sample = s
            if (s.buttons.isNotEmpty()) lastButton = s.buttons.joinToString(" e ")
        }, onKey)
    }
    view.paint.color = scheme.onSurface.toArgb()
    DisposableEffect(Unit) {
        onProbe(onKey)
        onDispose { onProbe(null) }
    }
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolButton(StiloIcons.Back, "Chiudi la prova", onClick = onClose)
                Text("Prova la penna", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                TextButton({ view.clear() }) { Text("Pulisci") }
            }
            Row(Modifier.weight(1f).padding(bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(Modifier.weight(1f).clip(MaterialTheme.shapes.large).background(scheme.surface)) {
                    AndroidView({ view }, Modifier.fillMaxSize())
                    if (sample == null) {
                        Text(
                            "Scrivi qui variando la pressione, poi premi i pulsanti della penna.",
                            Modifier.align(Alignment.Center).padding(24.dp), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant,
                        )
                    }
                }
                Column(Modifier.width(250.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val s = sample
                    Reading("Strumento", s?.tool?.let { if (s.hovering) "$it, sollevata" else it })
                    Column {
                        Reading("Pressione", s?.let { "${(it.pressure * 100).roundToInt()}%" })
                        LinearProgressIndicator({ s?.pressure?.coerceIn(0f, 1f) ?: 0f }, Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                    Reading("Campioni al secondo", s?.rate?.takeIf { it > 0 }?.toString())
                    Reading("Inclinazione", if (s == null) null else s.tilt?.let { "$it°" } ?: "Non rilevata")
                    Reading("Ultimo pulsante", lastButton)
                    Reading("Ultimo tasto ricevuto", lastKey)
                    val set = store.value
                    if (lastButton == null && lastKey == null && s != null) {
                        Text(
                            "Se premi un pulsante e qui non compare nulla, il sistema lo tiene per sé.",
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                    } else if (s != null && set.primaryButton != PenButtonAction.NONE) {
                        Text(
                            "Principale: ${set.primaryButton.label.lowercase()}. Secondo: ${set.secondaryButton.label.lowercase()}.",
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Reading(label: String, value: String?) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "In attesa", style = MaterialTheme.typography.titleMedium)
    }
}
