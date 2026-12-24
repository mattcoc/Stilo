package com.matteo.stilo.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Set di icone a tratto, griglia 24 e spessore 1.75, coerente in tutta l'app. */
object StiloIcons {
    private fun icon(name: String, vararg paths: String, filled: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (p in paths) addPath(
                pathData = PathParser().parsePathString(p).toNodes(),
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()

    val Back by lazy { icon("back", "M19 12H5", "M12 19l-7-7 7-7") }
    val Undo by lazy { icon("undo", "M9 14L4 9l5-5", "M4 9h10.5a5.5 5.5 0 0 1 0 11H11") }
    val Redo by lazy { icon("redo", "M15 14l5-5-5-5", "M20 9H9.5a5.5 5.5 0 0 0 0 11H13") }
    val Pages by lazy { icon("pages", "M4 4h6v7H4z", "M4 15h6v5H4z", "M14 4h6v5h-6z", "M14 13h6v7h-6z") }
    val Plus by lazy { icon("plus", "M12 5v14", "M5 12h14") }
    val AddPage by lazy { icon("addpage", "M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z", "M14 3v5h5", "M12 12v5", "M9.5 14.5h5") }
    val Share by lazy { icon("share", "M12 15V3", "M8 7l4-4 4 4", "M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-7") }
    val More by lazy { icon("more", "M4.600 12a.9.9 0 1 0 1.800 0a.9.9 0 1 0-1.800 0", "M11.100 12a.9.9 0 1 0 1.800 0a.9.9 0 1 0-1.800 0", "M17.600 12a.9.9 0 1 0 1.800 0a.9.9 0 1 0-1.800 0") }
    val Search by lazy { icon("search", "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14", "M20 20l-4-4") }
    val Close by lazy { icon("close", "M18 6L6 18", "M6 6l12 12") }
    val Check by lazy { icon("check", "M20 6.5L9.5 17 4 11.5") }
    val SelectAll by lazy { icon("select-all", "M4 8V5.500A1.500 1.500 0 0 1 5.500 4H8", "M16 4h2.500A1.500 1.500 0 0 1 20 5.500V8", "M20 16v2.500a1.500 1.500 0 0 1-1.500 1.500H16", "M8 20H5.500A1.500 1.500 0 0 1 4 18.500V16", "M8.500 12.200l2.500 2.500 4.500-5") }
    val Star by lazy { icon("star", STAR) }
    val StarFilled by lazy { icon("starfilled", STAR, filled = true) }
    val Bookmark by lazy { icon("bookmark", "M7 4h10a1 1 0 0 1 1 1v15l-6-4-6 4V5a1 1 0 0 1 1-1z") }
    val BookmarkFilled by lazy { icon("bookmarkfilled", "M7 4h10a1 1 0 0 1 1 1v15l-6-4-6 4V5a1 1 0 0 1 1-1z", filled = true) }
    val Clock by lazy { icon("clock", "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17", "M12 7.5V12l3 2") }
    val Trash by lazy { icon("trash", "M4 7h16", "M9 7V4.5h6V7", "M6 7l1 13h10l1-13", "M10 11v5", "M14 11v5") }
    val Folder by lazy { icon("folder", "M3.5 6.5a2 2 0 0 1 2-2h4l2 2.5h7a2 2 0 0 1 2 2v8.5a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z") }
    val FolderPlus by lazy { icon("folderplus", "M3.5 6.5a2 2 0 0 1 2-2h4l2 2.5h7a2 2 0 0 1 2 2v8.5a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z", "M12 10.5v5", "M9.5 13h5") }
    val Notebook by lazy { icon("notebook", "M7 3.5h10a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", "M9 3.5v17", "M12.5 8h3.5") }
    val Library by lazy { icon("library", "M4.5 4v16", "M9 4v16", "M13.5 5l5 14.5", "M3 20h18") }
    val Gear by lazy { icon("gear", "M4 7h9", "M17 7h3", "M15 4.8a2.2 2.2 0 1 0 0 4.4a2.2 2.2 0 1 0 0-4.4", "M4 17h3", "M11 17h9", "M9 14.8a2.2 2.2 0 1 0 0 4.4a2.2 2.2 0 1 0 0-4.4") }
    val Lightning by lazy { icon("lightning", "M13 3L5 13.5h6L10.5 21 19 10h-6z") }
    val Import by lazy { icon("import", "M12 3v11", "M7.5 9.5L12 14l4.5-4.5", "M4 15v3a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-3") }
    val PdfFile by lazy { icon("pdf", "M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z", "M14 3v5h5", "M8.5 13h7", "M8.5 16.5h4.5") }
    val Image by lazy { icon("image", "M5.5 4.5h13a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M8.5 8a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3", "M20.5 15l-4.5-4.5-9 9") }
    val Text by lazy { icon("text", "M5 7.5V5h14v2.5", "M12 5v14", "M9 19h6") }
    val Lasso by lazy { icon("lasso", "M6.5 15.5C4.5 14.3 3.5 12.500 3.5 10.500C3.500 6.900 7.300 4 12 4s8.500 2.900 8.500 6.500S16.700 17 12 17c-1 0-2-.1-2.900-.4", "M7.700 14a1.900 1.900 0 1 0 0 3.800a1.900 1.900 0 1 0 0-3.800", "M7.700 17.800c.2 1.200-.4 2.200-1.700 2.700") }
    val Shapes by lazy { icon("shapes", "M8.300 3.500l4.700 8H3.600z", "M14.500 4h6v6h-6z", "M8.300 14a3.400 3.400 0 1 0 0 6.800a3.400 3.400 0 1 0 0-6.800", "M14.500 20l6-6") }
    val Laser by lazy { icon("laser", "M4 20l8.500-8.500", "M16 4v3", "M16 13v3", "M10 10h.01", "M20 10h2", "M12.500 11.500L16 8", "M20.200 5.800l-1.200 1.200") }
    val Hand by lazy { icon("hand", "M8 12.500V6a1.500 1.500 0 0 1 3 0v5", "M11 11V4.500a1.500 1.500 0 0 1 3 0V11", "M14 11V6a1.500 1.500 0 0 1 3 0v8c0 4-2.300 6.500-5.800 6.500c-2.700 0-4-1-5.200-3l-2.300-4a1.500 1.500 0 0 1 2.500-1.600L8 14") }
    val Copy by lazy { icon("copy", "M10 8.500h8a1.500 1.500 0 0 1 1.500 1.500v8.500a1.500 1.500 0 0 1-1.500 1.500h-8a1.500 1.500 0 0 1-1.500-1.500V10A1.500 1.500 0 0 1 10 8.500z", "M15.500 8.500V5.500A1.500 1.500 0 0 0 14 4H6a1.500 1.500 0 0 0-1.500 1.500V14A1.500 1.500 0 0 0 6 15.500h2.500") }
    val Duplicate by lazy { icon("duplicate", "M10 8.500h8a1.500 1.500 0 0 1 1.500 1.500v8.500a1.500 1.500 0 0 1-1.500 1.500h-8a1.500 1.500 0 0 1-1.500-1.500V10A1.500 1.500 0 0 1 10 8.500z", "M15.500 8.500V5.500A1.500 1.500 0 0 0 14 4H6a1.500 1.500 0 0 0-1.500 1.500V14A1.500 1.500 0 0 0 6 15.500h2.500", "M14 11.800v5", "M11.500 14.300h5") }
    val Paste by lazy { icon("paste", "M9 5H7a1.500 1.500 0 0 0-1.500 1.500v12A1.500 1.500 0 0 0 7 20h10a1.500 1.500 0 0 0 1.500-1.500v-12A1.500 1.500 0 0 0 17 5h-2", "M9.500 3.500h5v3h-5z", "M9 12h6", "M9 15.500h4") }
    val Palette by lazy { icon("palette", "M12 3.500a8.500 8.500 0 1 0 0 17c1.200 0 1.800-.8 1.800-1.700c0-1.300-.9-1.600-.9-2.700c0-.9.700-1.600 1.700-1.600h2.200c2.100 0 3.700-1.500 3.700-3.700C20.500 6.600 16.700 3.500 12 3.500z", "M8 11v.01", "M11 7.500v.01", "M15.500 8.500v.01") }
    val Edit by lazy { icon("edit", "M4 20l1-4.500L16.500 4a1.800 1.800 0 0 1 2.500 0l1 1a1.800 1.800 0 0 1 0 2.500L8.500 19z", "M14.500 6l3.500 3.500") }
    val Restore by lazy { icon("restore", "M4 5v5h5", "M4.500 10a8 8 0 1 1-.4 4") }
    val Chevron by lazy { icon("chevron", "M9.5 6l6 6-6 6") }
    val ArrowUp by lazy { icon("up", "M12 19V5", "M6 11l6-6 6 6") }
    val ArrowLeft by lazy { icon("left", "M19 12H5", "M11 6l-6 6 6 6") }
    val ArrowRight by lazy { icon("right", "M5 12h14", "M13 6l6 6-6 6") }
    val NewLine by lazy { icon("newline", "M19 5v6a3 3 0 0 1-3 3H6", "M10 10l-4 4 4 4") }
    val Magnifier by lazy { icon("magnifier", "M4 14h16v6H4z", "M10.500 3.500a3.500 3.500 0 1 0 0 7a3.500 3.500 0 1 0 0-7", "M13 9.500l2.500 2.500") }
    val ArrowDown by lazy { icon("down", "M12 5v14", "M6 13l6 6 6-6") }
    val Expand by lazy { icon("expand", "M9 4H4v5", "M15 4h5v5", "M9 20H4v-5", "M15 20h5v-5") }
    val Paper by lazy { icon("paper", "M6 3.500h12a1.500 1.500 0 0 1 1.500 1.500v14a1.500 1.500 0 0 1-1.500 1.500H6A1.500 1.500 0 0 1 4.500 19V5A1.500 1.500 0 0 1 6 3.500z", "M8 8.500h8", "M8 12h8", "M8 15.500h8") }
    val Line by lazy { icon("line", "M5 19L19 5") }
    val Arrow by lazy { icon("arrow", "M5 19L19 5", "M10 5h9v9") }
    val Rect by lazy { icon("rect", "M4 6h16v12H4z") }
    val Ellipse by lazy { icon("ellipse", "M12 6c5 0 8.500 2.700 8.500 6S17 18 12 18s-8.500-2.700-8.500-6S7 6 12 6z") }
    val Triangle by lazy { icon("triangle", "M12 5l8.500 14h-17z") }
    val Dashes by lazy { icon("dashes", "M4 6.500h16", "M4 12h3.200", "M10.400 12h3.200", "M16.800 12H20", "M4 17.500h.01", "M8 17.500h.01", "M12 17.500h.01", "M16 17.500h.01", "M20 17.500h.01") }
    val Tape by lazy { icon("tape", "M5 4.500h9", "M3.500 8.500h17v7h-17z", "M7.500 15.500l3-7", "M13 15.500l3-7", "M5 19.500h6") }
    val Eye by lazy { icon("eye", "M3 12c2.300-4 5.300-6 9-6s6.700 2 9 6c-2.300 4-5.300 6-9 6s-6.700-2-9-6z", "M12 9.500a2.500 2.500 0 1 0 0 5a2.500 2.500 0 1 0 0-5") }
    val Ruler by lazy { icon("ruler", "M3.500 16L16 3.500l4.500 4.500L8 20.500z", "M7 12.500l1.700 1.700", "M9.800 9.700l2.600 2.600", "M12.600 6.900l1.700 1.700") }
    val ToText by lazy { icon("totext", "M4 8V5.500A1.500 1.500 0 0 1 5.500 4H8", "M16 4h2.500A1.500 1.500 0 0 1 20 5.500V8", "M20 16v2.500a1.500 1.500 0 0 1-1.500 1.500H16", "M8 20H5.500A1.500 1.500 0 0 1 4 18.500V16", "M8.500 9.500V8h7v1.500", "M12 8v8") }
    val Camera by lazy { icon("camera", "M5 7.500h2.500L9 5h6l1.500 2.500H19A1.500 1.500 0 0 1 20.500 9v8.500A1.500 1.500 0 0 1 19 19H5a1.500 1.500 0 0 1-1.500-1.500V9A1.500 1.500 0 0 1 5 7.500z", "M12 9.700a3.300 3.300 0 1 0 0 6.600a3.300 3.300 0 1 0 0-6.600") }
    val Outline by lazy { icon("outline", "M9 6h11", "M9 12h11", "M9 18h7", "M4.500 6h.01", "M4.500 12h.01", "M4.500 18h.01") }
    val Bold by lazy { icon("bold", "M7 5h6a3.500 3.500 0 0 1 0 7H7z", "M7 12h7a3.500 3.500 0 0 1 0 7H7z") }
    val Minus by lazy { icon("minus", "M5 12h14") }
    val Sort by lazy { icon("sort", "M4 7h16", "M4 12h10", "M4 17h5") }
    val Backup by lazy { icon("backup", "M4 5h16v4H4z", "M5.500 9v9.500A1.500 1.500 0 0 0 7 20h10a1.500 1.500 0 0 0 1.500-1.500V9", "M12 12v5", "M9.500 14.800L12 17.300l2.500-2.500") }
    val Eraser by lazy { icon("eraser", "M8.500 19.500l-4-4a1.700 1.700 0 0 1 0-2.400L13 4.600a1.700 1.700 0 0 1 2.400 0l4 4a1.700 1.700 0 0 1 0 2.400L11 19.500z", "M8.700 8.900l6.500 6.500", "M8.500 19.500H20") }
    val Marker by lazy { icon("marker", "M9.500 11.500L16 4.500l4 4-7 6.500z", "M9.500 11.500l-2.700 3 3 3 3.200-2.500", "M7.500 15.200L4 19.500h4.500l1.300-2", "M13.500 19.500H20") }
    val Pen by lazy { icon("pen", "M12 20.500l-4-8 2.500-8h3l2.500 8z", "M12 20.500V13", "M10.500 4.500V3h3v1.500") }

    private const val STAR = "M12 3.800l2.500 5.200 5.700.8-4.100 4 1 5.700L12 16.800l-5.100 2.700 1-5.700-4.100-4 5.700-.8z"
}
