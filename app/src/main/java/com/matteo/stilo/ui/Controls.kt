package com.matteo.stilo.ui

import android.graphics.RectF
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.matteo.stilo.data.PageMeta
import com.matteo.stilo.data.PaperTemplate
import com.matteo.stilo.data.PaperTone
import com.matteo.stilo.ink.AssetStore
import com.matteo.stilo.ink.PageRenderer
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Pulsante-icona con area interattiva accessibile e stato selezionato opzionale. */
@Composable
fun ToolButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .size(48.dp)
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = label, modifier = Modifier.size(23.dp).alpha(if (enabled) 1f else 0.35f),
            tint = tint ?: if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        )
    }
}

@Composable
fun VerticalRule(height: Dp = 28.dp) {
    Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(height).background(MaterialTheme.colorScheme.outlineVariant))
}

/** Stato di un riquadro. Un tocco sul pulsante che lo ha aperto lo chiude, senza riaprirlo subito. */
@Stable
class PopoverState {
    var open by mutableStateOf(false)
        private set
    private var closedAt = 0L

    fun toggle() {
        if (open) close() else if (SystemClock.uptimeMillis() - closedAt > 350) open = true
    }

    fun close() {
        if (open) closedAt = SystemClock.uptimeMillis()
        open = false
    }
}

@Composable
fun rememberPopover(key: Any? = null) = remember(key) { PopoverState() }

/**
 * Riquadro ancorato al pulsante che lo apre. Non prende il focus: se si ricomincia a scrivere mentre è
 * aperto si chiude, ma il tratto parte comunque.
 */
@Composable
fun Popover(state: PopoverState, width: Dp = 300.dp, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(state.open) { state.close() }
    DropdownMenu(
        expanded = state.open, onDismissRequest = state::close, shape = MaterialTheme.shapes.large,
        properties = PopupProperties(focusable = false),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.width(width).padding(horizontal = 18.dp, vertical = 10.dp), content = content)
    }
}

@Composable
fun Menu(open: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded = open, onDismissRequest = onDismiss, shape = MaterialTheme.shapes.medium,
        containerColor = MaterialTheme.colorScheme.surfaceContainer, content = content,
    )
}

@Composable
fun MenuItem(label: String, icon: ImageVector? = null, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(label, color = color, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = color)
            else Spacer(Modifier.size(20.dp))
        },
        enabled = enabled, onClick = onClick, modifier = Modifier.widthIn(min = 240.dp, max = 320.dp).alpha(if (enabled) 1f else 0.4f),
    )
}

@Composable
fun Swatch(color: Color, selected: Boolean, label: String, size: Dp = 26.dp, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(size + 12.dp)
            .clip(CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(size + 8.dp).border(2.dp, scheme.primary, CircleShape))
        Box(
            Modifier.size(size).clip(CircleShape).background(color)
                .border(1.dp, scheme.onSurface.copy(alpha = if (LocalExtras.current.dark) 0.45f else 0.14f), CircleShape),
        )
    }
}

/** Spessore rappresentato da un segno vero, non da un numero. */
@Composable
fun WidthButton(width: Float, color: Color, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(38.dp)
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = str(R.string.thickness_x, mm(width)) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(22.dp)) {
            val w = (width * 1.15f).dp.toPx().coerceIn(1.2.dp.toPx(), 16.dp.toPx())
            val inset = w / 2
            drawLine(color, Offset(inset, size.height - inset), Offset(size.width - inset, inset), w, StrokeCap.Round)
        }
    }
}

/** Spessore in millimetri reali sul foglio. */
fun mm(points: Float): String = "%.1f mm".format(java.util.Locale.getDefault(), points * 25.4f / 72f)

@Composable
fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, steps: Int = 0, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value, onChange, valueRange = range, steps = steps,
            modifier = Modifier.height(36.dp).semantics { contentDescription = label },
        )
    }
}

@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    hint: String? = null,
    shape: Shape = MaterialTheme.shapes.small,
    contentPadding: PaddingValues = PaddingValues(vertical = 8.dp),
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.clip(MaterialTheme.shapes.small).background(scheme.surfaceVariant).padding(3.dp)) {
        for (o in options) {
            val on = o == selected
            Box(
                Modifier.weight(1f).height(40.dp).clip(MaterialTheme.shapes.extraSmall)
                    .background(if (on) scheme.primary else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) { onSelect(o) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(o), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, color = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

private val paletteColors = listOf(
    0x171B2B, 0x535B72, 0x9AA2B8, 0xFFFFFF, 0x6A4A3A, 0xB07B4F,
    0x14267E, 0x2743C9, 0x3F8CFF, 0x1FA8C9, 0x1E7F5C, 0x58A942,
    0x8E1B3A, 0xC4314B, 0xF0554A, 0xF28A1C, 0xF2B200, 0xE8D44D,
    0x4C2A85, 0x7A3FB0, 0xB15AD6, 0xD9448F, 0xF59BBF, 0xA9B6FF,
).map { Color(0xFF000000 or it.toLong()) }

/** Selettore completo: campioni pronti, campo saturazione/luminosità e tinta. */
@Composable
fun ColorPicker(color: Color, onChange: (Color) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    fun emit() {
        onChange(Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))))
    }
    fun set(c: Color) {
        android.graphics.Color.colorToHSV(c.toArgb(), hsv)
        h = hsv[0]; s = hsv[1]; v = hsv[2]
        onChange(c)
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, maxItemsInEachRow = 6) {
        for (c in paletteColors) Swatch(c, c.toArgb() == color.toArgb(), hexOf(c), 28.dp) { set(c) }
    }
    Spacer(Modifier.height(10.dp))
    val hueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, 1f)))
    Canvas(
        Modifier.fillMaxWidth().height(120.dp).clip(MaterialTheme.shapes.small).dragPoint { x, y -> s = x; v = 1 - y; emit() }
            .semantics { contentDescription = str(R.string.saturation_brightness) },
    ) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, hueColor)))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val p = Offset(s * size.width, (1 - v) * size.height)
        drawCircle(Color.White, 8.dp.toPx(), p, style = Stroke(3.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.4f), 9.5.dp.toPx(), p, style = Stroke(1.dp.toPx()))
    }
    Spacer(Modifier.height(12.dp))
    val rainbow = remember { (0..12).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 30f % 360f, 1f, 1f))) } }
    Canvas(
        Modifier.fillMaxWidth().height(26.dp).clip(CircleShape).dragPoint { x, _ -> h = (x * 360f).coerceAtMost(359.9f); emit() }
            .semantics { contentDescription = str(R.string.hue) },
    ) {
        drawRect(Brush.horizontalGradient(rainbow))
        val x = (h / 360f * size.width).coerceIn(13.dp.toPx(), size.width - 13.dp.toPx())
        drawCircle(Color.White, 10.dp.toPx(), Offset(x, size.height / 2), style = Stroke(3.5.dp.toPx()))
    }
}

private fun hexOf(c: Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)

private fun Modifier.dragPoint(onPoint: (Float, Float) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown()
        fun report(o: Offset) = onPoint((o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f))
        report(down.position)
        down.consume()
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            report(change.position)
            change.consume()
        }
    }
}

/** Anteprima di un foglio, disegnata dallo stesso motore delle pagine vere. */
@Composable
fun PaperPreview(template: PaperTemplate, tone: PaperTone, w: Float, h: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val renderer = remember { PageRenderer(AssetStore(context.cacheDir)) }
    Canvas(modifier.aspectRatio(w / h)) {
        val k = size.width / w
        drawIntoCanvas {
            val c = it.nativeCanvas
            c.save()
            c.clipRect(0f, 0f, size.width, size.height)
            c.scale(k, k)
            renderer.drawPaper(c, PageMeta("", w, h, template, tone), RectF(0f, 0f, w, h))
            c.restore()
        }
    }
}

@Composable
fun PaperPicker(
    template: PaperTemplate, tone: PaperTone, w: Float, h: Float, onTemplate: (PaperTemplate) -> Unit, onTone: (PaperTone) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Segmented(PaperTone.entries, tone, { it.label }, Modifier.fillMaxWidth(), onTone)
    Spacer(Modifier.height(12.dp))
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), maxItemsInEachRow = 4) {
        for (t in PaperTemplate.entries) {
            val on = t == template
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.small).selectable(on, role = Role.RadioButton) { onTemplate(t) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.fillMaxWidth().height(84.dp).clip(MaterialTheme.shapes.small)
                        .border(if (on) 2.5.dp else 1.dp, if (on) scheme.primary else scheme.outlineVariant, MaterialTheme.shapes.small)
                        .background(Color(tone.paper)),
                ) {
                    // Porzione ingrandita: a pagina intera righe e quadretti non si distinguerebbero.
                    PaperDetail(t, tone, w, h)
                }
                Text(
                    t.label, Modifier.padding(vertical = 5.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = if (on) scheme.primary else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BoxScope.PaperDetail(template: PaperTemplate, tone: PaperTone, w: Float, h: Float) {
    val context = LocalContext.current
    val renderer = remember { PageRenderer(AssetStore(context.cacheDir)) }
    val whole = template in setOf(PaperTemplate.CORNELL, PaperTemplate.WEEK, PaperTemplate.MUSIC)
    Canvas(Modifier.matchParentSize()) {
        val shown = if (whole) w * 0.8f else w * 0.26f
        val k = size.width / shown
        drawIntoCanvas {
            val c = it.nativeCanvas
            c.save()
            c.clipRect(0f, 0f, size.width, size.height)
            c.scale(k, k)
            if (!whole) c.translate(-12f, -62f)
            renderer.drawPaper(c, PageMeta("", w, h, template, tone), RectF(0f, 0f, w, h))
            c.restore()
        }
    }
}

@Composable
fun TextPrompt(title: String, label: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ok = value.text.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                value, { value = it }, label = { Text(label) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (ok) onConfirm(value.text.trim()) }),
            )
        },
        confirmButton = { Button({ onConfirm(value.text.trim()) }, enabled = ok) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text(str(R.string.cancel)) } },
    )
}

@Composable
fun Confirm(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(body) },
        confirmButton = {
            Button(
                onConfirm,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onDismiss) { Text(str(R.string.cancel)) } },
    )
}

/** Inchiostro leggibile su un colore di fondo qualsiasi. */
fun onColor(c: Color) = if (c.luminance() > 0.45f) Color(0xFF171B2B) else Color.White

@Composable
fun quietClick(onClick: () -> Unit) = Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onClick)

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun SettingsSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 4.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SettingsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalExtras.current.dark
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (dark) scheme.surfaceContainer else scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = if (dark) 0.45f else 0.6f)),
    ) {
        Column(content = content)
    }
}

@Composable
fun SettingsDivider() {
    HorizontalDivider(
        Modifier.padding(horizontal = 16.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
}

@Composable
fun SettingsSwitchRow(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    SwitchRow(
        label = label,
        checked = checked,
        hint = hint,
        shape = RectangleShape,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        onChange = onChange,
    )
}

@Composable
fun SettingsActionRow(
    label: String,
    hint: String? = null,
    trailingIcon: ImageVector? = StiloIcons.Chevron,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = tint ?: scheme.onSurface)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        if (trailingIcon != null) {
            Icon(trailingIcon, null, Modifier.size(18.dp), tint = tint ?: scheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SettingsStatusBanner(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    busy: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = if (isError) scheme.error else scheme.primary
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(accent.copy(alpha = if (LocalExtras.current.dark) 0.14f else 0.09f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(16.dp), color = accent, strokeWidth = 2.dp)
        } else if (!isError) {
            Icon(StiloIcons.Check, null, Modifier.size(16.dp), tint = accent)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = accent)
    }
}

@Composable
fun CenterMessage(title: String, body: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(
        modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            body, Modifier.padding(top = 8.dp, bottom = 20.dp).fillMaxWidth().widthIn(max = 380.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        action()
    }
}
