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
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import com.matteo.stilo.ui.PenProbeScreen
import com.matteo.stilo.ui.SettingsDialog
import com.matteo.stilo.ui.StiloTheme
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.matteo.stilo.ui.SaveWarning
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

class MainActivity : ComponentActivity() {
    private val app get() = application as StiloApp

    private var openId by mutableStateOf<String?>(null)
    private var pendingPdfs by mutableStateOf<List<Uri>>(emptyList())
    private var settingsOpen by mutableStateOf(false)
    private var tipsOpen by mutableStateOf(false)
    private var wantsNote by mutableStateOf(false)
    /** Pagina e parola da mostrare aprendo un quaderno trovato dalla libreria. */
    private var find by mutableStateOf<Pair<Int, String>?>(null)
    private var probeOpen by mutableStateOf(false)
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
        addShortcuts()

        setContent {
            StiloTheme(app.settings.value.theme, app.settings.value.wallpaperColors) {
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

                LaunchedEffect(pendingPdfs, library.ready) {
                    val uris = pendingPdfs
                    if (uris.isEmpty() || !library.ready) return@LaunchedEffect
                    val (made, message) = app.repo.importPdfs(uris, null)
                    if (uris.size > 1) openId = null else made.forEach { open(it.id) }
                    if (message != null) toast(message)
                    pendingPdfs = emptyList()
                }

                LaunchedEffect(wantsNote, library.ready) {
                    if (!wantsNote || !library.ready) return@LaunchedEffect
                    wantsNote = false
                    open(app.quickNote())
                }

                LaunchedEffect(library.notebooks, library.ready) {
                    if (!library.ready) return@LaunchedEffect
                    val alive = library.notebooks.filter { it.trashedAt == null }.mapTo(HashSet()) { it.id }
                    if (tabs.removeAll { it !in alive }) saveTabs()
                }

                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (library.ready) {
                        val current = openId?.takeIf { id -> library.notebooks.any { it.id == id } }
                        val screens = rememberSaveableStateHolder()
                        AnimatedContent(
                            current, label = "screen",
                            transitionSpec = {
                                // Si muove solo la libreria: il foglio deve essere subito pronto per la penna.
                                when {
                                    initialState == null -> fadeIn(tween(200)) togetherWith fadeOut(tween(160)) + scaleOut(tween(260), 1.07f)
                                    targetState == null -> fadeIn(tween(220)) + scaleIn(tween(280), 1.07f) togetherWith fadeOut(tween(140))
                                    else -> fadeIn(tween(200)) togetherWith fadeOut(tween(140))
                                }
                            },
                        ) { id ->
                            if (id == null) {
                                // Chiuso un quaderno si torna alla cartella, al punto e alla ricerca di prima.
                                screens.SaveableStateProvider("library") {
                                    LibraryScreen(
                                        app, library, onOpen = { open(it) },
                                        onFind = { book, page, text ->
                                            find = page to text
                                            open(book)
                                        },
                                        onSettings = { settingsOpen = true },
                                    )
                                }
                            } else {
                                val titles = library.notebooks.associate { it.id to it.title }
                                EditorScreen(
                                    app, id,
                                    tabs = tabs.mapNotNull { t -> titles[t]?.let { t to it } },
                                    onTab = { open(it) },
                                    onCloseTab = { closeTab(it) },
                                    onHost = { new, old -> if (new != null || host === old) host = new },
                                    onSettings = { settingsOpen = true },
                                    onTips = {
                                        tipsOpen = true
                                        settingsOpen = true
                                    },
                                    onClose = { openId = null },
                                    find = find,
                                    onFound = { find = null },
                                )
                            }
                        }
                    }
                    if (settingsOpen) {
                        SettingsDialog(
                            app, inEditor = openId != null, tips = tipsOpen,
                            onDismiss = {
                                settingsOpen = false
                                tipsOpen = false
                            },
                            onProbe = { settingsOpen = false; probeOpen = true },
                        )
                    }
                    if (probeOpen) PenProbeScreen(app.settings, { keyProbe = it }) { probeOpen = false }
                    LaunchedEffect(probeOpen) { if (!probeOpen) host?.reclaimFocus() }
                    if (pendingPdfs.isNotEmpty()) BusyOverlay(str(R.string.importing_pdf))
                    val saveFailed by app.repo.saveFailed.collectAsState()
                    SaveWarning(saveFailed) { app.repo.retry() }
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
        // Riaperta dalle app recenti riceve di nuovo la richiesta con cui era nata, già eseguita.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            Intent.ACTION_VIEW -> pendingPdfs = listOfNotNull(intent.data)
            Intent.ACTION_SEND -> pendingPdfs = listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> pendingPdfs = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            QUICK_NOTE -> wantsNote = true
        }
    }

    /** Tenendo premuta l'icona di Stilo si comincia subito una nota rapida. */
    private fun addShortcuts() {
        val note = ShortcutInfoCompat.Builder(this, "note").setShortLabel(str(R.string.quick_note))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_quick_note))
            .setIntent(Intent(this, MainActivity::class.java).setAction(QUICK_NOTE)).build()
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(this, listOf(note)) }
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
        const val QUICK_NOTE = "com.matteo.stilo.QUICK_NOTE"
        const val TABS = "tabs"
        const val MAX_TABS = 8
    }
}
