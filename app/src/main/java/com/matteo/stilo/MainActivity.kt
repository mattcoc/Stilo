package com.matteo.stilo

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import com.matteo.stilo.editor.EditorHost
import com.matteo.stilo.ui.BusyOverlay
import com.matteo.stilo.ui.EditorScreen
import com.matteo.stilo.ui.LibraryScreen
import com.matteo.stilo.ui.LocalExtras
import com.matteo.stilo.ui.HandTrainScreen
import com.matteo.stilo.ui.PenProbeScreen
import com.matteo.stilo.ui.SettingsDialog
import com.matteo.stilo.ui.StiloTheme

class MainActivity : ComponentActivity() {
    private val app get() = application as StiloApp

    private var openId by mutableStateOf<String?>(null)
    private var pendingPdf by mutableStateOf<Uri?>(null)
    private var settingsOpen by mutableStateOf(false)
    private var probeOpen by mutableStateOf(false)
    private var handOpen by mutableStateOf(false)
    private var host: EditorHost? = null

    /** Quaderni aperti come schede, nell'ordine in cui sono stati aperti. */
    private val tabs = mutableStateListOf<String>()
    private val prefs by lazy { getSharedPreferences("stilo", MODE_PRIVATE) }

    private fun open(id: String?) {
        openId = id
        if (id != null && id !in tabs) {
            tabs.add(id)
            if (tabs.size > MAX_TABS) tabs.removeAt(0)
            saveTabs()
        }
    }

    private fun closeTab(id: String) {
        val i = tabs.indexOf(id)
        if (i < 0) return
        tabs.removeAt(i)
        saveTabs()
        if (openId == id) openId = tabs.getOrNull(i.coerceAtMost(tabs.size - 1))
    }

    private fun saveTabs() = prefs.edit().putString(TABS, tabs.joinToString(",")).apply()

    /** Attivo nella schermata "Prova la penna": riceve i tasti così come arrivano. */
    private var keyProbe: ((KeyEvent) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        tabs.addAll(prefs.getString(TABS, "").orEmpty().split(',').filter { it.isNotBlank() })
        openId = savedInstanceState?.getString(OPEN)
        if (savedInstanceState == null) readIntent(intent)

        setContent {
            StiloTheme(app.settings.value.theme) {
                val dark = LocalExtras.current.dark
                LaunchedEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    enableEdgeToEdge(style, style)
                }
                val library by app.repo.library.collectAsState()
                val confirm by app.updater.confirm.collectAsState()
                LaunchedEffect(confirm) {
                    // La conferma di Android per installare l'aggiornamento scaricato.
                    val intent = confirm ?: return@LaunchedEffect
                    runCatching { startActivity(intent) }
                    app.updater.confirmShown()
                }

                LaunchedEffect(pendingPdf, library.ready) {
                    val uri = pendingPdf ?: return@LaunchedEffect
                    if (!library.ready) return@LaunchedEffect
                    runCatching { app.repo.importPdf(uri, null) }
                        .onSuccess { open(it.id) }
                        .onFailure { toast(str(R.string.pdf_open_failed)) }
                    pendingPdf = null
                }

                LaunchedEffect(library.notebooks, library.ready) {
                    if (!library.ready) return@LaunchedEffect
                    val alive = library.notebooks.filter { it.trashedAt == null }.mapTo(HashSet()) { it.id }
                    if (tabs.removeAll { it !in alive }) saveTabs()
                }

                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (library.ready) {
                        val current = openId?.takeIf { id -> library.notebooks.any { it.id == id } }
                        AnimatedContent(
                            current, label = "screen",
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
                        ) { id ->
                            if (id == null) {
                                LibraryScreen(app, library, onOpen = { open(it) }, onSettings = { settingsOpen = true })
                            } else {
                                val titles = library.notebooks.associate { it.id to it.title }
                                EditorScreen(
                                    app, id,
                                    tabs = tabs.mapNotNull { t -> titles[t]?.let { t to it } },
                                    onTab = { open(it) },
                                    onCloseTab = { closeTab(it) },
                                    onHost = { new, old -> if (new != null || host === old) host = new },
                                    onSettings = { settingsOpen = true },
                                    onTeach = { handOpen = true },
                                    onClose = { openId = null },
                                )
                            }
                        }
                    }
                    if (settingsOpen) {
                        SettingsDialog(
                            app, inEditor = openId != null, onDismiss = { settingsOpen = false },
                            onProbe = { settingsOpen = false; probeOpen = true },
                            onTeach = { settingsOpen = false; handOpen = true },
                        )
                    }
                    if (probeOpen) PenProbeScreen(app.settings, { keyProbe = it }) { probeOpen = false }
                    LaunchedEffect(probeOpen) { if (!probeOpen) host?.reclaimFocus() }
                    if (handOpen) HandTrainScreen(app) { handOpen = false }
                    LaunchedEffect(handOpen) { if (!handOpen) host?.reclaimFocus() }
                    if (pendingPdf != null) BusyOverlay(str(R.string.importing_pdf))
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        app.updater.onResume()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun readIntent(intent: Intent?) {
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (uri != null) pendingPdf = uri
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(OPEN, openId)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val probe = keyProbe
        if (probe != null) {
            probe(event)
            if (EditorHost.penButtonOf(event) != null) return true
        } else if (host?.handleKey(event) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private companion object {
        const val OPEN = "open"
        const val TABS = "tabs"
        const val MAX_TABS = 8
    }
}
