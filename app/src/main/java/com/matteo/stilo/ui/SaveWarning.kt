package com.matteo.stilo.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Le ultime modifiche sono ancora solo in memoria: resta in vista finché non si riesce a salvarle. */
@Composable
fun SaveWarning(visible: Boolean, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), Alignment.BottomCenter) {
        AnimatedVisibility(visible, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Surface(Modifier.widthIn(max = 600.dp), MaterialTheme.shapes.large, scheme.errorContainer, shadowElevation = 3.dp) {
                Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(str(R.string.save_failed), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onRetry, colors = ButtonDefaults.textButtonColors(contentColor = scheme.onErrorContainer)) { Text(str(R.string.retry)) }
                }
            }
        }
    }
}
