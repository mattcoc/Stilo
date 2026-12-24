package com.matteo.stilo.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.RectF
import android.util.SizeF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.matteo.stilo.data.MM
import com.matteo.stilo.data.NotebookMeta
import com.matteo.stilo.data.PageFormat
import com.matteo.stilo.data.PageItem
import com.matteo.stilo.data.PageMeta
import com.matteo.stilo.data.PaperTemplate
import com.matteo.stilo.data.PaperTone
import com.matteo.stilo.data.Repository
import com.matteo.stilo.data.TextItem
import com.matteo.stilo.data.newId
import com.matteo.stilo.ink.AssetStore
import com.matteo.stilo.ink.PageRenderer
import com.matteo.stilo.ink.Tapes
import java.util.IdentityHashMap
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Stato in memoria di una pagina. Si modifica solo dal thread principale. */
class PageState(meta: PageMeta) {
    var meta by mutableStateOf(meta)
    val id: String get() = meta.id
    val width: Float get() = meta.width
    val height: Float get() = meta.height

    /** Lista immutabile: i thread di disegno ne usano una copia senza lock. */
    var items: List<PageItem> = emptyList()
    var loaded = false
    var loading = false
    var unreadable by mutableStateOf(false)

    /** Quali nastri sono scoperti in questo momento. */
    var tapes = Tapes()

    /** Elementi sollevati dal lazo, disegnati dall'overlay invece che dai tasselli. */
    var hidden: Set<Long> = emptySet()

    /**
     * Punto della pagina da cui si contano i tasselli già disegnati: quando un foglio infinito si allarga a
     * sinistra o in alto si sposta con il contenuto, e i tasselli restano buoni.
     */
    var tileX = 0f
    var tileY = 0f

    /** Punto al centro dello schermo in un foglio infinito. */
    var focus: PointF? = meta.focusX?.let { PointF(it, meta.focusY ?: 0f) }

    /** Posizione verticale nel documento, in punti. */
    var top = 0f
    val left: Float get() = -width / 2

    var preview by mutableStateOf<Bitmap?>(null)

    /** Elementi aggiunti dopo l'ultima anteprima: si disegnano a parte finché manca il tassello. */
    val sincePreview = ArrayList<PageItem>()
    var previewJob: Job? = null
    var dirty = false

    /** Link della pagina PDF; null finché non sono stati letti. */
    var links: List<PdfLink>? = null
}

/** Un risultato della ricerca: dove si trova, con i rettangoli da evidenziare. */
class SearchHit(val page: PageState, val rects: List<RectF>) {
    val box = RectF().also { b -> rects.forEach(b::union) }
}

class Placed(val index: Int, val item: PageItem)

/** Una modifica reversibile: toglie alcuni elementi e ne inserisce altri. */
class PageEdit(val page: PageState, val removed: List<Placed>, val added: List<Placed>)

interface DocumentListener {
    /** [appended] non è nullo quando la modifica ha solo aggiunto elementi in cima. */
    fun onPageChanged(page: PageState, appended: List<PageItem>?, region: RectF)
    fun onPageLoaded(page: PageState)
    /** Un foglio infinito si è allargato: il contenuto è stato spostato di ([dx], [dy]) e prima era grande [was]. */
    fun onPageGrown(page: PageState, dx: Float, dy: Float, was: SizeF)
    fun onStructureChanged()
}

/** Un quaderno aperto: pagine, cronologia annulla/ripeti e salvataggio automatico. */
class NoteDocument(val repo: Repository, private var base: NotebookMeta) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val previewContext = Dispatchers.Default.limitedParallelism(1)
    val id = base.id
    val assets = AssetStore(repo.assetsDir(base.id))
    private val previewRenderer = PageRenderer(assets)
    val pdfText = PdfText(assets)

    /** Pagine con la miniatura in memoria, dalla guardata meno di recente. */
    private val previews = LinkedHashSet<PageState>()

    val pages = mutableStateListOf<PageState>().apply { addAll(base.pages.map(::PageState)) }
    var currentPage by mutableIntStateOf(base.lastPage.coerceIn(0, (base.pages.size - 1).coerceAtLeast(0)))
    var title by mutableStateOf(base.title)
        private set

    private val undoStack = ArrayDeque<PageEdit>()
    private val redoStack = ArrayDeque<PageEdit>()
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    var listener: DocumentListener? = null
    private var saveJob: Job? = null
    private var metaDirty = false

    var maxWidth = 1f
        private set
    var height = 1f
        private set

    init {
        layout()
    }

    private fun layout() {
        var y = 0f
        for (p in pages) {
            p.top = y
            y += p.height + PAGE_GAP
        }
        height = (y - PAGE_GAP).coerceAtLeast(1f)
        maxWidth = pages.maxOfOrNull { it.meta.span } ?: 1f
    }

    // ---- Caricamento ----

    fun load(page: PageState) {
        if (page.loaded || page.loading) return
        page.loading = true
        scope.launch {
            val items = repo.loadPage(id, page.id)
            page.loading = false
            page.loaded = true
            if (items == null) page.unreadable = true else page.items = items
            listener?.onPageLoaded(page)
            requestPreview(page, 0)
            val meta = page.meta
            if (meta.pdfAsset != null && page.links == null) {
                page.links = withContext(Dispatchers.Default) { pdfText.links(meta) }
            }
        }
    }

    /**
     * Cerca [query] nel testo dei PDF importati e nei riquadri di testo scritti con la tastiera,
     * pagina per pagina e nell'ordine del quaderno.
     */
    suspend fun search(query: String): List<SearchHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val hits = ArrayList<SearchHit>()
        for (page in pages.toList()) {
            val meta = page.meta
            if (meta.pdfAsset != null) {
                withContext(Dispatchers.Default) { pdfText.search(meta, q) }.forEach { hits += SearchHit(page, it) }
            }
            contents(page).filterIsInstance<TextItem>().filter { it.text.contains(q, ignoreCase = true) }
                .forEach { hits += SearchHit(page, listOf(RectF(it.bounds))) }
        }
        return hits
    }

    /** Miniatura per il pannello pagine. Non trattiene in memoria il contenuto delle pagine lontane. */
    fun ensurePreview(page: PageState) {
        if (page.preview == null && page.previewJob == null) requestPreview(page, 0) else if (page.preview != null) keepPreview(page)
    }

    /** In un PDF di centinaia di pagine le miniature non stanno tutte in memoria: si tengono le ultime guardate. */
    private fun keepPreview(page: PageState) {
        previews.remove(page)
        previews.add(page)
        val extra = previews.size - MAX_PREVIEWS
        if (extra > 0) previews.filter { !it.loaded && !it.loading && it.previewJob == null }.take(extra).forEach {
            previews.remove(it)
            it.preview = null
        }
    }

    fun requestPreview(page: PageState, delayMs: Long = 700) {
        page.previewJob?.cancel()
        page.previewJob = scope.launch {
            delay(delayMs)
            val fromMemory = page.loaded
            val items = if (fromMemory) page.items else repo.loadPage(id, page.id).orEmpty()
            val meta = page.meta
            val pendingBefore = page.sincePreview.size
            val bmp = withContext(previewContext) { render(previewRenderer, meta, items, PREVIEW_WIDTH) }
            page.preview = bmp
            keepPreview(page)
            repeat(minOf(pendingBefore, page.sincePreview.size)) { page.sincePreview.removeAt(0) }
            page.previewJob = null
        }
    }

    private fun render(
        renderer: PageRenderer, meta: PageMeta, items: List<PageItem>, width: Int, tapes: Tapes = Tapes(), area: RectF = full(meta),
    ): Bitmap {
        val k = width / area.width()
        val bmp = Bitmap.createBitmap(width, (area.height() * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(k, k)
        c.translate(-area.left, -area.top)
        renderer.drawPaper(c, meta, area)
        if (meta.pdfAsset != null) assets.drawPdf(meta, bmp, Matrix().apply { setScale(k, k) })
        renderer.drawItems(c, meta, items, null, tapes = tapes)
        return bmp
    }

    // ---- Modifiche ----

    fun commit(edit: PageEdit) {
        if (edit.page.unreadable || (edit.removed.isEmpty() && edit.added.isEmpty())) return
        apply(edit.page, edit.removed, edit.added)
        push(edit)
    }

    fun append(page: PageState, items: List<PageItem>) {
        val n = page.items.size
        commit(PageEdit(page, emptyList(), items.mapIndexed { i, it -> Placed(n + i, it) }))
    }

    fun undo(): PageState? {
        val e = undoStack.removeLastOrNull() ?: return null
        apply(e.page, e.added, e.removed)
        redoStack.addLast(e)
        refreshHistory()
        return e.page
    }

    fun redo(): PageState? {
        val e = redoStack.removeLastOrNull() ?: return null
        apply(e.page, e.removed, e.added)
        undoStack.addLast(e)
        refreshHistory()
        return e.page
    }

    private fun refreshHistory() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    private fun apply(page: PageState, remove: List<Placed>, add: List<Placed>) {
        val region = RectF()
        val gone = remove.mapTo(HashSet()) { it.item.id }
        val next = if (gone.isEmpty()) ArrayList(page.items) else page.items.filterTo(ArrayList()) { it.id !in gone }
        remove.forEach { region.union(it.item.bounds) }
        val onTop = add.isNotEmpty() && add.first().index >= next.size
        add.sortedBy { it.index }.forEach {
            next.add(it.index.coerceIn(0, next.size), it.item)
            region.union(it.item.bounds)
        }
        page.items = next
        val appended = if (gone.isEmpty() && onTop) add.map { it.item } else null
        if (appended != null) page.sincePreview += appended
        touch(page)
        listener?.onPageChanged(page, appended, region)
        if (page.meta.endless && add.isNotEmpty()) makeRoom(page, RectF().also { r -> add.forEach { r.union(it.item.bounds) } }, shift = false)
    }

    /** Modifica un gruppo di elementi mantenendone la posizione nell'ordine di disegno. */
    fun replace(page: PageState, changes: Map<Long, List<PageItem>>) {
        val removed = ArrayList<Placed>()
        val added = ArrayList<Placed>()
        var shift = 0
        page.items.forEachIndexed { i, item ->
            val new = changes[item.id] ?: return@forEachIndexed
            removed += Placed(i, item)
            new.forEachIndexed { k, n -> added += Placed(i + shift + k, n) }
            shift += new.size - 1
        }
        commit(PageEdit(page, removed, added))
    }

    /** Modifica immediata senza cronologia, per i gesti continui come la gomma. */
    fun live(page: PageState, next: List<PageItem>, region: RectF) {
        if (page.unreadable) return
        page.items = next
        touch(page)
        listener?.onPageChanged(page, null, region)
    }

    /** Registra come unico passo di annulla tutto ciò che è cambiato rispetto a [before]. */
    fun record(page: PageState, before: List<PageItem>) {
        val after = page.items
        if (after === before) return
        val old = before.mapTo(HashSet()) { it.id }
        val new = after.mapTo(HashSet()) { it.id }
        val removed = before.mapIndexedNotNull { i, it -> if (it.id in new) null else Placed(i, it) }
        val added = after.mapIndexedNotNull { i, it -> if (it.id in old) null else Placed(i, it) }
        if (removed.isEmpty() && added.isEmpty()) return
        push(PageEdit(page, removed, added))
    }

    private fun push(edit: PageEdit) {
        undoStack.addLast(edit)
        if (undoStack.size > HISTORY) undoStack.removeFirst()
        redoStack.clear()
        refreshHistory()
    }

    private fun touch(page: PageState) {
        page.dirty = true
        metaDirty = true
        requestPreview(page)
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(800)
            save()
        }
    }

    /** Accoda subito la scrittura di tutto ciò che è cambiato. Sicuro da chiamare più volte. */
    fun save() {
        saveJob?.cancel()
        val changed = pages.filter { it.dirty && !it.unreadable }
        changed.forEach {
            it.dirty = false
            repo.savePage(id, it.id, it.items)
        }
        if (changed.isNotEmpty() || metaDirty) {
            metaDirty = false
            val latest = repo.get(id) ?: return
            base = latest.copy(
                title = title, pages = metas(), lastPage = currentPage, modified = System.currentTimeMillis(),
            )
            repo.save(base)
        }
    }

    private fun metas() = pages.map { p -> p.focus?.takeIf { p.meta.endless }?.let { p.meta.copy(focusX = it.x, focusY = it.y) } ?: p.meta }

    // ---- Foglio infinito ----

    /**
     * Allarga un foglio infinito se [box] è arrivato vicino a un bordo. A sinistra e in alto le coordinate
     * di tutto il contenuto cambiano: si fa solo con [shift], quando nessun gesto è in corso.
     */
    fun makeRoom(page: PageState, box: RectF, shift: Boolean) {
        val m = page.meta
        if (!m.endless || box.isEmpty) return
        fun extra(space: Float, side: Float) = if (space >= NEAR) 0f else minOf(GROWTH - minOf(space, 0f), PageMeta.MAX_SIDE - side).coerceAtLeast(0f)
        val step = m.template.period.coerceAtLeast(1f) * MM
        val right = extra(m.width - box.right, m.width)
        val bottom = extra(m.height - box.bottom, m.height)
        val left = if (shift) floor(extra(box.left, m.width + right) / step) * step else 0f
        val top = if (shift) floor(extra(box.top, m.height + bottom) / step) * step else 0f
        grow(page, left, top, right, bottom)
    }

    private fun grow(page: PageState, left: Float, top: Float, right: Float, bottom: Float) {
        if (left <= 0f && top <= 0f && right <= 0f && bottom <= 0f) return
        val was = SizeF(page.width, page.height)
        if (left > 0f || top > 0f) shift(page, left, top)
        page.meta = page.meta.copy(width = was.width + left + right, height = was.height + top + bottom)
        page.dirty = true
        page.preview = null
        page.sincePreview.clear()
        requestPreview(page, 0)
        layout()
        metaDirty = true
        listener?.onPageGrown(page, left, top, was)
        scheduleSave()
    }

    /** Sposta tutto il contenuto della pagina, cronologia compresa: annullare deve funzionare come prima. */
    private fun shift(page: PageState, dx: Float, dy: Float) {
        val m = Matrix().apply { setTranslate(dx, dy) }
        val moved = IdentityHashMap<PageItem, PageItem>()
        fun move(item: PageItem) = moved.getOrPut(item) { item.transformed(m, 1f, 0f) }
        fun move(list: List<Placed>) = list.map { Placed(it.index, move(it.item)) }
        page.items = page.items.map { move(it) }
        for (stack in listOf(undoStack, redoStack)) for (i in stack.indices) {
            val e = stack[i]
            if (e.page === page) stack[i] = PageEdit(page, move(e.removed), move(e.added))
        }
        page.tileX += dx
        page.tileY += dy
        page.focus?.offset(dx, dy)
    }

    /** Rende infinito il foglio, o lo ferma alla grandezza che ha. Le righe stampate restano sotto la scrittura. */
    fun setEndless(page: PageState, on: Boolean) {
        val m = page.meta
        if (m.endless == on || m.pdfAsset != null || !page.loaded || page.unreadable) return
        val template = if (on && !m.template.repeats) PaperTemplate.LINES else m.template
        page.meta = m.copy(endless = on, fromCorner = m.fromCorner || on, template = template)
        if (on && !m.fromCorner && (template == PaperTemplate.GRID5 || template == PaperTemplate.GRID4 || template == PaperTemplate.DOTS)) {
            val step = template.period * MM
            grow(page, step - (m.width % step) / 2, step - (m.height % step) / 2, 0f, 0f)
        }
        requestPreview(page, 0)
        structureChanged()
        listener?.onPageChanged(page, null, RectF(0f, 0f, page.width, page.height))
    }

    // ---- Struttura ----

    fun rename(value: String) {
        title = value.trim().ifBlank { str(R.string.untitled) }
        metaDirty = true
        save()
    }

    private fun structureChanged() {
        layout()
        metaDirty = true
        listener?.onStructureChanged()
        scheduleSave()
    }

    fun addPage(after: Int): Int {
        val like = pages.getOrNull(after)?.meta ?: pages.last().meta
        val page = PageState(
            if (like.endless) PageMeta.of(PageFormat.ENDLESS, like.template, like.tone)
            else PageMeta(
                newId(), like.width, like.height,
                if (like.pdfAsset != null) PaperTemplate.BLANK else like.template, like.tone, fromCorner = like.fromCorner,
            ),
        )
        page.loaded = true
        pages.add(after + 1, page)
        requestPreview(page, 0)
        structureChanged()
        return after + 1
    }

    fun insertPages(after: Int, metas: List<PageMeta>) {
        pages.addAll(after + 1, metas.map(::PageState))
        structureChanged()
    }

    fun duplicatePage(index: Int) {
        val src = pages[index]
        scope.launch {
            val items = if (src.loaded) src.items else repo.loadPage(id, src.id).orEmpty()
            val copy = PageState(src.meta.copy(id = newId(), bookmarked = false, heading = null, level = 0))
            copy.items = items.map { it.withNewId() }
            copy.loaded = true
            copy.dirty = true
            pages.add(pages.indexOf(src) + 1, copy)
            requestPreview(copy, 0)
            structureChanged()
        }
    }

    /** Toglie la pagina dal quaderno. Il file resta su disco, così [restorePage] può rimetterla. */
    fun removePage(index: Int): PageState? {
        if (pages.size <= 1) return null
        val page = pages[index]
        if (page.dirty && !page.unreadable) {
            page.dirty = false
            repo.savePage(id, page.id, page.items)
        }
        pages.removeAt(index)
        currentPage = currentPage.coerceIn(0, pages.size - 1)
        undoStack.removeAll { it.page === page }
        redoStack.removeAll { it.page === page }
        refreshHistory()
        structureChanged()
        return page
    }

    fun restorePage(index: Int, page: PageState) {
        pages.add(index.coerceIn(0, pages.size), page)
        structureChanged()
    }

    fun movePage(index: Int, to: Int) {
        if (to !in pages.indices) return
        val page = pages.removeAt(index)
        pages.add(to, page)
        structureChanged()
    }

    fun setPaper(targets: List<PageState>, template: PaperTemplate, tone: PaperTone) {
        targets.filter { it.meta.pdfAsset == null }.forEach { p ->
            // Un disegno che vale per una pagina sola non può riempire un foglio infinito.
            p.meta = p.meta.copy(template = if (p.meta.endless && !template.repeats) p.meta.template else template, tone = tone)
            requestPreview(p, 0)
            listener?.onPageChanged(p, null, RectF(0f, 0f, p.width, p.height))
        }
        metaDirty = true
        scheduleSave()
    }

    fun toggleBookmark(page: PageState) {
        page.meta = page.meta.copy(bookmarked = !page.meta.bookmarked)
        metaDirty = true
        scheduleSave()
    }

    /** Voce del sommario per [page]; null la toglie. */
    fun setHeading(page: PageState, heading: String?, level: Int = page.meta.level) {
        val text = heading?.trim()?.ifEmpty { null }
        page.meta = page.meta.copy(heading = text, level = if (text == null) 0 else level.coerceIn(0, MAX_LEVEL))
        metaDirty = true
        scheduleSave()
    }

    /** Contenuto di ogni pagina, caricando da disco quelle non ancora aperte. */
    suspend fun contents(page: PageState): List<PageItem> =
        if (page.loaded) page.items else repo.loadPage(id, page.id).orEmpty()

    /** Disegna la pagina; di un foglio infinito solo la parte scritta. [width] riceve la grandezza di ciò che si disegna. */
    suspend fun renderImage(page: PageState, tapes: Tapes = Tapes(), width: (RectF) -> Int): Bitmap {
        val items = contents(page)
        val meta = page.meta
        return withContext(Dispatchers.Default) {
            val area = used(meta, items)
            render(PageRenderer(assets), meta, items, width(area), tapes, area)
        }
    }

    /** Scarica dalla memoria le pagine più lontane da quelle visibili. */
    fun trim(visible: IntRange) {
        val loaded = pages.withIndex().filter { it.value.loaded && !it.value.dirty && it.value.hidden.isEmpty() }
        if (loaded.size <= MAX_LOADED) return
        val inHistory = (undoStack + redoStack).mapTo(HashSet()) { it.page }
        val middle = (visible.first + visible.last) / 2
        loaded.filter { it.index !in (visible.first - 3)..(visible.last + 3) && it.value !in inHistory && !it.value.unreadable }
            .sortedByDescending { kotlin.math.abs(it.index - middle) }
            .take(loaded.size - MAX_LOADED)
            .forEach {
                it.value.items = emptyList()
                it.value.sincePreview.clear()
                it.value.loaded = false
            }
    }

    /** Salva, aggiorna la copertina e libera le risorse. Dopo questa chiamata il documento non è più usabile. */
    fun close(appScope: CoroutineScope) {
        save()
        val saved = repo.get(id)
        if (saved?.lastPage != currentPage || saved.pages != metas()) repo.edit(id) { it.copy(lastPage = currentPage, pages = metas()) }
        listener = null
        scope.cancel()
        pdfText.close()
        val first = pages.firstOrNull()
        appScope.launch {
            if (first != null) runCatching { repo.saveThumb(id, renderImage(first) { PREVIEW_WIDTH }) }
            assets.close()
        }
    }

    /**
     * Aggiorna la copertina anche quando l'app passa in secondo piano: Android può chiuderla lì senza
     * avvisare e la miniatura non verrebbe mai scritta.
     */
    fun refreshCover(appScope: CoroutineScope) {
        val first = pages.firstOrNull() ?: return
        appScope.launch { runCatching { repo.saveThumb(id, renderImage(first) { PREVIEW_WIDTH }) } }
    }

    companion object {
        const val PAGE_GAP = 14f
        const val PREVIEW_WIDTH = 480
        /** Quante volte può rientrare una voce del sommario. */
        const val MAX_LEVEL = 2
        /** Quanto vicino al bordo bisogna scrivere perché un foglio infinito si allarghi, e di quanto. */
        private const val NEAR = 150f
        private const val GROWTH = 640f

        private fun full(meta: PageMeta) = RectF(0f, 0f, meta.width, meta.height)

        /** La parte da esportare: tutta la pagina o, in un foglio infinito, quella scritta con un po' di bordo. */
        fun used(meta: PageMeta, items: List<PageItem>): RectF {
            if (!meta.endless || items.isEmpty()) return full(meta)
            val box = RectF().also { r -> items.forEach { r.union(it.bounds) } }
            box.inset(-12f * MM, -12f * MM)
            return if (box.intersect(full(meta)) && box.width() > 1f && box.height() > 1f) box else full(meta)
        }

        private const val HISTORY = 200
        private const val MAX_LOADED = 24
        private const val MAX_PREVIEWS = 80
    }
}
