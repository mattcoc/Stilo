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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Una penna appesa alla barra degli strumenti: [kind] nullo è la gomma. */
@Composable
fun HangingPen(kind: PenKind?, ink: Color, selected: Boolean, height: Dp, onClick: () -> Unit) {
    val tip by animateDpAsState(
        if (selected) height - 5.dp else height - 21.dp,
        spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow), label = "pen",
    )
    val name = kind?.label ?: str(R.string.eraser)
    Box(
        Modifier
            .width(46.dp)
            .height(height)
            .clipToBounds()
            .selectable(
                selected = selected, role = Role.RadioButton, onClick = onClick,
                interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false, radius = 26.dp),
            )
            .semantics { contentDescription = name },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width / 2
            val t = tip.toPx()
            when (kind) {
                PenKind.FOUNTAIN -> fountain(x, t, ink)
                PenKind.BALL -> ball(x, t, ink)
                PenKind.BRUSH -> brush(x, t, ink)
                PenKind.PENCIL -> pencil(x, t, ink)
                PenKind.HIGHLIGHTER -> highlighter(x, t, ink)
                null -> eraser(x, t)
            }
        }
    }
}

private val metal = listOf(Color(0xFF99A2B5), Color(0xFFF1F4F9), Color(0xFFB9C1D0), Color(0xFF8790A4))

private fun DrawScope.u(v: Float) = v.dp.toPx()

private fun shades(c: Color) = listOf(lerp(c, Color.Black, 0.28f), lerp(c, Color.White, 0.28f), c, lerp(c, Color.Black, 0.34f))

/** Cilindro verticale tra [top] e [bottom] con la luce da sinistra. */
private fun DrawScope.tube(x: Float, top: Float, bottom: Float, w: Float, colors: List<Color>, radius: Float = 0f) {
    drawRoundRect(
        Brush.horizontalGradient(colors, x - w / 2, x + w / 2),
        Offset(x - w / 2, top), Size(w, bottom - top), CornerRadius(radius),
    )
}

private fun DrawScope.cone(x: Float, top: Float, bottom: Float, wTop: Float, wBottom: Float, colors: List<Color>) {
    val p = Path().apply {
        moveTo(x - wTop / 2, top)
        lineTo(x + wTop / 2, top)
        lineTo(x + wBottom / 2, bottom)
        lineTo(x - wBottom / 2, bottom)
        close()
    }
    drawPath(p, Brush.horizontalGradient(colors, x - wTop / 2, x + wTop / 2))
}

private fun DrawScope.fountain(x: Float, t: Float, ink: Color) {
    val navy = Color(0xFF2E4180)
    tube(x, -u(40f), t - u(33f), u(18f), shades(navy))
    tube(x, t - u(35f), t - u(32f), u(18.5f), shades(Color(0xFFE2B64C)))
    cone(x, t - u(32f), t - u(18f), u(14f), u(11.5f), shades(Color(0xFF262B3B)))
    val nib = Path().apply {
        moveTo(x - u(5f), t - u(18f))
        lineTo(x + u(5f), t - u(18f))
        cubicTo(x + u(6.5f), t - u(12f), x + u(2.5f), t - u(6f), x, t)
        cubicTo(x - u(2.5f), t - u(6f), x - u(6.5f), t - u(12f), x - u(5f), t - u(18f))
        close()
    }
    drawPath(nib, Brush.horizontalGradient(metal, x - u(6f), x + u(6f)))
    val wet = Path().apply {
        moveTo(x - u(3.1f), t - u(7f))
        quadraticTo(x, t - u(9.5f), x + u(3.1f), t - u(7f))
        lineTo(x, t)
        close()
    }
    drawPath(wet, ink)
    drawLine(Color(0xFF3A4256), Offset(x, t - u(13f)), Offset(x, t - u(7f)), u(0.9f), StrokeCap.Round)
    drawCircle(Color(0xFF3A4256), u(1.2f), Offset(x, t - u(13f)))
}

private fun DrawScope.ball(x: Float, t: Float, ink: Color) {
    tube(x, -u(40f), t - u(17f), u(15f), shades(ink))
    tube(x, t - u(30f), t - u(28.5f), u(15f), shades(Color(0xFFE9ECF3)))
    tube(x, t - u(26.5f), t - u(25f), u(15f), shades(Color(0xFFE9ECF3)))
    cone(x, t - u(17f), t - u(4f), u(13.5f), u(3.4f), metal)
    tube(x, t - u(4f), t - u(1f), u(2.4f), metal)
    drawCircle(ink, u(1.6f), Offset(x, t - u(1.4f)))
}

private fun DrawScope.brush(x: Float, t: Float, ink: Color) {
    val lacquer = Color(0xFF8C3A32)
    cone(x, -u(6f), t - u(30f), u(16f), u(10.5f), shades(lacquer))
    tube(x, t - u(31f), t - u(21f), u(11.5f), metal, u(1f))
    drawLine(Color(0x66525B70), Offset(x - u(5.7f), t - u(24f)), Offset(x + u(5.7f), t - u(24f)), u(0.9f))
    val tuft = Path().apply {
        moveTo(x - u(5f), t - u(21f))
        lineTo(x + u(5f), t - u(21f))
        cubicTo(x + u(8f), t - u(13f), x + u(3.5f), t - u(6f), x, t)
        cubicTo(x - u(3.5f), t - u(6f), x - u(8f), t - u(13f), x - u(5f), t - u(21f))
        close()
    }
    drawPath(tuft, Brush.verticalGradient(listOf(Color(0xFFD9C3A0), ink, ink), t - u(21f), t - u(8f)))
}

private fun DrawScope.pencil(x: Float, t: Float, ink: Color) {
    val w = u(16f)
    val top = -u(40f)
    val base = t - u(19f)
    drawRect(Color(0xFFD9971B), Offset(x - w / 2, top), Size(w * 0.3f, base - top))
    drawRect(Color(0xFFFFCB45), Offset(x - w * 0.2f, top), Size(w * 0.42f, base - top))
    drawRect(Color(0xFFE5A524), Offset(x + w * 0.22f, top), Size(w * 0.28f, base - top))
    val wood = Path().apply {
        moveTo(x - w / 2, base)
        quadraticTo(x - w * 0.35f, base + u(3.5f), x - w * 0.2f, base)
        quadraticTo(x, base + u(4.5f), x + w * 0.22f, base)
        quadraticTo(x + w * 0.36f, base + u(3.5f), x + w / 2, base)
        lineTo(x + u(0.8f), t)
        lineTo(x - u(0.8f), t)
        close()
    }
    drawPath(wood, Brush.horizontalGradient(listOf(Color(0xFFD9B384), Color(0xFFF7DFBE), Color(0xFFDDB98C)), x - w / 2, x + w / 2))
    val lead = Path().apply {
        moveTo(x - u(2.8f), t - u(6.5f))
        quadraticTo(x, t - u(4.8f), x + u(2.8f), t - u(6.5f))
        lineTo(x + u(0.6f), t)
        lineTo(x - u(0.6f), t)
        close()
    }
    drawPath(lead, ink)
}

private fun DrawScope.highlighter(x: Float, t: Float, ink: Color) {
    val solid = lerp(ink, Color.Black, 0.06f)
    tube(x, -u(40f), t - u(22f), u(23f), shades(solid))
    tube(x, t - u(38f), t - u(27f), u(23f), shades(Color(0xFFF4F6FA)))
    cone(x, t - u(22f), t - u(12f), u(20f), u(13f), shades(Color(0xFF3B4256)))
    val tipPath = Path().apply {
        moveTo(x - u(5f), t - u(12f))
        lineTo(x + u(5f), t - u(12f))
        lineTo(x + u(5f), t - u(5f))
        lineTo(x - u(5f), t)
        close()
    }
    drawPath(tipPath, lerp(ink, Color.Black, 0.1f))
}

private fun DrawScope.eraser(x: Float, t: Float) {
    val w = u(24f)
    drawRoundRect(
        Brush.horizontalGradient(listOf(Color(0xFFDFA3AE), Color(0xFFF9CBD3), Color(0xFFD995A2)), x - w / 2, x + w / 2),
        Offset(x - w / 2, t - u(30f)), Size(w, u(30f)), CornerRadius(u(6f)),
    )
    tube(x, -u(40f), t - u(14f), u(25f), shades(Color(0xFF3F63C8)))
    tube(x, t - u(22f), t - u(18f), u(25f), shades(Color(0xFFF4F6FA)))
}
