package com.matteo.stilo.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class Tool { PEN, ERASER, LASSO, SHAPE, TEXT, LASER, HAND }

@Serializable
enum class EraserMode(val label: String) { STROKE("Tratto intero"), PRECISE("Preciso") }

@Serializable
enum class ShapeKind(val label: String) {
    LINE("Linea"), ARROW("Freccia"), RECT("Rettangolo"), ELLIPSE("Ellisse"), TRIANGLE("Triangolo")
}

@Serializable
enum class PenButtonAction(val label: String) {
    ERASE("Gomma finché premuto"),
    LASSO("Lazo finché premuto"),
    TOGGLE("Alterna penna e gomma"),
    UNDO("Annulla"),
    NONE("Nessuna azione"),
}

@Serializable
enum class ThemeMode(val label: String) { SYSTEM("Sistema"), LIGHT("Chiaro"), DARK("Scuro") }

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
    val shape: ShapeKind = ShapeKind.LINE,
    val textSize: Float = 16f,
    val textColor: Int = rgb(0x171B2B),
    val textBold: Boolean = false,
    val fingerDraws: Boolean = false,
    val palmGuard: Boolean = true,
    val holdToShape: Boolean = true,
    val primaryButton: PenButtonAction = PenButtonAction.ERASE,
    val secondaryButton: PenButtonAction = PenButtonAction.UNDO,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val sortByName: Boolean = false,
    val autoUpdates: Boolean = true,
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

    val eraserRadius: Float get() = floatArrayOf(4f, 9f, 18f)[eraserSize.coerceIn(0, 2)]
}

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
