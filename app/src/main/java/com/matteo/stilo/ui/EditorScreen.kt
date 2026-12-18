package com.matteo.stilo.ui

import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import com.matteo.stilo.editor.SearchHit
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.matteo.stilo.StiloApp
import com.matteo.stilo.data.ImageItem
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.TextItem
import com.matteo.stilo.editor.EditorHost
import com.matteo.stilo.editor.NoteDocument
import com.matteo.stilo.editor.PageState
import com.matteo.stilo.export.Exporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
    app: StiloApp,
    id: String,
    tabs: List<Pair<String, String>>,
    onTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onHost: (new: EditorHost?, old: EditorHost?) -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val meta = remember(id) { app.repo.get(id) }
    if (meta == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val doc = remember(id) { NoteDocument(app.repo, meta) }
    val host = remember(doc) { EditorHost(context, doc, app.settings) }
    DisposableEffect(host) {
        onHost(host, null)
        onDispose {
            onHost(null, host)
            host.release()
            doc.close(app.scope)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        host.finishText()
        doc.save()
        doc.refreshCover(app.scope)
    }

    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var panel by remember { mutableStateOf(false) }
    var focus by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var paperFor by remember { mutableStateOf<PageState?>(null) }
    var renaming by remember { mutableStateOf(false) }

    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var hitIndex by remember { mutableIntStateOf(0) }
    var searchDone by remember { mutableStateOf(true) }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(query, searching) {
        searchDone = false
        if (!searching || query.trim().length < 2) {
            hits = emptyList()
            host.showHits(emptyList(), -1)
            searchDone = true
            return@LaunchedEffect
        }
        delay(280)
        val found = doc.search(query)
        hits = found
        hitIndex = 0
        searchDone = true
        host.showHits(found, 0)
    }

    fun stepHit(d: Int) {
        if (hits.isEmpty()) return
        hitIndex = (hitIndex + d + hits.size) % hits.size
        host.showHits(hits, hitIndex)
    }

    fun closeSearch() {
        searching = false
        query = ""
        keyboard?.hide()
        host.reclaimFocus()
    }

    fun message(text: String) {
        scope.launch { snack.showSnackbar(text) }
    }

    /** Esegue un'operazione lunga mostrando cosa sta succedendo e, se fallisce, perché. */
    fun work(label: String, failure: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("Stilo", failure, e)
                message(failure)
            } finally {
                busy = null
            }
        }
    }

    fun removePage(index: Int) {
        host.finishText()
        host.clearSelection()
        val page = doc.removePage(index) ?: return
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            val r = snack.showSnackbar("Pagina ${index + 1} eliminata", "Annulla", duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) doc.restorePage(index, page)
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) work("Inserisco l'immagine…", "Non riesco a leggere questa immagine.") {
            val (asset, w, h) = app.repo.importImage(uri, id)
            host.placeImage(asset, w, h)
        }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) work("Importo il PDF…", "Non riesco ad aprire questo PDF. Potrebbe essere protetto o danneggiato.") {
            val at = doc.currentPage
            val pages = app.repo.importPdfPages(uri, id)
            doc.insertPages(at, pages)
            host.view.goTo(at + 1)
            message(if (pages.size == 1) "Inserita 1 pagina" else "Inserite ${pages.size} pagine")
        }
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        if (uri != null) work("Creo il PDF…", "Non sono riuscito a salvare il PDF.") {
            val out = withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt") }
                ?: error("Destinazione non scrivibile")
            out.buffered().use { Exporter.pdf(doc, doc.pages.toList(), it) }
            message("PDF salvato")
        }
    }

    val window = LocalActivity.current?.window
    DisposableEffect(focus, window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (focus) {
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (focus) bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    BackHandler {
        when {
            searching -> closeSearch()
            host.magnifierOn -> host.closeMagnifier()
            host.editingText -> host.finishText()
            host.selectedItems.isNotEmpty() -> host.clearSelection()
            panel -> panel = false
            focus -> focus = false
            else -> onClose()
        }
    }

    val scheme = MaterialTheme.colorScheme
    SideEffect {
        host.setColors(scheme.background.toArgb(), scheme.outline.toArgb(), scheme.primary.toArgb(), scheme.surface.toArgb())
        host.onCanvasTouched = { if (panel) panel = false }
    }

    Column(Modifier.fillMaxSize().background(scheme.background)) {
        AnimatedVisibility(!focus, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Surface(color = scheme.surface, shadowElevation = 3.dp) {
                Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    if (tabs.size >= 2) {
                        TabStrip(tabs, id, onTab, onCloseTab, onNew = onClose)
                        HorizontalDivider(color = scheme.outlineVariant)
                    }
                    TopBar(
                        doc, host, panel, searching,
                        onSearch = { if (searching) closeSearch() else searching = true },
                        onBack = onClose,
                        onPanel = { host.finishText(); panel = !panel },
                        onRename = { renaming = true },
                        onPaper = { paperFor = doc.pages.getOrNull(doc.currentPage) },
                        onInsertPdf = { pickPdf.launch(arrayOf("application/pdf")) },
                        onFocus = { panel = false; focus = true },
                        onSettings = onSettings,
                        onSharePdf = { work("Creo il PDF…", "Non sono riuscito a creare il PDF.") { Exporter.sharePdf(context, doc) } },
                        onSavePdf = { savePdf.launch("${Exporter.fileName(doc.title)}.pdf") },
                        onShareImage = {
                            doc.pages.getOrNull(doc.currentPage)?.let { page ->
                                work("Creo l'immagine…", "Non sono riuscito a creare l'immagine.") {
                                    Exporter.sharePageImage(context, doc, page)
                                }
                            }
                        },
                    )
                    if (searching) {
                        HorizontalDivider(color = scheme.outlineVariant)
                        SearchBar(
                            query, hits.size, hitIndex, searchDone,
                            onQuery = { query = it },
                            onPrev = { stepHit(-1) },
                            onNext = { stepHit(1) },
                            onClose = ::closeSearch,
                        )
                    }
                    HorizontalDivider(color = scheme.outlineVariant)
                    ToolTray(app.settings, host) {
                        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().imePadding()) {
            AndroidView({ host }, Modifier.fillMaxSize())

            host.selectionRect?.let { SelectionBar(host, it) }

            if (host.magnifierOn) {
                MagnifierBar(host, Modifier.offset { IntOffset(0, host.magnifierTop) }.fillMaxWidth().height(48.dp))
            } else {
                PageBadge(doc, host, Modifier.align(Alignment.BottomEnd)) { if (!focus) panel = !panel }
            }

            doc.pages.getOrNull(doc.currentPage)?.takeIf { it.unreadable }?.let {
                Surface(
                    Modifier.align(Alignment.TopCenter).padding(16.dp), shape = MaterialTheme.shapes.medium,
                    color = scheme.error, contentColor = scheme.onError,
                ) {
                    Text(
                        "Questa pagina non si legge: il file è danneggiato. Non verrà sovrascritta.",
                        Modifier.padding(horizontal = 18.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (focus) {
                Surface(
                    Modifier.align(Alignment.TopEnd).padding(14.dp), shape = CircleShape,
                    color = scheme.surface.copy(alpha = 0.85f), shadowElevation = 2.dp,
                ) {
                    ToolButton(StiloIcons.Close, "Esci dallo schermo intero") { focus = false }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                panel && !focus, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it },
            ) {
                PagesPanel(
                    doc,
                    onGo = { host.view.goTo(it) },
                    onAdd = { host.view.goTo(doc.addPage(doc.currentPage)) },
                    onDelete = ::removePage,
                    onPaper = { paperFor = it },
                )
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).widthIn(max = 460.dp))
        }
    }

    if (renaming) {
        TextPrompt("Rinomina quaderno", "Titolo", doc.title, "Rinomina", { renaming = false }) {
            doc.rename(it)
            renaming = false
        }
    }
    paperFor?.let { page ->
        PaperDialog(page, { paperFor = null }) { template, tone, all ->
            doc.setPaper(if (all) doc.pages.toList() else listOf(page), template, tone)
            app.settings.update { it.copy(lastTemplate = template, lastTone = tone) }
            paperFor = null
        }
    }
    busy?.let { BusyOverlay(it) }
}

@Composable
private fun TopBar(
    doc: NoteDocument,
    host: EditorHost,
    panel: Boolean,
    searching: Boolean,
    onSearch: () -> Unit,
    onBack: () -> Unit,
    onPanel: () -> Unit,
    onRename: () -> Unit,
    onPaper: () -> Unit,
    onInsertPdf: () -> Unit,
    onFocus: () -> Unit,
    onSettings: () -> Unit,
    onSharePdf: () -> Unit,
    onSavePdf: () -> Unit,
    onShareImage: () -> Unit,
) {
    var share by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val page = doc.pages.getOrNull(doc.currentPage)
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolButton(StiloIcons.Back, "Torna ai quaderni", onClick = onBack)
        ToolButton(StiloIcons.Pages, "Pagine", selected = panel, onClick = onPanel)
        Box(Modifier.weight(1f)) {
            Text(
                doc.title,
                Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Rinomina", onClick = onRename)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ToolButton(StiloIcons.Search, "Cerca nel quaderno", selected = searching, onClick = onSearch)
        ToolButton(StiloIcons.Magnifier, "Lente per scrivere in grande", selected = host.magnifierOn) { host.toggleMagnifier() }
        VerticalRule()
        ToolButton(StiloIcons.Undo, "Annulla", enabled = doc.canUndo) { host.undo() }
        ToolButton(StiloIcons.Redo, "Ripeti", enabled = doc.canRedo) { host.redo() }
        VerticalRule()
        ToolButton(StiloIcons.AddPage, "Aggiungi una pagina dopo questa") { host.view.goTo(doc.addPage(doc.currentPage)) }
        ToolButton(
            if (page?.meta?.bookmarked == true) StiloIcons.BookmarkFilled else StiloIcons.Bookmark,
            if (page?.meta?.bookmarked == true) "Togli segnalibro" else "Metti segnalibro",
            tint = if (page?.meta?.bookmarked == true) LocalExtras.current.marker else null,
        ) { page?.let(doc::toggleBookmark) }
        Box {
            ToolButton(StiloIcons.Share, "Esporta") { share = true }
            Menu(share, { share = false }) {
                MenuItem("Condividi come PDF", StiloIcons.PdfFile) { share = false; onSharePdf() }
                MenuItem("Salva PDF sul tablet", StiloIcons.Backup) { share = false; onSavePdf() }
                MenuItem("Condividi questa pagina", StiloIcons.Image) { share = false; onShareImage() }
            }
        }
        Box {
            ToolButton(StiloIcons.More, "Altro") { more = true }
            Menu(more, { more = false }) {
                MenuItem("Cambia carta", StiloIcons.Paper, enabled = page?.meta?.pdfAsset == null) { more = false; onPaper() }
                MenuItem("Inserisci pagine da un PDF", StiloIcons.PdfFile) { more = false; onInsertPdf() }
                MenuItem("Schermo intero", StiloIcons.Expand) { more = false; onFocus() }
                MenuItem("Impostazioni", StiloIcons.Gear) { more = false; onSettings() }
            }
        }
    }
}

/** Schede dei quaderni aperti: si passa dall'uno all'altro senza tornare alla libreria. */
@Composable
private fun TabStrip(
    tabs: List<Pair<String, String>>,
    current: String,
    onTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNew: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(46.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tabs.forEach { (tabId, title) ->
            val selected = tabId == current
            Row(
                Modifier.height(38.dp).widthIn(max = 240.dp).clip(MaterialTheme.shapes.small)
                    .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh)
                    .clickable(enabled = !selected, onClickLabel = "Apri") { onTab(tabId) }
                    .padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                )
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable(onClickLabel = "Chiudi la scheda") { onCloseTab(tabId) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        StiloIcons.Close, "Chiudi la scheda $title", Modifier.size(15.dp),
                        tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    )
                }
            }
        }
        Box(
            Modifier.size(38.dp).clip(CircleShape).clickable(onClickLabel = "Apri un altro quaderno", onClick = onNew),
            contentAlignment = Alignment.Center,
        ) {
            Icon(StiloIcons.Plus, "Apri un altro quaderno", Modifier.size(19.dp), tint = scheme.onSurfaceVariant)
        }
    }
}

/** Campo di ricerca con il conteggio dei risultati e le frecce per scorrerli. */
@Composable
private fun SearchBar(
    query: String,
    count: Int,
    index: Int,
    done: Boolean,
    onQuery: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicTextField(
            query, onQuery, singleLine = true, cursorBrush = SolidColor(scheme.primary),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onNext() }),
            modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Cerca nel quaderno" },
            decorationBox = { field ->
                Row(
                    Modifier.height(42.dp).clip(CircleShape).background(scheme.surfaceContainerHigh).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(StiloIcons.Search, null, Modifier.size(19.dp), tint = scheme.onSurfaceVariant)
                    Box(Modifier.weight(1f).padding(start = 10.dp), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "Cerca nel testo dei PDF e nei riquadri di testo", maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant,
                            )
                        }
                        field()
                    }
                }
            },
        )
        val status = when {
            query.trim().length < 2 -> ""
            !done -> "Cerco…"
            count == 0 -> "Nessun risultato"
            else -> "${index + 1} di $count"
        }
        Text(
            status, Modifier.widthIn(min = 96.dp).padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, maxLines = 1,
        )
        ToolButton(StiloIcons.ArrowUp, "Risultato precedente", enabled = count > 1, onClick = onPrev)
        ToolButton(StiloIcons.ArrowDown, "Risultato successivo", enabled = count > 1, onClick = onNext)
        ToolButton(StiloIcons.Close, "Chiudi la ricerca", onClick = onClose)
    }
}

/** Comandi della lente, nella barra sopra la zona in cui si scrive. */
@Composable
private fun MagnifierBar(host: EditorHost, modifier: Modifier) {
    Row(modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(StiloIcons.Magnifier, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            "Lente", Modifier.padding(start = 8.dp).weight(1f),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ToolButton(StiloIcons.ArrowLeft, "Sposta la lente indietro") { host.magBack() }
        ToolButton(StiloIcons.NewLine, "A capo") { host.magNewLine() }
        ToolButton(StiloIcons.ArrowRight, "Sposta la lente avanti") { host.magForward() }
        VerticalRule()
        ToolButton(StiloIcons.Minus, "Ingrandisci meno") { host.magZoom(false) }
        ToolButton(StiloIcons.Plus, "Ingrandisci di più") { host.magZoom(true) }
        VerticalRule()
        ToolButton(StiloIcons.Close, "Chiudi la lente") { host.closeMagnifier() }
        Box(Modifier.weight(1f))
    }
}

/** Pagina corrente e zoom, nell'angolo. Un tocco apre le miniature. */
@Composable
private fun PageBadge(doc: NoteDocument, host: EditorHost, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.End)).padding(14.dp),
        shape = CircleShape, color = scheme.surface.copy(alpha = 0.9f), shadowElevation = 1.dp,
    ) {
        val zoom = if (host.zoomPercent == 100) "" else "   ${host.zoomPercent}%"
        Text(
            "${doc.currentPage + 1} / ${doc.pages.size}$zoom",
            Modifier.clickable(onClickLabel = "Mostra le pagine", onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
        )
    }
}

/** Azioni sulla selezione, accanto al riquadro. */
@Composable
private fun SelectionBar(host: EditorHost, rect: RectF) {
    val colors = rememberPopover()
    val items = host.selectedItems
    val current = items.firstNotNullOfOrNull { (it as? InkStroke)?.color ?: (it as? TextItem)?.color }
    Surface(
        Modifier.layout { measurable, c ->
            val p = measurable.measure(c.copy(minWidth = 0, minHeight = 0))
            val edge = 10.dp.roundToPx()
            val gap = 16.dp.roundToPx()
            layout(c.maxWidth, c.maxHeight) {
                val x = (rect.centerX() - p.width / 2f).roundToInt().coerceIn(edge, (c.maxWidth - p.width - edge).coerceAtLeast(edge))
                val above = (rect.top - gap - p.height).roundToInt()
                val below = min((rect.bottom + gap).roundToInt(), c.maxHeight - p.height - edge)
                p.place(x, if (above >= edge) above else below)
            }
        },
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolButton(StiloIcons.Copy, "Copia") { host.copySelection(); host.clearSelection() }
            ToolButton(StiloIcons.Duplicate, "Duplica") { host.duplicateSelection() }
            if (items.any { it !is ImageItem }) Box {
                ToolButton(StiloIcons.Palette, "Cambia colore") { colors.toggle() }
                Popover(colors, 290.dp) {
                    ColorPicker(Color(current ?: 0xFF171B2B.toInt())) { host.recolorSelection(it.toArgb()) }
                }
            }
            ToolButton(StiloIcons.Trash, "Elimina", tint = MaterialTheme.colorScheme.error) { host.deleteSelection() }
        }
    }
}

@Composable
private fun PaperDialog(page: PageState, onDismiss: () -> Unit, onApply: (com.matteo.stilo.data.PaperTemplate, com.matteo.stilo.data.PaperTone, Boolean) -> Unit) {
    var template by remember { mutableStateOf(page.meta.template) }
    var tone by remember { mutableStateOf(page.meta.tone) }
    StiloDialog("Cambia carta", onDismiss, 520.dp, actions = {
        TextButton({ onApply(template, tone, true) }) { Text("Applica a tutte") }
        Button({ onApply(template, tone, false) }) { Text("Solo questa pagina") }
    }) {
        PaperPicker(template, tone, page.width, page.height, { template = it }, { tone = it })
    }
}

@Composable
fun BusyOverlay(text: String) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f))
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = MaterialTheme.shapes.large, shadowElevation = 8.dp) {
            Row(
                Modifier.padding(horizontal = 26.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
