package com.matteo.stilo.data

import kotlinx.serialization.Serializable

/** Punti tipografici per millimetro: tutte le pagine sono misurate in punti (1/72"). */
const val MM = 72f / 25.4f

@Serializable
enum class PaperTemplate(val label: String) {
    BLANK("Bianco"),
    LINES("Righe"),
    GRID5("Quadretti 5 mm"),
    GRID4("Quadretti 4 mm"),
    DOTS("Puntinato"),
    CORNELL("Cornell"),
    MUSIC("Pentagramma"),
    WEEK("Settimana"),
}

@Serializable
enum class PaperTone(val label: String, val paper: Int, val line: Int, val accent: Int, val dark: Boolean) {
    WHITE("Bianca", 0xFFFFFFFF.toInt(), 0xFFC5D0EA.toInt(), 0xFFF0A3A3.toInt(), false),
    IVORY("Avorio", 0xFFFCF6E6.toInt(), 0xFFDCCFB0.toInt(), 0xFFE5A593.toInt(), false),
    NIGHT("Notte", 0xFF1B1E29.toInt(), 0xFF363C50.toInt(), 0xFF6B4450.toInt(), true),
}

@Serializable
enum class PageFormat(val label: String, val w: Float, val h: Float) {
    A4("A4 verticale", 595f, 842f),
    A4_LAND("A4 orizzontale", 842f, 595f),
    SCREEN("Schermo 16:10", 842f, 526f),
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
