package com.matteo.stilo.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.matteo.stilo.data.ThemeMode

/**
 * Blu inchiostro su una scrivania grigio-azzurra; il giallo evidenziatore è riservato a preferiti e
 * segnalibri.
 */
private val Light = lightColorScheme(
    primary = Color(0xFF2743C9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDFE4FC),
    onPrimaryContainer = Color(0xFF14267E),
    secondaryContainer = Color(0xFFDFE4FC),
    onSecondaryContainer = Color(0xFF14267E),
    background = Color(0xFFE6E9F1),
    onBackground = Color(0xFF171B2B),
    surface = Color(0xFFFBFCFE),
    onSurface = Color(0xFF171B2B),
    surfaceVariant = Color(0xFFEDF0F7),
    onSurfaceVariant = Color(0xFF535B72),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F6FA),
    surfaceContainer = Color(0xFFF0F3F8),
    surfaceContainerHigh = Color(0xFFE9EDF5),
    surfaceContainerHighest = Color(0xFFE2E7F1),
    outline = Color(0xFF9AA2B8),
    outlineVariant = Color(0xFFD5DAE7),
    error = Color(0xFFB92644),
    onError = Color.White,
    inverseSurface = Color(0xFF232838),
    inverseOnSurface = Color(0xFFF1F3FA),
    inversePrimary = Color(0xFFA9B6FF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9DACFF),
    onPrimary = Color(0xFF0E1B63),
    primaryContainer = Color(0xFF2B3878),
    onPrimaryContainer = Color(0xFFDFE4FC),
    secondaryContainer = Color(0xFF2B3878),
    onSecondaryContainer = Color(0xFFDFE4FC),
    background = Color(0xFF0F1117),
    onBackground = Color(0xFFE9ECF5),
    surface = Color(0xFF1A1D27),
    onSurface = Color(0xFFE9ECF5),
    surfaceVariant = Color(0xFF262B39),
    onSurfaceVariant = Color(0xFFA3ABC0),
    surfaceContainerLowest = Color(0xFF12141B),
    surfaceContainerLow = Color(0xFF161922),
    surfaceContainer = Color(0xFF1F2330),
    surfaceContainerHigh = Color(0xFF232735),
    surfaceContainerHighest = Color(0xFF2E3343),
    outline = Color(0xFF6C748B),
    outlineVariant = Color(0xFF333949),
    error = Color(0xFFFF8FA3),
    onError = Color(0xFF5A0A1C),
    inverseSurface = Color(0xFFE9ECF5),
    inverseOnSurface = Color(0xFF1A1D27),
    inversePrimary = Color(0xFF2743C9),
)

@Immutable
class StiloExtras(val marker: Color, val dark: Boolean)

val LocalExtras = staticCompositionLocalOf { StiloExtras(Color(0xFFFFC928), false) }

private val base = Typography()
private val StiloType = base.copy(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

private val StiloShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun StiloTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(LocalExtras provides StiloExtras(if (dark) Color(0xFFFFD24A) else Color(0xFFF2B200), dark)) {
        MaterialTheme(if (dark) Dark else Light, StiloShapes, StiloType, content)
    }
}
