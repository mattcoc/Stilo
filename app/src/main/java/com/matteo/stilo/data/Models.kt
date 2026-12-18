package com.matteo.stilo.data

import androidx.annotation.StringRes
import kotlinx.serialization.Serializable
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Punti tipografici per millimetro: tutte le pagine sono misurate in punti (1/72"). */
const val MM = 72f / 25.4f

@Serializable
enum class PaperTemplate(@StringRes private val res: Int) {
    BLANK(R.string.paper_blank),
    LINES(R.string.paper_lines),
    GRID5(R.string.paper_grid5),
    GRID4(R.string.paper_grid4),
    DOTS(R.string.paper_dots),
    CORNELL(R.string.paper_cornell),
    MUSIC(R.string.paper_music),
    WEEK(R.string.paper_week);

    val label: String get() = str(res)
}

@Serializable
enum class PaperTone(@StringRes private val res: Int, val paper: Int, val line: Int, val accent: Int, val dark: Boolean) {
    WHITE(R.string.tone_white, 0xFFFFFFFF.toInt(), 0xFFC5D0EA.toInt(), 0xFFF0A3A3.toInt(), false),
    IVORY(R.string.tone_ivory, 0xFFFCF6E6.toInt(), 0xFFDCCFB0.toInt(), 0xFFE5A593.toInt(), false),
    NIGHT(R.string.tone_night, 0xFF1B1E29.toInt(), 0xFF363C50.toInt(), 0xFF6B4450.toInt(), true);

    val label: String get() = str(res)
}

@Serializable
enum class PageFormat(@StringRes private val res: Int, val w: Float, val h: Float) {
    A4(R.string.format_a4, 595f, 842f),
    A4_LAND(R.string.format_a4_land, 842f, 595f),
    SCREEN(R.string.format_screen, 842f, 526f);

    val label: String get() = str(res)
}

@Serializable
enum class CoverPattern { PLAIN, BAND, STRIPES, GRID, DOTS, PREVIEW }

@Serializable
data class Cover(val color: Int = 0, val pattern: CoverPattern = CoverPattern.PLAIN)

@Serializable
data class PageMeta(
    val id: String,
    val width: Float,
    val height: Float,
    val template: PaperTemplate = PaperTemplate.LINES,
    val tone: PaperTone = PaperTone.WHITE,
    val pdfAsset: String? = null,
    val pdfIndex: Int = -1,
    val bookmarked: Boolean = false,
)

@Serializable
data class NotebookMeta(
    val id: String,
    val title: String,
    val folderId: String? = null,
    val cover: Cover = Cover(),
    val created: Long = 0,
    val modified: Long = 0,
    val favorite: Boolean = false,
    val trashedAt: Long? = null,
    val lastPage: Int = 0,
    val pages: List<PageMeta> = emptyList(),
)

/** Una cartella; [parentId] è la cartella che la contiene, null se sta in cima. */
@Serializable
data class Folder(val id: String, val name: String, val color: Int = 0, val parentId: String? = null)
