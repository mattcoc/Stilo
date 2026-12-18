package com.matteo.stilo.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.matteo.stilo.data.Cover
import com.matteo.stilo.data.CoverPattern
import com.matteo.stilo.data.PageMeta
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Tele da copertina. L'indice è salvato nei quaderni: aggiungere solo in coda. */
val Cloths = listOf(
    R.string.cloth_ink to Color(0xFF2C47B8),
    R.string.cloth_teal to Color(0xFF1F7A74),
    R.string.cloth_forest to Color(0xFF2F6B4A),
    R.string.cloth_ochre to Color(0xFFCB8C1C),
    R.string.cloth_terracotta to Color(0xFFC1553B),
    R.string.cloth_slate to Color(0xFF3F4A60),
    R.string.cloth_bordeaux to Color(0xFF8C2F45),
    R.string.cloth_plum to Color(0xFF6C4590),
    R.string.cloth_rose to Color(0xFFD58CA0),
    R.string.cloth_sand to Color(0xFFC9B68F),
)

fun cloth(index: Int) = Cloths[index.mod(Cloths.size)].second

const val COVER_RATIO = 0.76f
private val CoverShape = RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp, topEnd = 13.dp, bottomEnd = 13.dp)

/**
 * Quaderno visto da sopra: dorso, tela, motivo ed etichetta. Con [CoverPattern.PREVIEW] la copertina è
 * la prima pagina, utile per PDF e note rapide.
 */
@Composable
fun NotebookCover(
    cover: Cover, title: String, thumb: ImageBitmap?, firstPage: PageMeta?, modifier: Modifier = Modifier, elevation: Dp = 5.dp,
) {
    val color = cloth(cover.color)
    BoxWithConstraints(modifier.aspectRatio(COVER_RATIO).shadow(elevation, CoverShape).clip(CoverShape).background(color)) {
        val w = maxWidth
        if (cover.pattern == CoverPattern.PREVIEW) {
            val paper = Color(firstPage?.tone?.paper ?: 0xFFFFFFFF.toInt())
            Box(Modifier.fillMaxSize().padding(start = w * 0.075f).background(paper)) {
                // L'anteprima compare in dissolvenza sopra la carta, appena è pronta.
                Crossfade(thumb, Modifier.fillMaxSize(), tween(220), label = "anteprima") { image ->
                    if (image != null) {
                        Image(image, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
                    } else if (firstPage != null) {
                        PaperPreview(firstPage.template, firstPage.tone, firstPage.width, firstPage.height)
                    }
                }
            }
            Canvas(Modifier.fillMaxSize()) { spine(0.075f) }
            return@BoxWithConstraints
        }
        Canvas(Modifier.fillMaxSize()) {
            pattern(cover.pattern, color)
            spine(0.1f)
        }
        val label = Color(0xFFFDFBF5)
        val textSize = with(LocalDensity.current) { (w * 0.088f).toSp() }
        Box(
            Modifier.offset(x = w * 0.19f, y = w * 0.24f).width(w * 0.7f).clip(RoundedCornerShape(3.dp)).background(label)
                .border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(3.dp)).padding(3.dp)
                .border(0.8.dp, color.copy(alpha = 0.45f), RoundedCornerShape(2.dp))
                .padding(horizontal = w * 0.035f, vertical = w * 0.05f),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                title, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = Color(0xFF1C2033),
                style = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, fontSize = textSize, lineHeight = textSize * 1.22f),
            )
        }
    }
}

private fun DrawScope.spine(fraction: Float) {
    val w = size.width * fraction
    drawRect(Color.Black.copy(alpha = 0.2f), Offset.Zero, Size(w, size.height))
    // Piega accanto al dorso: un filo d'ombra e uno di luce.
    drawRect(Color.Black.copy(alpha = 0.16f), Offset(w, 0f), Size(size.width * 0.008f, size.height))
    drawRect(Color.White.copy(alpha = 0.16f), Offset(w + size.width * 0.008f, 0f), Size(size.width * 0.008f, size.height))
    drawRect(
        Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), 0f, w),
        Offset.Zero, Size(w, size.height),
    )
}

private fun DrawScope.pattern(p: CoverPattern, color: Color) {
    val w = size.width
    val h = size.height
    val light = lerp(color, Color.White, 0.2f)
    val deep = lerp(color, Color.Black, 0.2f)
    when (p) {
        CoverPattern.PLAIN -> drawRect(
            Brush.linearGradient(listOf(lerp(color, Color.White, 0.07f), color, lerp(color, Color.Black, 0.08f)), Offset.Zero, Offset(w, h)),
        )
        CoverPattern.BAND -> {
            drawRect(deep, Offset(0f, h * 0.72f), Size(w, h * 0.28f))
            drawRect(light, Offset(0f, h * 0.7f), Size(w, h * 0.02f))
        }
        CoverPattern.STRIPES -> {
            val step = w / 9
            var x = w * 0.1f + step / 2
            while (x < w) {
                drawRect(light.copy(alpha = 0.55f), Offset(x, 0f), Size(step / 2, h))
                x += step
            }
        }
        CoverPattern.GRID -> {
            val step = w / 11
            val line = light.copy(alpha = 0.6f)
            var x = w * 0.1f + step
            while (x < w) {
                drawLine(line, Offset(x, 0f), Offset(x, h), w * 0.006f)
                x += step
            }
            var y = step * 0.6f
            while (y < h) {
                drawLine(line, Offset(w * 0.1f, y), Offset(w, y), w * 0.006f)
                y += step
            }
        }
        CoverPattern.DOTS -> {
            val step = w / 8
            var row = 0
            var y = step * 0.6f
            while (y < h) {
                var x = w * 0.1f + step * if (row % 2 == 0) 0.6f else 1.1f
                while (x < w) {
                    drawCircle(light.copy(alpha = 0.8f), w * 0.017f, Offset(x, y))
                    x += step
                }
                y += step * 0.72f
                row++
            }
        }
        CoverPattern.PREVIEW -> Unit
    }
}

val CoverPattern.label: String
    get() = when (this) {
        CoverPattern.PLAIN -> str(R.string.pattern_solid)
        CoverPattern.BAND -> str(R.string.pattern_band)
        CoverPattern.STRIPES -> str(R.string.pattern_lines)
        CoverPattern.GRID -> str(R.string.pattern_grid)
        CoverPattern.DOTS -> str(R.string.pattern_dots)
        CoverPattern.PREVIEW -> str(R.string.pattern_preview)
    }

/** Striscia colorata usata per le cartelle nella barra laterale. */
@Composable
fun ClothDot(index: Int, modifier: Modifier = Modifier) {
    Box(modifier.width(5.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(cloth(index)))
}
