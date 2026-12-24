package com.matteo.stilo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.matteo.stilo.data.LineStyle
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.data.PenPreset
import com.matteo.stilo.data.Settings
import com.matteo.stilo.data.SettingsStore
import com.matteo.stilo.data.ShapeFill
import com.matteo.stilo.data.ShapeKind
import com.matteo.stilo.data.TapeColors
import com.matteo.stilo.data.TapeSizes
import com.matteo.stilo.data.Tool
import com.matteo.stilo.editor.EditorHost
import com.matteo.stilo.R
import com.matteo.stilo.str

private val TrayHeight = 48.dp

/**
 * Riga degli strumenti. A sinistra le penne, al centro gli altri strumenti, a destra le opzioni di
 * quello attivo. Regola unica: un secondo tocco su ciò che è già selezionato lo fa modificare.
 */
@Composable
fun ToolTray(store: SettingsStore, host: EditorHost, onPickImage: () -> Unit) {
    val s = store.value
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
        AnimatedContent(s.tool to s.pen, transitionSpec = { rise() }, label = "opzioni") { (tool, pen) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (tool) {
                    Tool.PEN -> InkOptions(pen, store)
                    Tool.SHAPE -> ShapeOptions(store)
                    Tool.ERASER -> EraserQuick(store)
                    Tool.TEXT -> TextOptions(store, host)
                    Tool.LASSO -> LassoOptions(host)
                    Tool.LASER -> Hint(str(R.string.laser_hint))
                    Tool.TAPE -> TapeOptions(store, host)
                    Tool.HAND -> Hint(str(R.string.hand_hint))
                }
            }
        }
    }
    val tools: @Composable () -> Unit = {
        for (kind in PenKind.entries) {
            val on = s.tool == Tool.PEN && s.pen == kind
            Box {
                TrayPen(kind, Color(s.preset(kind).color), on, TrayHeight) {
                    if (on) penMenus.getValue(kind).toggle() else {
                        tool(Tool.PEN)
                        store.update { it.copy(pen = kind) }
                    }
                }
                Popover(penMenus.getValue(kind)) { PenOptions(kind, store) }
            }
        }
        Box {
            TrayPen(null, Color.Transparent, s.tool == Tool.ERASER, TrayHeight) {
                if (s.tool == Tool.ERASER) eraserMenu.toggle() else tool(Tool.ERASER)
            }
            Popover(eraserMenu) { EraserOptions(store) }
        }
        VerticalRule()
        ToolButton(StiloIcons.Lasso, str(R.string.lasso), selected = s.tool == Tool.LASSO) { tool(Tool.LASSO) }
        ToolButton(StiloIcons.Shapes, str(R.string.shapes), selected = s.tool == Tool.SHAPE) { tool(Tool.SHAPE) }
        ToolButton(StiloIcons.Ruler, str(R.string.ruler), selected = host.rulerOn) { host.toggleRuler() }
        ToolButton(StiloIcons.Tape, str(R.string.tape), selected = s.tool == Tool.TAPE) { tool(Tool.TAPE) }
        ToolButton(StiloIcons.Text, str(R.string.text), selected = s.tool == Tool.TEXT) { tool(Tool.TEXT) }
        ToolButton(StiloIcons.Image, str(R.string.insert_image)) { onPickImage() }
        ToolButton(StiloIcons.Laser, str(R.string.laser), selected = s.tool == Tool.LASER) { tool(Tool.LASER) }
        ToolButton(StiloIcons.Hand, str(R.string.read_only), selected = s.tool == Tool.HAND) { tool(Tool.HAND) }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val full = maxWidth
        val oneRow = full >= 1080.dp
        Column {
            Row(
                Modifier.height(TrayHeight).horizontalScroll(rememberScrollState()).widthIn(min = full).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                tools()
                if (oneRow) {
                    VerticalRule()
                    // Larghezza fissa, quanto le opzioni del nastro: cambiando strumento le penne non si spostano sotto il dito.
                    Row(Modifier.width(384.dp), verticalAlignment = Alignment.CenterVertically) { options() }
                }
            }
            if (!oneRow) {
                Row(
                    Modifier.height(BarHeight).horizontalScroll(rememberScrollState()).widthIn(min = full).padding(horizontal = 12.dp),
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
                Swatch(Color(c), i == preset.colorIndex, str(R.string.color_n, i + 1), 22.dp) {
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
            LabeledSlider(str(R.string.thickness), preset.width, widthRange(kind), mm(preset.width)) { v ->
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
    LabeledSlider(str(R.string.thickness), preset.width, widthRange(kind), mm(preset.width)) { v ->
        change { p -> p.copy(widths = p.widths.mapIndexed { i, old -> if (i == p.widthIndex) v else old }) }
    }
    if (kind != PenKind.HIGHLIGHTER) {
        LabeledSlider(str(R.string.pressure), preset.sensitivity.toFloat(), 0f..10f, percent(preset.sensitivity), 9) { v ->
            change { it.copy(sensitivity = v.toInt()) }
        }
    }
    LabeledSlider(str(R.string.stabilization), preset.smoothing.toFloat(), 0f..10f, percent(preset.smoothing), 9) { v ->
        change { it.copy(smoothing = v.toInt()) }
    }
    if (kind == PenKind.HIGHLIGHTER) {
        SwitchRow(str(R.string.straight_highlighter), store.value.straightHighlighter) { on -> store.update { it.copy(straightHighlighter = on) } }
        SwitchRow(str(R.string.snap_highlighter), store.value.snapHighlighter, str(R.string.snap_highlighter_hint)) { on ->
            store.update { it.copy(snapHighlighter = on) }
        }
    }
    SwitchRow(str(R.string.hold_to_shape), store.value.holdToShape, str(R.string.hold_to_shape_hint)) { on ->
        store.update { it.copy(holdToShape = on) }
    }
    if (kind != PenKind.HIGHLIGHTER) {
        SwitchRow(str(R.string.scribble_erase), store.value.scribbleErase, str(R.string.scribble_erase_hint)) { on ->
            store.update { it.copy(scribbleErase = on) }
        }
    }
}

private fun percent(v: Int) = if (v == 0) str(R.string.off) else "${v * 10}%"

@Composable
private fun EraserQuick(store: SettingsStore) {
    val s = store.value
    Segmented(EraserMode.entries, s.eraserMode, { it.label }, Modifier.width(196.dp)) { m -> store.update { it.copy(eraserMode = m) } }
    Spacer(Modifier.width(8.dp))
    for (i in 0..2) {
        SizeButton(i == s.eraserSize, str(R.string.thickness_x, mm(s.copy(eraserSize = i).eraserRadius * 2)), { store.update { it.copy(eraserSize = i) } }) {
            Box(Modifier.size((9 + i * 6).dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant))
        }
    }
}

@Composable
private fun EraserOptions(store: SettingsStore) {
    val s = store.value
    Text(str(R.string.eraser), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
    Segmented(EraserMode.entries, s.eraserMode, { it.label }, Modifier.fillMaxWidth()) { m -> store.update { it.copy(eraserMode = m) } }
    PressureEraseRows(store)
    SwitchRow(str(R.string.highlighter_only), s.eraserHighlighterOnly, str(R.string.highlighter_only_hint)) { on ->
        store.update { it.copy(eraserHighlighterOnly = on) }
    }
    SwitchRow(str(R.string.back_to_pen), s.eraserReturns, str(R.string.back_to_pen_hint)) { on -> store.update { it.copy(eraserReturns = on) } }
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
        Swatch(Color(preset.color), false, str(R.string.color_thickness), 22.dp) { open.toggle() }
        Popover(open, 290.dp) {
            LabeledSlider(str(R.string.thickness), preset.width, widthRange(s.pen), mm(preset.width)) { v ->
                store.update { st ->
                    val p = st.preset(st.pen)
                    st.withPreset(st.pen, p.copy(widths = p.widths.mapIndexed { i, old -> if (i == p.widthIndex) v else old }))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                preset.colors.forEachIndexed { i, c ->
                    Swatch(Color(c), i == preset.colorIndex, str(R.string.color_n, i + 1), 28.dp) {
                        store.update { st -> st.withPreset(st.pen, st.preset(st.pen).copy(colorIndex = i)) }
                    }
                }
            }
        }
    }
    val style = rememberPopover()
    Box {
        ToolButton(StiloIcons.Dashes, str(R.string.line_and_fill), selected = s.shapeStyle != LineStyle.SOLID || s.shapeFill != ShapeFill.NONE) { style.toggle() }
        Popover(style, 320.dp) {
            ShapeStyle(s.shapeStyle, s.shapeFill, { v -> store.update { it.copy(shapeStyle = v) } }, { v -> store.update { it.copy(shapeFill = v) } })
        }
    }
}

/** Contorno e riempimento, per la prossima figura o per quelle selezionate. */
@Composable
fun ColumnScope.ShapeStyle(style: LineStyle, fill: ShapeFill?, onStyle: (LineStyle) -> Unit, onFill: (ShapeFill) -> Unit) {
    SectionLabel(str(R.string.line_style))
    Segmented(LineStyle.entries, style, { it.label }, Modifier.fillMaxWidth(), onStyle)
    if (fill != null) {
        Spacer(Modifier.height(14.dp))
        SectionLabel(str(R.string.shape_fill))
        Segmented(ShapeFill.entries, fill, { it.label }, Modifier.fillMaxWidth(), onFill)
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun TapeOptions(store: SettingsStore, host: EditorHost) {
    val s = store.value
    val scheme = MaterialTheme.colorScheme
    TapeColors.forEachIndexed { i, c ->
        Swatch(Color(c), i == s.tapeColor, str(R.string.color_n, i + 1), 22.dp) { store.update { it.copy(tapeColor = i) } }
    }
    VerticalRule()
    TapeSizes.forEachIndexed { i, h ->
        SizeButton(!s.tapeBox && i == s.tapeSize, str(R.string.thickness_x, mm(h)), { store.update { it.copy(tapeSize = i, tapeBox = false) } }) {
            Box(Modifier.size(22.dp, (4 + i * 5).dp).clip(RoundedCornerShape(1.dp)).background(scheme.onSurfaceVariant))
        }
    }
    ToolButton(StiloIcons.Rect, str(R.string.tape_box), selected = s.tapeBox) { store.update { it.copy(tapeBox = true) } }
    VerticalRule()
    ToolButton(StiloIcons.Eye, str(if (host.tapesOpen) R.string.tape_close_all else R.string.tape_open_all), selected = host.tapesOpen) {
        host.openTapes(!host.tapesOpen)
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
    ToolButton(StiloIcons.Minus, str(R.string.smaller_text)) { change { it.copy(textSize = (it.textSize - 2).coerceAtLeast(8f)) } }
    Text("${s.textSize.toInt()}", style = MaterialTheme.typography.titleSmall)
    ToolButton(StiloIcons.Plus, str(R.string.larger_text)) { change { it.copy(textSize = (it.textSize + 2).coerceAtMost(72f)) } }
    ToolButton(StiloIcons.Bold, str(R.string.bold), selected = s.textBold) { change { it.copy(textBold = !it.textBold) } }
    Box {
        Swatch(Color(s.textColor), false, str(R.string.text_color), 22.dp) { open.toggle() }
        Popover(open, 290.dp) {
            ColorPicker(Color(s.textColor)) { c -> change { it.copy(textColor = c.toArgb()) } }
        }
    }
}

@Composable
private fun LassoOptions(host: EditorHost) {
    ToolButton(StiloIcons.Paste, str(R.string.paste)) { host.paste() }
    Hint(str(R.string.lasso_hint))
}

/** "Premi forte per cancellare" e quanto bisogna premere. */
@Composable
fun PressureEraseRows(store: SettingsStore, inCard: Boolean = false) {
    val s = store.value
    val toggle: (Boolean) -> Unit = { on -> store.update { it.copy(pressureErase = on) } }
    if (inCard) {
        SettingsSwitchRow(str(R.string.press_erase), s.pressureErase, str(R.string.press_erase_hint), toggle)
    } else {
        SwitchRow(str(R.string.press_erase), s.pressureErase, str(R.string.press_erase_hint), onChange = toggle)
    }
    if (s.pressureErase) {
        Column(if (inCard) Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp) else Modifier) {
            LabeledSlider(str(R.string.press_erase_level), s.pressureEraseLevel.toFloat(), 50f..95f, "${s.pressureEraseLevel}%") { v ->
                store.update { it.copy(pressureEraseLevel = v.toInt()) }
            }
            Text(
                str(R.string.press_erase_level_hint),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
