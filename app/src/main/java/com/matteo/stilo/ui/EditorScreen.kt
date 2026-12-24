package com.matteo.stilo.ui

import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalIconButton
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
import com.matteo.stilo.data.InkIndex
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.PaperTemplate
import com.matteo.stilo.data.PaperTone
import com.matteo.stilo.data.ShapeFill
import com.matteo.stilo.data.TextItem
import com.matteo.stilo.editor.EditorHost
import com.matteo.stilo.editor.NoteDocument
import com.matteo.stilo.editor.NoteSearch
import com.matteo.stilo.editor.PageState
import com.matteo.stilo.export.Exporter
import com.matteo.stilo.scan.ScanImage
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.FileProvider
import android.content.ActivityNotFoundException
import android.content.Context
import java.io.File
import com.matteo.stilo.ink.InkText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min
import kotlin.math.roundToInt
import com.matteo.stilo.R
import com.matteo.stilo.str
import com.matteo.stilo.plural
import androidx.compose.ui.platform.LocalConfiguration
import com.matteo.stilo.data.LockedPdf
import com.matteo.stilo.data.pdfProblem

@Composable
fun EditorScreen(
    app: StiloApp,
    id: String,
    tabs: List<Pair<String, String>>,
    onTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onHost: (new: EditorHost?, old: EditorHost?) -> Unit,
    onSettings: () -> Unit,
    onTips: () -> Unit,
    onClose: () -> Unit,
    find: Pair<Int, String>? = null,
    onFound: () -> Unit = {},
) {
    val context = LocalContext.current
    val meta = remember(id) { app.repo.get(id) }
    if (meta == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // Dalla ricerca della libreria si arriva sulla pagina giusta, con la parola già cercata.
    val doc = remember(id) { NoteDocument(app.repo, if (find != null) meta.copy(lastPage = find.first) else meta) }
    val host = remember(doc) { EditorHost(context, doc, app.settings) }
    DisposableEffect(host) {
        onHost(host, null)
        onDispose {
            onHost(null, host)
            host.release()
            doc.close(app.scope)
            app.hand.scan()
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
    var pasting by remember { mutableStateOf<String?>(null) }

    var heading by remember { mutableStateOf<Pair<PageState, String>?>(null) }
    var converting by remember { mutableStateOf(false) }

    val search = remember(host) { NoteSearch(doc, host, app.inkIndex) }
    val canRead = app.settings.value.canRead
    var attempt by remember { mutableIntStateOf(0) }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(search.query, search.open) {
        if (!search.open || search.query.trim().length < 2) {
            search.clear()
        } else {
            delay(280)
            search.search()
        }
    }
    LaunchedEffect(search.open, canRead, attempt) { if (search.open && canRead) search.readInk() }

    LaunchedEffect(host) {
        if (find != null) {
            search.show(find.second)
            onFound()
        }
    }

    fun closeSearch() {
        search.close()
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
                message(if (e is LockedPdf) pdfProblem(e) else failure)
            } finally {
                busy = null
            }
        }
    }

    LaunchedEffect(host.rulerOn) {
        if (host.rulerOn && !app.settings.value.rulerKnown) {
            app.settings.update { it.copy(rulerKnown = true) }
            snack.showSnackbar(str(R.string.ruler_tip), duration = SnackbarDuration.Long)
        }
    }

    LaunchedEffect(Unit) {
        if (app.settings.value.tipsSeen) return@LaunchedEffect
        delay(1500)
        app.settings.update { it.copy(tipsSeen = true) }
        if (snack.showSnackbar(str(R.string.tips_offer), str(R.string.tips_show), duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) onTips()
    }

    /** Senza penna il dito scorre e basta: chi non lo sa pensa che l'app non scriva. */
    fun offerFinger() {
        if (app.settings.value.fingerOffered) return
        app.settings.update { it.copy(fingerOffered = true) }
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            val r = snack.showSnackbar(str(R.string.finger_offer), str(R.string.finger_offer_yes), duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) app.settings.update { it.copy(fingerDraws = true) }
        }
    }

    fun removePage(index: Int) {
        host.finishText()
        host.clearSelection()
        val page = doc.removePage(index) ?: return
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            val r = snack.showSnackbar(str(R.string.page_deleted, index + 1), str(R.string.undo), duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) doc.restorePage(index, page)
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) work(str(R.string.inserting_image), str(R.string.image_read_failed)) {
            val (asset, w, h) = app.repo.importImage(uri, id)
            host.placeImage(asset, w, h)
        }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) work(str(R.string.importing_pdf), str(R.string.pdf_open_failed)) {
            val at = doc.currentPage
            val pages = app.repo.importPdfPages(uri, id)
            doc.insertPages(at, pages)
            host.view.goTo(at + 1)
            message(plural(R.plurals.pages_inserted, pages.size, pages.size))
        }
    }
    /** Foto di un foglio appena scattata e, mentre la fotocamera è aperta, quella in arrivo. */
    var scanning by rememberSaveable { mutableStateOf<String?>(null) }
    var shot by rememberSaveable { mutableStateOf<String?>(null) }
    val pickScan = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) work(str(R.string.inserting_image), str(R.string.image_read_failed)) { scanning = scanFile(context, uri).path }
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) scanning = shot
    }
    fun pick() = pickScan.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun scan() {
        host.finishText()
        val file = scanFile(context)
        shot = file.path
        try {
            takePhoto.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file))
        } catch (_: ActivityNotFoundException) {
            // Senza app fotocamera si sceglie una foto già fatta.
            pick()
        }
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        if (uri != null) work(str(R.string.making_pdf), str(R.string.pdf_save_failed)) {
            val out = withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt") }
                ?: error("Destinazione non scrivibile")
            out.buffered().use { Exporter.pdf(doc, doc.pages.toList(), it) }
            message(str(R.string.pdf_saved))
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
            // Arrivati dalla ricerca della libreria si torna ai suoi risultati.
            search.open -> if (search.typing) closeSearch() else onClose()
            host.magnifierOn -> host.closeMagnifier()
            host.editingText -> host.finishText()
            host.selectedItems.isNotEmpty() -> host.clearSelection()
            panel -> panel = false
            focus -> focus = false
            else -> onClose()
        }
    }

    val roomy = LocalConfiguration.current.screenWidthDp >= 600
    val scheme = MaterialTheme.colorScheme
    SideEffect {
        host.setColors(scheme.surfaceDim.toArgb(), scheme.outline.toArgb(), scheme.primary.toArgb(), scheme.surfaceContainer.toArgb())
        host.onCanvasTouched = { if (panel) panel = false }
        host.onFingerStroke = ::offerFinger
        host.onSearchKey = { if (!search.open) search.show() }
        host.onPasteText = { text -> if (text == null) message(str(R.string.paste_empty)) else pasting = text }
    }

    Compact {
        Column(Modifier.fillMaxSize().background(scheme.surfaceDim)) {
            AnimatedVisibility(!focus, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Surface(color = scheme.surfaceContainer) {
                    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                        AnimatedContent(
                            search.open, label = "barra",
                            transitionSpec = {
                                val side = if (targetState) 1 else -1
                                fadeIn(tween(180, 50)) + slideInHorizontally(spring(0.85f, 600f)) { it * side / 16 } togetherWith
                                    fadeOut(tween(90)) using SizeTransform(clip = false)
                            },
                        ) { searching ->
                            if (!searching) TopBar(
                                doc, host, panel,
                                tabs = if (tabs.size < 2) null else ({ TabStrip(tabs, id, onTab, { renaming = true }, onCloseTab, onNew = onClose) }),
                                onSearch = { search.show() },
                                onBack = onClose,
                                onPanel = { host.finishText(); panel = !panel },
                                onRename = { renaming = true },
                                onPaper = { paperFor = doc.pages.getOrNull(doc.currentPage) },
                                onScan = ::scan,
                                onInsertPdf = { pickPdf.launch(arrayOf("application/pdf")) },
                                onFocus = { panel = false; focus = true },
                                onSettings = onSettings,
                                onSharePdf = { work(str(R.string.making_pdf), str(R.string.pdf_make_failed)) { Exporter.sharePdf(context, doc) } },
                                onSavePdf = { savePdf.launch("${Exporter.fileName(doc.title)}.pdf") },
                                onShareImage = {
                                    doc.pages.getOrNull(doc.currentPage)?.let { page ->
                                        work(str(R.string.making_image), str(R.string.image_make_failed)) {
                                            Exporter.sharePageImage(context, doc, page)
                                        }
                                    }
                                },
                            )
                            else Column {
                                val state = app.inkIndex.state
                                val reading = state is InkIndex.State.Reading || state == InkIndex.State.Downloading
                                SearchBar(
                                    search.query, search.hits.size, search.current, search.done && !(reading && search.hits.isEmpty()), search.typing,
                                    onQuery = { search.query = it },
                                    onPrev = { search.step(-1) },
                                    onNext = { search.step(1) },
                                    onClose = ::closeSearch,
                                )
                                InkSearchRow(app) { attempt++ }
                            }
                        }
                        ToolTray(app.settings, host) {
                            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().imePadding()) {
                AndroidView({ host }, Modifier.fillMaxSize())

                host.selectionRect?.let { SelectionBar(host, it) { converting = true } }

                if (host.magnifierOn) {
                    MagnifierBar(host, Modifier.offset { IntOffset(0, host.magnifierTop) }.fillMaxWidth().height(48.dp))
                } else if (!focus || roomy) {
                    PageBadge(doc, host, Modifier.align(Alignment.BottomEnd)) { panel = !panel }
                }

                doc.pages.getOrNull(doc.currentPage)?.takeIf { it.unreadable }?.let {
                    Surface(
                        Modifier.align(Alignment.TopCenter).padding(16.dp), shape = MaterialTheme.shapes.medium,
                        color = scheme.errorContainer,
                    ) {
                        Text(
                            str(R.string.page_damaged),
                            Modifier.padding(horizontal = 18.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                if (focus) {
                    FocusTools(
                        app.settings, host, doc, vertical = roomy,
                        Modifier.align(if (roomy) Alignment.CenterStart else Alignment.BottomCenter).padding(12.dp).popIn(),
                    )
                    FilledTonalIconButton({ focus = false }, Modifier.align(Alignment.TopEnd).padding(14.dp).popIn()) {
                        Icon(StiloIcons.Close, str(R.string.exit_fullscreen))
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    panel, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it },
                ) {
                    PagesPanel(
                        doc,
                        onGo = { host.view.goTo(it) },
                        onAdd = { host.view.goTo(doc.addPage(doc.currentPage)) },
                        onDelete = ::removePage,
                        onPaper = { paperFor = it },
                        onHeading = { page -> scope.launch { heading = page to (page.meta.heading ?: suggestHeading(app, doc, page)) } },
                    )
                }
                SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).widthIn(max = 460.dp))
            }
        }
    }

    if (renaming) {
        TextPrompt(str(R.string.rename_notebook), str(R.string.title), doc.title, str(R.string.rename), { renaming = false }) {
            doc.rename(it)
            renaming = false
        }
    }
    heading?.let { (page, title) ->
        TextPrompt(str(R.string.outline_title, doc.pages.indexOf(page) + 1), str(R.string.title), title, str(R.string.save), { heading = null }) {
            doc.setHeading(page, it)
            heading = null
        }
    }
    paperFor?.let { page ->
        PaperDialog(page, { paperFor = null }) { template, tone, endless, all ->
            host.finishText()
            host.clearSelection()
            doc.setEndless(page, endless)
            doc.setPaper(if (all) doc.pages.toList() else listOf(page), template, tone)
            app.settings.update { it.copy(lastTemplate = template, lastTone = tone) }
            paperFor = null
        }
    }
    scanning?.let { path ->
        ScanDialog(
            File(path), { scanning = null }, { scanning = null; scan() }, ::pick,
            onPlace = { photo, corners, look ->
                scanning = null
                work(str(R.string.inserting_image), str(R.string.image_read_failed)) {
                    val bmp = ScanImage.page(photo, corners, look)
                    host.placeImage(app.repo.addImage(bmp, id), bmp.width, bmp.height)
                }
            },
            onPage = { photo, corners, look ->
                scanning = null
                work(str(R.string.inserting_image), str(R.string.image_read_failed)) {
                    val at = doc.currentPage
                    doc.insertPages(at, listOf(app.repo.addScan(ScanImage.page(photo, corners, look), id)))
                    host.view.goTo(at + 1)
                    scope.launch {
                        val r = snack.showSnackbar(str(R.string.scan_added, at + 2), str(R.string.scan_another), duration = SnackbarDuration.Long)
                        if (r == SnackbarResult.ActionPerformed) scan()
                    }
                }
            },
        )
    }
    if (converting) ConvertDialog(app, host) { converting = false; host.reclaimFocus() }
    pasting?.let { text -> PasteTextDialog(app, host, text) { pasting = null; host.reclaimFocus() } }
    busy?.let { BusyOverlay(it) }
}

/** Dove la fotocamera scrive la foto, oppure la copia di [source]. Le precedenti non servono più. */
private suspend fun scanFile(context: Context, source: Uri): File = withContext(Dispatchers.IO) {
    scanFile(context).also { f -> context.contentResolver.openInputStream(source)!!.use { i -> f.outputStream().use(i::copyTo) } }
}

private fun scanFile(context: Context): File {
    val dir = File(context.cacheDir, "scan").apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    return File(dir, "${System.currentTimeMillis()}.jpg")
}

/** Titolo proposto per il sommario: la casella di testo più in alto o, se si può leggere, la prima riga scritta a mano. */
private suspend fun suggestHeading(app: StiloApp, doc: NoteDocument, page: PageState): String {
    val items = doc.contents(page)
    val typed = items.filterIsInstance<TextItem>().minByOrNull { it.y }
    val ink = InkText.strokes(items).filter { p -> p[1] < (typed?.y ?: (page.height * 0.3f)) }
    if (ink.isNotEmpty() && app.settings.value.canRead) {
        val read = runCatching {
            withTimeoutOrNull(1500) { app.recognizer.use({}) { r -> withContext(Dispatchers.Default) { InkText.read(ink, r) } } }
        }.getOrNull()
        read?.firstOrNull()?.text?.takeIf { it.length > 2 }?.let { return it.take(80).replaceFirstChar(Char::uppercase) }
    }
    return typed?.text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(80).orEmpty()
}

@Composable
private fun TopBar(
    doc: NoteDocument,
    host: EditorHost,
    panel: Boolean,
    tabs: (@Composable () -> Unit)?,
    onSearch: () -> Unit,
    onBack: () -> Unit,
    onPanel: () -> Unit,
    onRename: () -> Unit,
    onPaper: () -> Unit,
    onScan: () -> Unit,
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
    val marked = page?.meta?.bookmarked == true
    val markLabel = str(if (marked) R.string.remove_bookmark else R.string.add_bookmark)
    fun addPage() = host.view.goTo(doc.addPage(doc.currentPage))
    BoxWithConstraints {
        val roomy = maxWidth >= 600.dp
        Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolButton(StiloIcons.Back, str(R.string.back_to_notebooks), onClick = onBack)
            ToolButton(StiloIcons.Pages, str(R.string.pages_title), selected = panel, onClick = onPanel)
            Box(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                if (tabs != null) tabs() else Text(
                    doc.title,
                    Modifier.clip(CircleShape).clickable(onClickLabel = str(R.string.rename), onClick = onRename)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            ToolButton(StiloIcons.Undo, str(R.string.undo), enabled = doc.canUndo) { host.undo() }
            ToolButton(StiloIcons.Redo, str(R.string.redo), enabled = doc.canRedo) { host.redo() }
            if (roomy) {
                VerticalRule()
                ToolButton(StiloIcons.Search, str(R.string.search_notebook), onClick = onSearch)
                ToolButton(StiloIcons.Magnifier, str(R.string.magnifier_desc), selected = host.magnifierOn) { host.toggleMagnifier() }
                ToolButton(StiloIcons.AddPage, str(R.string.add_page_after), onClick = ::addPage)
                ToolButton(
                    if (marked) StiloIcons.BookmarkFilled else StiloIcons.Bookmark, markLabel,
                    tint = if (marked) LocalExtras.current.marker else null,
                ) { page?.let(doc::toggleBookmark) }
            }
            Box {
                ToolButton(StiloIcons.Share, str(R.string.export)) { share = true }
                Menu(share, { share = false }) {
                    MenuItem(str(R.string.share_pdf), StiloIcons.PdfFile) { share = false; onSharePdf() }
                    MenuItem(str(R.string.save_pdf), StiloIcons.Backup) { share = false; onSavePdf() }
                    MenuItem(str(R.string.share_page), StiloIcons.Image) { share = false; onShareImage() }
                }
            }
            Box {
                ToolButton(StiloIcons.More, str(R.string.more)) { more = true }
                Menu(more, { more = false }) {
                    if (!roomy) {
                        MenuItem(str(R.string.search_notebook), StiloIcons.Search) { more = false; onSearch() }
                        MenuItem(str(R.string.magnifier), StiloIcons.Magnifier) { more = false; host.toggleMagnifier() }
                        MenuItem(str(R.string.add_page_after), StiloIcons.AddPage) { more = false; addPage() }
                        MenuItem(markLabel, StiloIcons.Bookmark) { more = false; page?.let(doc::toggleBookmark) }
                    }
                    MenuItem(str(R.string.paste), StiloIcons.Paste) { more = false; host.paste() }
                    MenuItem(str(R.string.change_paper), StiloIcons.Paper, enabled = page?.meta?.pdfAsset == null) { more = false; onPaper() }
                    MenuItem(str(R.string.scan), StiloIcons.Camera) { more = false; onScan() }
                    MenuItem(str(R.string.insert_pdf_pages), StiloIcons.PdfFile) { more = false; onInsertPdf() }
                    MenuItem(str(R.string.fullscreen), StiloIcons.Expand) { more = false; onFocus() }
                    MenuItem(str(R.string.settings), StiloIcons.Gear) { more = false; onSettings() }
                }
            }
        }
    }
}

/** Schede dei quaderni aperti: si passa dall'uno all'altro senza tornare alla libreria. Un tocco su quella attiva la rinomina. */
@Composable
private fun TabStrip(
    tabs: List<Pair<String, String>>,
    current: String,
    onTab: (String) -> Unit,
    onRename: () -> Unit,
    onCloseTab: (String) -> Unit,
    onNew: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val row = rememberLazyListState()
    val at = tabs.indexOfFirst { it.first == current }
    LaunchedEffect(at) {
        val seen = row.layoutInfo.visibleItemsInfo.any { it.index == at && it.offset >= 0 && it.offset + it.size <= row.layoutInfo.viewportEndOffset }
        if (at >= 0 && !seen) row.animateScrollToItem(at)
    }
    LazyRow(
        Modifier.fillMaxWidth().clip(CircleShape), row,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(tabs, key = { it.first }) { (tabId, title) ->
            val selected = tabId == current
            Row(
                Modifier.animateItem()
                    .height(36.dp).widthIn(max = 220.dp).clip(CircleShape)
                    .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh)
                    .clickable(onClickLabel = str(if (selected) R.string.rename else R.string.open)) { if (selected) onRename() else onTab(tabId) }
                    .padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                )
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = str(R.string.close_tab)) { onCloseTab(tabId) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        StiloIcons.Close, str(R.string.close_tab_x, title), Modifier.size(15.dp),
                        tint = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "+") {
            Box(
                Modifier.animateItem().size(36.dp).clip(CircleShape).clickable(onClickLabel = str(R.string.open_other), onClick = onNew),
                contentAlignment = Alignment.Center,
            ) {
                Icon(StiloIcons.Plus, str(R.string.open_other), Modifier.size(19.dp), tint = scheme.onSurfaceVariant)
            }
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
    typing: Boolean,
    onQuery: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (typing) focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            query, onQuery, singleLine = true, cursorBrush = SolidColor(scheme.primary),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onNext() }),
            modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = str(R.string.search_notebook) },
            decorationBox = { field ->
                Row(
                    Modifier.height(38.dp).clip(CircleShape).background(scheme.surfaceContainerHighest).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(StiloIcons.Search, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                    Box(Modifier.weight(1f).padding(start = 10.dp), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                str(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis,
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
            !done -> str(R.string.searching)
            count == 0 -> str(R.string.no_results)
            else -> str(R.string.result_n_of, index + 1, count)
        }
        Text(
            status, Modifier.widthIn(min = 96.dp).padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, maxLines = 1,
        )
        ToolButton(StiloIcons.ArrowUp, str(R.string.previous_result), enabled = count > 1, onClick = onPrev)
        ToolButton(StiloIcons.ArrowDown, str(R.string.next_result), enabled = count > 1, onClick = onNext)
        ToolButton(StiloIcons.Close, str(R.string.close_search), onClick = onClose)
    }
}

/** Comandi della lente, nella barra sopra la zona in cui si scrive. */
@Composable
private fun MagnifierBar(host: EditorHost, modifier: Modifier) {
    Row(modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(StiloIcons.Magnifier, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            str(R.string.magnifier), Modifier.padding(start = 8.dp).weight(1f),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ToolButton(StiloIcons.ArrowLeft, str(R.string.magnifier_back)) { host.magBack() }
        ToolButton(StiloIcons.NewLine, str(R.string.new_line)) { host.magNewLine() }
        ToolButton(StiloIcons.ArrowRight, str(R.string.magnifier_forward)) { host.magForward() }
        VerticalRule()
        ToolButton(StiloIcons.Minus, str(R.string.zoom_less)) { host.magZoom(false) }
        ToolButton(StiloIcons.Plus, str(R.string.zoom_more)) { host.magZoom(true) }
        VerticalRule()
        ToolButton(StiloIcons.Close, str(R.string.close_magnifier)) { host.closeMagnifier() }
        Box(Modifier.weight(1f))
    }
}

/** Pagina corrente e zoom, nell'angolo. Un tocco apre le miniature. */
@Composable
private fun PageBadge(doc: NoteDocument, host: EditorHost, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.End)).padding(12.dp),
        shape = CircleShape, color = scheme.surfaceContainerHigh, shadowElevation = 1.dp,
    ) {
        val zoom = if (host.zoomPercent == 100) "" else "   ${host.zoomPercent}%"
        Row(Modifier.clickable(onClickLabel = str(R.string.show_pages), onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)) {
            AnimatedContent(doc.currentPage, transitionSpec = { rise() }, label = "pagina") {
                Text("${it + 1}", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            Text(" / ${doc.pages.size}$zoom", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        }
    }
}

/** Azioni sulla selezione, accanto al riquadro. */
@Composable
private fun SelectionBar(host: EditorHost, rect: RectF, onConvert: () -> Unit) {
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
        }.popIn(),
        shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 3.dp,
    ) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolButton(StiloIcons.Copy, str(R.string.copy)) { host.copySelection(); host.clearSelection() }
            ToolButton(StiloIcons.Duplicate, str(R.string.duplicate)) { host.duplicateSelection() }
            if (items.any { it !is ImageItem }) Box {
                ToolButton(StiloIcons.Palette, str(R.string.change_color)) { colors.toggle() }
                Popover(colors, 290.dp) {
                    ColorPicker(Color(current ?: 0xFF171B2B.toInt())) { host.recolorSelection(it.toArgb()) }
                }
            }
            if (items.any(InkText::readable)) ToolButton(StiloIcons.ToText, str(R.string.convert_text), onClick = onConvert)
            val figures = items.filterIsInstance<InkStroke>().filter { it.shape && !it.tape }
            if (figures.isNotEmpty()) Box {
                val style = rememberPopover()
                val closed = figures.firstOrNull { it.closed }
                ToolButton(StiloIcons.Dashes, str(R.string.line_and_fill)) { style.toggle() }
                Popover(style, 320.dp) {
                    ShapeStyle(
                        figures.first().style, closed?.let { ShapeFill.from(it.fill, it.color) },
                        { host.restyleSelection(style = it) }, { host.restyleSelection(fill = it) },
                    )
                }
            }
            ToolButton(StiloIcons.Trash, str(R.string.delete), tint = MaterialTheme.colorScheme.error) { host.deleteSelection() }
        }
    }
}

@Composable
private fun PaperDialog(page: PageState, onDismiss: () -> Unit, onApply: (PaperTemplate, PaperTone, endless: Boolean, all: Boolean) -> Unit) {
    var endless by remember { mutableStateOf(page.meta.endless) }
    var template by remember { mutableStateOf(page.meta.template) }
    var tone by remember { mutableStateOf(page.meta.tone) }
    StiloDialog(str(R.string.change_paper), onDismiss, 520.dp, actions = {
        TextButton({ onApply(template, tone, endless, true) }) { Text(str(R.string.apply_all)) }
        Button({ onApply(template, tone, endless, false) }) { Text(str(R.string.only_this_page)) }
    }) {
        PaperPicker(template, tone, page.meta.span, min(page.height, page.meta.span * 1.42f), { template = it }, { tone = it }, endless)
        SwitchRow(str(R.string.endless_sheet), endless, str(R.string.endless_hint)) {
            endless = it
            if (it && !template.repeats) template = PaperTemplate.LINES
        }
    }
}

@Composable
fun BusyOverlay(text: String) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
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
