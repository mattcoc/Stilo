package com.matteo.stilo.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import com.matteo.stilo.R
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.str

/** Un livello del disegno: senza [color] prende il colore dell'inchiostro, con [line] è solo un contorno. */
private class Layer(val path: Path, val color: Color?, val alpha: Float, val line: Float?)

private val pathTag = Regex("<path ([^>]*)/>")
private val attribute = Regex("([\\w-]+)=\"([^\"]*)\"")

/** Legge un SVG esportato da Figma con i nomi dei livelli: quelli che iniziano con "ink" cambiano colore. */
private fun layers(svg: String) = pathTag.findAll(svg).map { tag ->
    val a = attribute.findAll(tag.groupValues[1]).associate { it.groupValues[1] to it.groupValues[2] }
    Layer(
        PathParser().parsePathString(a.getValue("d")).toPath(),
        if (a["id"].orEmpty().startsWith("ink ")) null else Color((a["stroke"] ?: a.getValue("fill")).toColorInt()),
        (a["stroke-opacity"] ?: a["fill-opacity"])?.toFloat() ?: 1f,
        a["stroke-width"]?.toFloat(),
    )
}.toList()

/** Larghezza della parte che spunta dal foglio: con questa lo spazio tra le penne è sempre uguale. */
private fun List<Layer>.width(): Float {
    val seen = Path().apply { addRect(Rect(0f, 0f, 40f, 33f)) }
    val bounds = filter { it.line == null }.map { Path.combine(PathOperation.Intersect, it.path, seen).getBounds() }.filter { !it.isEmpty }
    return bounds.maxOf { it.right } - bounds.minOf { it.left }
}

private val PenKind?.art
    get() = when (this) {
        PenKind.FOUNTAIN -> R.raw.pen_fountain
        PenKind.BALL -> R.raw.pen_ball
        PenKind.BRUSH -> R.raw.pen_brush
        PenKind.PENCIL -> R.raw.pen_pencil
        PenKind.HIGHLIGHTER -> R.raw.pen_highlighter
        null -> R.raw.pen_eraser
    }

/** Una penna che spunta dal bordo del foglio: [kind] nullo è la gomma. */
@Composable
fun TrayPen(kind: PenKind?, ink: Color, selected: Boolean, height: Dp, onClick: () -> Unit) {
    val reach by animateDpAsState(
        if (selected) height - 3.dp else height - 15.dp,
        spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow), label = "pen",
    )
    val name = kind?.label ?: str(R.string.eraser)
    val resources = LocalContext.current.resources
    val art = remember(kind) { layers(resources.openRawResource(kind.art).bufferedReader().use { it.readText() }) }
    val body = remember(art) { art.width() }
    Box(
        Modifier
            .width(body.dp + 32.dp)
            .height(height)
            .clipToBounds()
            .selectable(
                selected = selected, role = Role.RadioButton, onClick = onClick,
                interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false, radius = 22.dp),
            )
            .semantics { contentDescription = name },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val top = size.height - reach.toPx()
            val zoom = density
            val left = (size.width - 40.dp.toPx()) / 2
            withTransform({ translate(left, top); scale(zoom, zoom, Offset.Zero) }) {
                for (l in art) drawPath(l.path, l.color ?: ink, l.alpha, l.line?.let { Stroke(it, join = StrokeJoin.Round) } ?: Fill)
            }
        }
    }
}
