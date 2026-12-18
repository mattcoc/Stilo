package com.matteo.stilo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.matteo.stilo.data.EraserMode
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.data.PenPreset
import com.matteo.stilo.data.Settings
import com.matteo.stilo.data.SettingsStore
import com.matteo.stilo.data.ShapeKind
import com.matteo.stilo.data.Tool
import com.matteo.stilo.editor.EditorHost
import com.matteo.stilo.editor.InkClipboard

private val TrayHeight = 64.dp

/**
 * Riga degli strumenti. A sinistra le penne, al centro gli altri strumenti, a destra le opzioni di
 * quello attivo. Regola unica: un secondo tocco su ciò che è già selezionato lo fa modificare.
 */
@Composable
fun ToolTray(store: SettingsStore, host: EditorHost, onPickImage: () -> Unit) {
    val s = store.value
    val scheme = MaterialTheme.colorScheme
    val penMenus = remember { PenKind.entries.associateWith { PopoverState() } }
    val eraserMenu = rememberPopover()

    fun tool(t: Tool) {
        if (t != s.tool) {
            host.finishText()
            host.clearSelection()
        }
        store.update { it.copy(tool = t) }
    }

    val options: @Composable () -> Unit = {
        when (s.tool) {
            Tool.PEN -> InkOptions(s.pen, store)
            Tool.SHAPE -> ShapeOptions(store)
            Tool.ERASER -> EraserQuick(store)
            Tool.TEXT -> TextOptions(store, host)
            Tool.LASSO -> LassoOptions(host)
            Tool.LASER -> Hint("Evidenzia mentre spieghi: il segno svanisce da solo.")
            Tool.HAND -> Hint("La penna scorre la pagina senza scrivere.")
        }
    }
    val tools: @Composable () -> Unit = {
        for (kind in PenKind.entries) {
            val on = s.tool == Tool.PEN && s.pen == kind
            Box {
                HangingPen(kind, Color(s.preset(kind).color), on, TrayHeight) {
                    if (on) penMenus.getValue(kind).toggle() else {
                        tool(Tool.PEN)
                        store.update { it.copy(pen = kind) }
                    }
                }
                Popover(penMenus.getValue(kind)) { PenOptions(kind, store) }
            }
        }
        Box {
            HangingPen(null, Color.Transparent, s.tool == Tool.ERASER, TrayHeight) {
                if (s.tool == Tool.ERASER) eraserMenu.toggle() else tool(Tool.ERASER)
            }
            Popover(eraserMenu) { EraserOptions(store) }
        }
        VerticalRule()
        ToolButton(StiloIcons.Lasso, "Lazo", selected = s.tool == Tool.LASSO) { tool(Tool.LASSO) }
        ToolButton(StiloIcons.Shapes, "Forme", selected = s.tool == Tool.SHAPE) { tool(Tool.SHAPE) }
        ToolButton(StiloIcons.Text, "Testo", selected = s.tool == Tool.TEXT) { tool(Tool.TEXT) }
        ToolButton(StiloIcons.Image, "Inserisci immagine") { onPickImage() }
        ToolButton(StiloIcons.Laser, "Puntatore laser", selected = s.tool == Tool.LASER) { tool(Tool.LASER) }
        ToolButton(StiloIcons.Hand, "Solo lettura", selected = s.tool == Tool.HAND) { tool(Tool.HAND) }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().background(scheme.surface)) {
        val full = maxWidth
        val oneRow = full >= 910.dp
        Column {
            Row(
                Modifier.height(TrayHeight).horizontalScroll(rememberScrollState()).widthIn(min = full).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                tools()
                if (oneRow) {
                    VerticalRule()
                    // Larghezza minima fissa: cambiando strumento le penne non si spostano sotto il dito.
                    Row(Modifier.widthIn(min = 318.dp), verticalAlignment = Alignment.CenterVertically) { options() }
                }
            }
            if (!oneRow) {
                HorizontalDivider(color = scheme.outlineVariant)
                Row(
                    Modifier.height(48.dp).horizontalScroll(rememberScrollState()).widthIn(min = full).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) { options() }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text, Modifier.padding(start = 8.dp).width(250.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
    )
}

/** Colori e spessori della penna attiva. */
@Composable
private fun InkOptions(kind: PenKind, store: SettingsStore) {
    val preset = store.value.preset(kind)
    val editColor = rememberPopover(kind)
    val editWidth = rememberPopover(kind)
    fun change(f: (PenPreset) -> PenPreset) = store.update { it.withPreset(kind, f(it.preset(kind))) }

    Box {
        Row {
            preset.colors.forEachIndexed { i, c ->
                Swatch(Color(c), i == preset.colorIndex, "Colore ${i + 1}", 24.dp) {
                    if (i == preset.colorIndex) editColor.toggle() else change { it.copy(colorIndex = i) }
                }
            }
        }
        Popover(editColor, 290.dp) {
            ColorPicker(Color(preset.color)) { c ->
                change { p -> p.copy(colors = p.colors.mapIndexed { i, old -> if (i == p.colorIndex) c.toArgb() else old }) }
            }
        }
    }
    VerticalRule()
    Box {
        Row {
            preset.widths.forEachIndexed { i, w ->
                val shown = if (kind == PenKind.HIGHLIGHTER) w * 0.6f else if (kind == PenKind.BRUSH) w * 0.8f else w * 1.2f
                WidthButton(shown, MaterialTheme.colorScheme.onSurface, i == preset.widthIndex) {
                    if (i == preset.widthIndex) editWidth.toggle() else change { it.copy(widthIndex = i) }
                }
            }
        }
        Popover(editWidth) {
            LabeledSlider("Spessore", preset.width, widthRange(kind), mm(preset.width)) { v ->
                change { p -> p.copy(widths = p.widths.mapIndexed { i, old -> if (i == p.widthIndex) v else old }) }
            }
        }
    }
}

private fun widthRange(kind: PenKind) = when (kind) {
    PenKind.BALL -> 0.5f..6f
    PenKind.FOUNTAIN -> 0.6f..9f
    PenKind.BRUSH -> 1.5f..32f
    PenKind.PENCIL -> 0.6f..18f
    PenKind.HIGHLIGHTER -> 5f..40f
}

@Composable
private fun PenOptions(kind: PenKind, store: SettingsStore) {
    val preset = store.value.preset(kind)
    fun change(f: (PenPreset) -> PenPreset) = store.update { it.withPreset(kind, f(it.preset(kind))) }
    Text(kind.label, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
    LabeledSlider("Spessore", preset.width, widthRange(kind), mm(preset.width)) { v ->
        change { p -> p.copy(widths = p.widths.mapIndexed { i, old -> if (i == p.widthIndex) v else old }) }
    }
    if (kind != PenKind.HIGHLIGHTER) {
        LabeledSlider("Sensibilità alla pressione", preset.sensitivity.toFloat(), 0f..10f, percent(preset.sensitivity), 9) { v ->
            change { it.copy(sensitivity = v.toInt()) }
        }
    }
    LabeledSlider("Stabilizzazione", preset.smoothing.toFloat(), 0f..10f, percent(preset.smoothing), 9) { v ->
        change { it.copy(smoothing = v.toInt()) }
    }
    if (kind == PenKind.HIGHLIGHTER) {
        SwitchRow("Linea sempre dritta", store.value.straightHighlighter) { on -> store.update { it.copy(straightHighlighter = on) } }
        SwitchRow("Aggancia al testo dei PDF", store.value.snapHighlighter, "Passando sopra le righe stampate, l'evidenziatore le copre in modo preciso") { on ->
            store.update { it.copy(snapHighlighter = on) }
        }
    }
    SwitchRow("Raddrizza tenendo fermo", store.value.holdToShape, "Fermati a fine tratto per ottenere linee e figure perfette") { on ->
        store.update { it.copy(holdToShape = on) }
    }
}

private fun percent(v: Int) = if (v == 0) "Spenta" else "${v * 10}%"

@Composable
private fun EraserQuick(store: SettingsStore) {
    val s = store.value
    Segmented(EraserMode.entries, s.eraserMode, { it.label }, Modifier.width(196.dp)) { m -> store.update { it.copy(eraserMode = m) } }
    Spacer(Modifier.width(8.dp))
    for (i in 0..2) {
        val on = i == s.eraserSize
        Box(
            Modifier.size(38.dp).clip(MaterialTheme.shapes.small)
                .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                .then(quietClick { store.update { it.copy(eraserSize = i) } }),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size((9 + i * 6).dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant))
        }
    }
}

@Composable
private fun EraserOptions(store: SettingsStore) {
    val s = store.value
    Text("Gomma", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
    Segmented(EraserMode.entries, s.eraserMode, { it.label }, Modifier.fillMaxWidth()) { m -> store.update { it.copy(eraserMode = m) } }
    SwitchRow("Solo evidenziatore", s.eraserHighlighterOnly, "Lascia intatta la scrittura") { on ->
        store.update { it.copy(eraserHighlighterOnly = on) }
    }
    SwitchRow("Torna alla penna", s.eraserReturns, "Dopo ogni cancellazione") { on -> store.update { it.copy(eraserReturns = on) } }
}

@Composable
private fun ShapeOptions(store: SettingsStore) {
    val s: Settings = store.value
    for (k in ShapeKind.entries) {
        val icon = when (k) {
            ShapeKind.LINE -> StiloIcons.Line
            ShapeKind.ARROW -> StiloIcons.Arrow
            ShapeKind.RECT -> StiloIcons.Rect
            ShapeKind.ELLIPSE -> StiloIcons.Ellipse
            ShapeKind.TRIANGLE -> StiloIcons.Triangle
        }
        ToolButton(icon, k.label, selected = s.shape == k) { store.update { it.copy(shape = k) } }
    }
    VerticalRule()
    val open = rememberPopover()
    val preset = s.preset(s.pen)
    Box {
        Swatch(Color(preset.color), false, "Colore e spessore", 24.dp) { open.toggle() }
        Popover(open, 290.dp) {
            LabeledSlider("Spessore", preset.width, widthRange(s.pen), mm(preset.width)) { v ->
                store.update { st ->
                    val p = st.preset(st.pen)
                    st.withPreset(st.pen, p.copy(widths = p.widths.mapIndexed { i, old -> if (i == p.widthIndex) v else old }))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                preset.colors.forEachIndexed { i, c ->
                    Swatch(Color(c), i == preset.colorIndex, "Colore ${i + 1}", 28.dp) {
                        store.update { st -> st.withPreset(st.pen, st.preset(st.pen).copy(colorIndex = i)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextOptions(store: SettingsStore, host: EditorHost) {
    val s = store.value
    val open = rememberPopover()
    fun change(f: (Settings) -> Settings) {
        store.update(f)
        host.styleEditor()
    }
    ToolButton(StiloIcons.Minus, "Testo più piccolo") { change { it.copy(textSize = (it.textSize - 2).coerceAtLeast(8f)) } }
    Text("${s.textSize.toInt()}", style = MaterialTheme.typography.titleSmall)
    ToolButton(StiloIcons.Plus, "Testo più grande") { change { it.copy(textSize = (it.textSize + 2).coerceAtMost(72f)) } }
    ToolButton(StiloIcons.Bold, "Grassetto", selected = s.textBold) { change { it.copy(textBold = !it.textBold) } }
    Box {
        Swatch(Color(s.textColor), false, "Colore del testo", 24.dp) { open.toggle() }
        Popover(open, 290.dp) {
            ColorPicker(Color(s.textColor)) { c -> change { it.copy(textColor = c.toArgb()) } }
        }
    }
}

@Composable
private fun LassoOptions(host: EditorHost) {
    val can = InkClipboard.items.isNotEmpty()
    ToolButton(StiloIcons.Paste, "Incolla", enabled = can) { host.paste() }
    Hint("Cerchia o tocca ciò che vuoi selezionare.")
}
