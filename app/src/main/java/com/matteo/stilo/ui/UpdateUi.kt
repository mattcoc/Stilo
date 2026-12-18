package com.matteo.stilo.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.matteo.stilo.BuildConfig
import com.matteo.stilo.StiloApp
import com.matteo.stilo.data.Updater
import com.matteo.stilo.data.Updater.State

/** Il riquadro in basso nella libreria quando c'è una versione nuova, con l'avanzamento del download. */
@Composable
fun UpdateBanner(updater: Updater, modifier: Modifier = Modifier) {
    val state by updater.state.collectAsState()
    val later by updater.later.collectAsState()
    val context = LocalContext.current
    val shown = when (val s = state) {
        is State.Available -> s.release.version != later
        is State.Downloading, is State.NeedsPermission, is State.Installing -> true
        is State.Failed -> s.release != null
        else -> false
    }
    AnimatedVisibility(
        shown, modifier,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
    ) {
        Surface(
            Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp,
        ) {
            Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 10.dp)) {
                UpdateContent(state, updater, context, banner = true)
            }
        }
    }
}

/** La sezione "Aggiornamenti" delle impostazioni. */
@Composable
fun UpdateSection(app: StiloApp) {
    val updater = app.updater
    if (!updater.enabled) return
    val state by updater.state.collectAsState()
    val settings = app.settings.value
    val context = LocalContext.current
    SwitchRow("Controlla gli aggiornamenti", settings.autoUpdates, "Una volta al giorno cerca una versione nuova di Stilo su GitHub") { on ->
        app.settings.update { it.copy(autoUpdates = on) }
    }
    Column(Modifier.padding(top = 6.dp)) {
        when (state) {
            State.Idle, State.UpToDate, State.Checking, is State.Failed ->
                if (state is State.Failed && (state as State.Failed).release != null) UpdateContent(state, updater, context, banner = false)
                else {
                    val line = when (val s = state) {
                        State.Checking -> "Controllo…"
                        State.UpToDate -> "Stilo è aggiornata: hai la versione più recente."
                        is State.Failed -> s.message
                        else -> null
                    }
                    if (line != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state == State.Checking) CircularProgressIndicator(Modifier.padding(end = 10.dp).size(16.dp), strokeWidth = 2.dp)
                            Text(
                                line, style = MaterialTheme.typography.bodyMedium,
                                color = if (state is State.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    TextButton(updater::check, enabled = state != State.Checking) { Text("Cerca aggiornamenti") }
                }
            else -> UpdateContent(state, updater, context, banner = false)
        }
    }
}

@Composable
private fun UpdateContent(state: State, updater: Updater, context: Context, banner: Boolean) {
    val title: String
    val detail: String?
    when (state) {
        is State.Available -> {
            title = "È disponibile ${state.release.title}"
            detail = "Hai la ${BuildConfig.VERSION_NAME}. Le tue note restano dove sono."
        }
        is State.Downloading -> {
            title = "Scarico ${state.release.title}…"
            detail = null
        }
        is State.NeedsPermission -> {
            title = "Consenti a Stilo di installare l'aggiornamento"
            detail = "Android lo chiede la prima volta: attiva “Consenti da questa fonte” e torna qui."
        }
        is State.Installing -> {
            title = "Installo ${state.release.title}…"
            detail = "Stilo si chiuderà e si riaprirà aggiornata."
        }
        is State.Failed -> {
            title = "Aggiornamento non riuscito"
            detail = state.message
        }
        else -> return
    }
    Text(title, style = if (banner) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
    if (detail != null) {
        Text(
            detail, Modifier.padding(top = 2.dp, end = 8.dp), style = MaterialTheme.typography.bodyMedium,
            color = if (state is State.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    when (state) {
        is State.Downloading -> LinearProgressIndicator(
            { state.progress }, Modifier.fillMaxWidth().padding(top = 12.dp, end = 8.dp, bottom = 10.dp),
        )
        is State.Installing -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp, end = 8.dp, bottom = 10.dp))
        else -> Row(
            Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (state) {
                is State.Available -> {
                    if (banner) TextButton({ updater.hideBanner(state.release.version) }) { Text("Più tardi") }
                    Button(updater::update) { Text("Aggiorna") }
                }
                is State.NeedsPermission -> Button({ openInstallSettings(context) }) { Text("Consenti") }
                is State.Failed -> {
                    TextButton(updater::dismissFailure) { Text("Chiudi") }
                    Button(updater::update) { Text("Riprova") }
                }
                else -> {}
            }
        }
    }
}

private fun openInstallSettings(context: Context) {
    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    }
}
