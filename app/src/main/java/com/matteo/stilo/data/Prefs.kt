package com.matteo.stilo.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.annotation.StringRes
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.matteo.stilo.R
import com.matteo.stilo.str

@Serializable
enum class Tool { PEN, ERASER, LASSO, SHAPE, TEXT, LASER, HAND, TAPE }

@Serializable
enum class EraserMode(@StringRes private val res: Int) {
    STROKE(R.string.eraser_stroke), PRECISE(R.string.eraser_precise);

    val label: String get() = str(res)
}

@Serializable
enum class ShapeKind(@StringRes private val res: Int) {
    LINE(R.string.shape_line), ARROW(R.string.shape_arrow), RECT(R.string.shape_rect),
    ELLIPSE(R.string.shape_ellipse), TRIANGLE(R.string.shape_triangle);

    val label: String get() = str(res)
}

@Serializable
enum class PenButtonAction(@StringRes private val res: Int) {
    ERASE(R.string.button_erase),
    LASSO(R.string.button_lasso),
    TOGGLE(R.string.button_toggle),
    UNDO(R.string.button_undo),
    NONE(R.string.button_none);

    val label: String get() = str(res)
}

@Serializable
enum class ThemeMode(@StringRes private val res: Int) {
    SYSTEM(R.string.theme_system), LIGHT(R.string.theme_light), DARK(R.string.theme_dark);

    val label: String get() = str(res)
}

@Serializable
data class PenPreset(
    val colors: List<Int>,
    val widths: List<Float>,
    val colorIndex: Int = 0,
    val widthIndex: Int = 1,
    val sensitivity: Int = 5,
    val smoothing: Int = 3,
) {
    val color: Int get() = colors[colorIndex.coerceIn(colors.indices)]
    val width: Float get() = widths[widthIndex.coerceIn(widths.indices)]
}

private fun rgb(v: Long) = (0xFF000000 or v).toInt()

private val writing = listOf(rgb(0x171B2B), rgb(0x2743C9), rgb(0xC4314B), rgb(0x1E7F5C), rgb(0x7A3FB0))

@Serializable
data class Settings(
    val tool: Tool = Tool.PEN,
    val pen: PenKind = PenKind.FOUNTAIN,
    val fountain: PenPreset = PenPreset(writing, listOf(1.2f, 1.9f, 3.2f), colorIndex = 1, sensitivity = 6),
    val ball: PenPreset = PenPreset(writing, listOf(0.9f, 1.4f, 2.2f), sensitivity = 3),
    val brush: PenPreset = PenPreset(writing, listOf(3f, 6f, 11f), sensitivity = 8),
    val pencil: PenPreset = PenPreset(
        listOf(rgb(0x3A3D48), rgb(0x6A4A3A), rgb(0x2F5BA8), rgb(0xB23A48), rgb(0x3D7A57)),
        listOf(1.2f, 2.2f, 5f),
        sensitivity = 6,
    ),
    val highlighter: PenPreset = PenPreset(
        listOf(rgb(0xFFE14A), rgb(0x8BE28B), rgb(0x7FD3FF), rgb(0xFFA6C9), rgb(0xFFBE6B)),
        listOf(9f, 14f, 20f),
        sensitivity = 0,
    ),
    val straightHighlighter: Boolean = false,
    val snapHighlighter: Boolean = true,
    val eraserMode: EraserMode = EraserMode.STROKE,
    val eraserSize: Int = 1,
    val eraserHighlighterOnly: Boolean = false,
    val eraserReturns: Boolean = false,
    val pressureErase: Boolean = true,
    /** Pressione (in %) oltre la quale la penna cancella. */
    val pressureEraseLevel: Int = 85,
    val shape: ShapeKind = ShapeKind.LINE,
    val shapeStyle: LineStyle = LineStyle.SOLID,
    val shapeFill: ShapeFill = ShapeFill.NONE,
    val tapeColor: Int = 0,
    val tapeSize: Int = 1,
    /** Il nastro copre un riquadro invece di una striscia. */
    val tapeBox: Boolean = false,
    val textSize: Float = 16f,
    val textColor: Int = rgb(0x171B2B),
    val textBold: Boolean = false,
    val fingerDraws: Boolean = false,
    val palmGuard: Boolean = true,
    val fingerTapUndo: Boolean = true,
    val holdToShape: Boolean = true,
    val scribbleErase: Boolean = true,
    /** Il righello è già stato spiegato. */
    val rulerKnown: Boolean = false,
    val primaryButton: PenButtonAction = PenButtonAction.ERASE,
    val secondaryButton: PenButtonAction = PenButtonAction.UNDO,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Material You: i colori dell'interfaccia vengono dallo sfondo del dispositivo. */
    val wallpaperColors: Boolean = true,
    val sortByName: Boolean = false,
    /** Ordina per ultima modifica invece che per data di creazione. */
    val sortByChange: Boolean = false,
    /** Si è già scritto con una penna, o si è già proposto di scrivere con il dito. */
    val fingerOffered: Boolean = false,
    /** I gesti sono già stati presentati. */
    val tipsSeen: Boolean = false,
    val autoUpdates: Boolean = true,
    /** Impara la scrittura dalle note, per poter scrivere il testo incollato con la stessa mano. */
    val learnHand: Boolean = false,
    /** Se il riconoscitore può leggere la scrittura per cercarla e convertirla; null = l'utente non ha ancora scelto. */
    val readInk: Boolean? = null,
    val lastTemplate: PaperTemplate = PaperTemplate.LINES,
    val lastTone: PaperTone = PaperTone.WHITE,
    val lastFormat: PageFormat = PageFormat.A4,
) {
    fun preset(kind: PenKind): PenPreset = when (kind) {
        PenKind.FOUNTAIN -> fountain
        PenKind.BALL -> ball
        PenKind.BRUSH -> brush
        PenKind.PENCIL -> pencil
        PenKind.HIGHLIGHTER -> highlighter
    }

    fun withPreset(kind: PenKind, p: PenPreset): Settings = when (kind) {
        PenKind.FOUNTAIN -> copy(fountain = p)
        PenKind.BALL -> copy(ball = p)
        PenKind.BRUSH -> copy(brush = p)
        PenKind.PENCIL -> copy(pencil = p)
        PenKind.HIGHLIGHTER -> copy(highlighter = p)
    }

    /** Chi fa imparare la scrittura ha già accettato il riconoscitore, a meno che non l'abbia escluso qui. */
    val canRead: Boolean get() = readInk ?: learnHand

    val eraserRadius: Float get() = floatArrayOf(4f, 9f, 18f)[eraserSize.coerceIn(0, 2)]
}

/** Colori e altezze (in punti) del nastro. */
val TapeColors = listOf(rgb(0xF2C14E), rgb(0x8CC9A1), rgb(0x86B7E3), rgb(0xE79AB1), rgb(0xB4A2DB))
val TapeSizes = listOf(14f, 22f, 34f)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("stilo", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    var value by mutableStateOf(
        prefs.getString("settings", null)
            ?.let { runCatching { json.decodeFromString(Settings.serializer(), it) }.getOrNull() } ?: Settings(),
    )
        private set

    fun update(change: (Settings) -> Settings) {
        val next = change(value)
        if (next == value) return
        value = next
        prefs.edit().putString("settings", json.encodeToString(Settings.serializer(), next)).apply()
    }
}
