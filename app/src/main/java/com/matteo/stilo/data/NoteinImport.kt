package com.matteo.stilo.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Html
import android.util.Log
import com.matteo.stilo.ink.AssetStore
import com.matteo.stilo.ink.InkEngine
import com.matteo.stilo.ink.PageRenderer
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Importa le note di Notein dal suo backup: una nota per file `.in` (uno zip con un database SQLite,
 * i dati della nota e gli eventuali PDF) e le cartelle in `folder.tree`. I file si possono scegliere
 * uno per uno o dentro uno zip. Ogni nota diventa un quaderno con i tratti ancora modificabili.
 * Reimportare aggiorna i quaderni già importati, a meno che nel frattempo non siano stati
 * modificati in Stilo.
 */
class NoteinImport(private val context: Context, private val repo: Repository, private val scope: CoroutineScope) {

    data class State(val running: Boolean, val notes: Int, val current: String? = null, val summary: String? = null)

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state

    fun start(uris: List<Uri>) {
        if (_state.value?.running == true || uris.isEmpty()) return
        _state.value = State(true, 0)
        scope.launch(Dispatchers.IO) {
            val run = Run()
            val summary = try {
                run.go(uris)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Importazione interrotta", e)
                "L'importazione si è interrotta. Le note già importate restano in Stilo."
            }
            _state.value = State(false, run.done, summary = summary)
        }
    }

    fun dismiss() {
        if (_state.value?.running == false) _state.value = null
    }

    /**
     * Una volta sola: rimette in ordine le cartelle fatte dalla prima versione dell'importazione
     * ("Materia › 2025-2026" diventa una sottocartella, i doppioni confluiscono in una cartella).
     */
    fun repairOldFolders() {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(REPAIRED, false)) return
        scope.launch {
            repo.library.first { it.ready }
            if (_state.value?.running == true) return@launch
            for (step in FolderRepair.plan(repo.library.value.folders, ::newId)) {
                when (step) {
                    is FolderRepair.Save -> repo.saveFolder(step.folder)
                    is FolderRepair.Merge -> repo.mergeFolder(step.from, step.into)
                }
            }
            prefs.edit().putBoolean(REPAIRED, true).apply()
        }
    }

    private class NoteinFolder(val title: String, val parent: String?, val color: Int)

    private class PageRow(val spec: String?, val orientation: String?, val theme: String?, val unbounded: Boolean, val bookmarked: Boolean)

    private inner class Run {
        private val work = File(context.cacheDir, "notein-import").apply {
            deleteRecursively()
            mkdirs()
        }
        private var seq = 0
        private var added = 0
        private var updated = 0
        private var unchanged = 0
        private var failed = 0
        private var lossy = 0
        private val folders = HashMap<String, NoteinFolder>()

        /** Ogni quaderno visto in questa importazione, con la cartella di Notein in cui stava (null se fuori). */
        private val parents = HashMap<String, String?>()

        /** Quaderni scritti adesso (nuovi o aggiornati): seguono sempre la cartella di Notein. */
        private val fresh = HashSet<String>()
        private var foldersUsed = 0
        private var outside = 0
        private var lost = 0
        private var moved = 0

        val done get() = added + updated + unchanged

        suspend fun go(uris: List<Uri>): String {
            try {
                for (uri in uris) {
                    try {
                        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("File non leggibile")
                        input.use { scan(ZipInputStream(it.buffered())) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "File non importato", e)
                        failed++
                    }
                }
                placeFolders()
            } finally {
                work.deleteRecursively()
            }
            return summary()
        }

        /** Un archivio può essere una nota, l'albero delle cartelle o un contenitore di entrambi. */
        private suspend fun scan(zip: ZipInputStream) {
            val dir = File(work, "n${seq++}")
            var note = false
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val base = entry.name.substringAfterLast('/').substringAfterLast('\\')
                when {
                    base.endsWith(".in", ignoreCase = true) || base.equals("folder.tree", ignoreCase = true) ||
                        base.endsWith(".zip", ignoreCase = true) -> scan(ZipInputStream(KeepOpen(zip)))
                    base == "folder_tree.json" -> readFolders(zip.readBytes().decodeToString())
                    base.isNotEmpty() -> {
                        if (base == "note_meta.json") note = true
                        dir.mkdirs()
                        File(dir, File(base).name).outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            try {
                if (note) importNote(dir)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Nota non importata", e)
                failed++
            } finally {
                dir.deleteRecursively()
            }
        }

        private fun readFolders(text: String) {
            fun read(e: JsonObject) {
                val id = e.str("id") ?: return
                if (e.bool("inTrashBin") != true) {
                    folders[id] = NoteinFolder(e.str("title")?.trim()?.ifEmpty { null } ?: "Cartella", e.str("parentId"), e.int("coverColor") ?: 0)
                }
                (e["children"] as? JsonArray)?.forEach { (it as? JsonObject)?.let(::read) }
            }
            (runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonArray)?.forEach { (it as? JsonObject)?.let(::read) }
        }

        private suspend fun importNote(dir: File) {
            val meta = obj(File(dir, "note_meta.json").readText()) ?: throw IOException("Dati della nota illeggibili")
            val noteId = meta.str("id") ?: throw IOException("Nota senza id")
            val title = meta.str("title")?.trim()?.ifEmpty { null } ?: "Nota di Notein"
            _state.value = State(true, done, title)
            val id = stableId("note", noteId)
            val modified = meta.long("lastModificationTime") ?: 0L
            val folder = meta.str("parentId")?.trim()?.ifEmpty { null }
            val existing = repo.get(id)
            if (existing != null && existing.modified >= modified) {
                // Il contenuto non è cambiato, ma la cartella va sistemata lo stesso.
                parents[id] = folder
                unchanged++
                return
            }

            val source = dir.listFiles()?.firstOrNull {
                it.name.startsWith("note_database") && !it.name.endsWith("-wal") && !it.name.endsWith("-shm")
            } ?: throw IOException("Nota senza database")
            val dbFile = File(dir, "note.db")
            source.renameTo(dbFile)
            File(dir, source.name + "-wal").takeIf { it.exists() }?.renameTo(File(dir, "note.db-wal"))
            File(dir, source.name + "-shm").delete()

            val staging = File(work, "assets-$id").apply {
                deleteRecursively()
                mkdirs()
            }
            val note = Note(dir, staging, meta.bool("unboundedNote") == true)
            val pages = SQLiteDatabase.openDatabase(
                dbFile.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            ).use { note.read(it) }
            if (pages.isEmpty()) throw IOException("Nota senza pagine")
            if (note.lossy) lossy++

            val notebook = NotebookMeta(
                id = id,
                title = title,
                folderId = existing?.folderId,
                cover = Cover(5, CoverPattern.PREVIEW),
                created = meta.long("creationTime") ?: modified,
                modified = modified,
                favorite = meta.bool("favorite") == true,
                trashedAt = if (meta.bool("inTrashBin") == true) System.currentTimeMillis() else null,
                lastPage = note.savedPage.coerceIn(0, pages.size - 1),
                pages = pages.map { it.first },
            )
            repo.putImported(notebook, pages.map { it.first.id to it.second }, staging)
            parents[id] = folder
            fresh += id
            if (existing == null) added++ else updated++
            runCatching { thumbnail(id, pages[0].first, pages[0].second) }.onFailure { Log.w(TAG, "Copertina non creata", it) }
        }

        /**
         * Ricrea in Stilo l'albero delle cartelle di Notein e ci rimette i quaderni. Una cartella con lo
         * stesso nome di una già presente in Stilo, nello stesso posto, viene riusata invece di farne
         * un doppione. Le cartelle create da un'importazione precedente vengono aggiornate.
         */
        private fun placeFolders() {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val ours = folders.keys.associateBy { stableId("folder", it) }
            val done = HashMap<String, String>()

            fun exists(id: String) = repo.library.value.folders.any { it.id == id }

            fun resolve(nid: String, depth: Int): String? {
                done[nid]?.let { return it }
                val f = folders[nid] ?: return prefs.getString(nid, null)?.takeIf(::exists)
                val up = f.parent?.takeIf { depth < 16 && it != nid }?.let { resolve(it, depth + 1) }
                val sid = stableId("folder", nid)
                val all = repo.library.value.folders
                val tree = FolderTree(all)
                val same = all.firstOrNull {
                    it.id != sid && it.id !in ours && tree.parentOf(it.id)?.id == up && it.name.trim().equals(f.title, ignoreCase = true)
                }
                val target = if (same != null) {
                    if (all.any { it.id == sid }) repo.mergeFolder(sid, same.id)
                    same.id
                } else {
                    val old = all.firstOrNull { it.id == sid }
                    val color = old?.color ?: colorFor(f.color, up?.let { u -> all.firstOrNull { it.id == u }?.color })
                    if (old == null || old.name != f.title || old.parentId != up) repo.saveFolder(Folder(sid, f.title, color, up))
                    sid
                }
                done[nid] = target
                prefs.edit().putString(nid, target).apply()
                return target
            }

            // Anche le cartelle nate da un'importazione precedente si sistemano, se ora so dove vanno.
            repo.library.value.folders.mapNotNull { ours[it.id] }.forEach { resolve(it, 0) }

            val used = HashSet<String>()
            for ((notebook, parent) in parents) {
                val note = repo.get(notebook) ?: continue
                val target = parent?.let { resolve(it, 0) }
                when {
                    parent == null -> outside++
                    target == null -> lost++
                    else -> used += target
                }
                val current = note.folderId
                val untouched = notebook in fresh || current == null || !exists(current) ||
                    (parent != null && current == stableId("folder", parent))
                val wanted = when {
                    parent == null -> null
                    target != null -> target
                    else -> current?.takeIf(::exists)
                }
                if (untouched && current != wanted) {
                    repo.edit(notebook) { it.copy(folderId = wanted) }
                    if (notebook !in fresh) moved++
                }
            }
            foldersUsed = used.size
        }

        /** Il colore di Notein più vicino tra quelli di Stilo; quello neutro di serie prende il colore della cartella madre. */
        private fun colorFor(argb: Int, parent: Int?): Int {
            val r = argb shr 16 and 0xFF
            val g = argb shr 8 and 0xFF
            val b = argb and 0xFF
            val neutral = maxOf(r, g, b) - minOf(r, g, b) < 24
            return if (neutral && parent != null) parent else nearestCloth(argb)
        }

        private fun summary(): String {
            val lines = ArrayList<String>()
            if (done == 0) {
                if (folders.isNotEmpty() && failed == 0) {
                    lines += if (moved > 0) "Ho sistemato le cartelle di Notein e rimesso a posto ${count(moved, "quaderno", "quaderni")}."
                    else "Ho sistemato le cartelle di Notein."
                    return lines.joinToString("\n")
                }
                return if (failed > 0) {
                    "Non sono riuscito a leggere i file scelti. Scegli i file .in della cartella di backup di Notein."
                } else {
                    "Nei file scelti non ci sono note di Notein. Scegli i file .in della cartella di backup di Notein su Google Drive."
                }
            }
            val written = added + updated
            if (written > 0) {
                val notes = if (written == 1) "Importata 1 nota" else "Importate $written note"
                lines += notes + when (foldersUsed) {
                    0 -> "."
                    1 -> ", in 1 cartella."
                    else -> ", in $foldersUsed cartelle."
                }
            }
            if (updated > 0) lines += if (updated == 1) "1 era già in Stilo ed è stata aggiornata." else "$updated erano già in Stilo e sono state aggiornate."
            if (unchanged > 0) {
                lines += if (unchanged == 1) "1 nota era già in Stilo e non è cambiata." else "$unchanged note erano già in Stilo e non sono cambiate."
            }
            if (moved > 0) lines += if (moved == 1) "1 quaderno è tornato nella sua cartella." else "$moved quaderni sono tornati nelle loro cartelle."
            if (outside > 0) {
                lines += if (outside == 1) "1 nota non era in nessuna cartella neanche in Notein: la trovi in Tutte le note."
                else "$outside note non erano in nessuna cartella neanche in Notein: le trovi in Tutte le note."
            }
            if (lost > 0) {
                lines += if (folders.isEmpty()) {
                    "${count(lost, "nota era", "note erano")} in una cartella, ma non hai scelto il file folder.tree: " +
                        "importa di nuovo scegliendo anche quello e tornano al loro posto, senza doppioni."
                } else {
                    "${count(lost, "nota era", "note erano")} in cartelle che nel backup non ci sono più (forse nel cestino di Notein): " +
                        "le trovi in Tutte le note."
                }
            }
            if (failed > 0) lines += if (failed == 1) "1 file non sono riuscito a leggerlo." else "$failed file non sono riuscito a leggerli."
            if (lossy > 0) {
                lines += (if (lossy == 1) "In 1 nota" else "In $lossy note") +
                    " c'erano elementi che Stilo non sa ancora mostrare (tabelle, audio, citazioni): il resto è stato importato."
            }
            return lines.joinToString("\n")
        }

        private fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

        private fun thumbnail(id: String, page: PageMeta, items: List<PageItem>) {
            val store = AssetStore(repo.assetsDir(id))
            try {
                val k = THUMB_WIDTH / page.width
                val bmp = Bitmap.createBitmap(THUMB_WIDTH, (page.height * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                canvas.scale(k, k)
                val renderer = PageRenderer(store)
                renderer.drawPaper(canvas, page, RectF(0f, 0f, page.width, page.height))
                if (page.pdfAsset != null) store.drawPdf(page, bmp, Matrix().apply { setScale(k, k) })
                renderer.drawItems(canvas, page, items, null)
                repo.saveThumb(id, bmp)
            } finally {
                store.close()
            }
        }
    }

    /** Lettura del database di una nota. */
    private class Note(private val dir: File, private val staging: File, private val unboundedNote: Boolean) {
        var lossy = false
        var savedPage = 0
        private val pdfs = HashMap<String, Pair<String, List<Pair<Int, Int>>>?>()
        private var assetCount = 0

        fun read(db: SQLiteDatabase): List<Pair<PageMeta, List<PageItem>>> {
            var order: List<String> = emptyList()
            var defaultPage: String? = null
            db.rawQuery("select page_list, saved_page_index, default_page_id from NoteContentEntity limit 1", null).use { c ->
                if (c.moveToFirst()) {
                    order = (runCatching { Json.parseToJsonElement(c.getString(0) ?: "[]") }.getOrNull() as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
                    savedPage = c.getInt(1)
                    defaultPage = c.getString(2)
                }
            }
            val pageCols = columns(db, "PageEntity")
            val bookmark = if ("is_bookmarked" in pageCols) "is_bookmarked" else "0"
            val rows = LinkedHashMap<String, PageRow>()
            db.rawQuery(
                "select id, paper_spec, page_orientation, paper_theme, unbounded, $bookmark from PageEntity " +
                    "where is_in_trash_bin = 0 order by creation_time",
                null,
            ).use { c ->
                while (c.moveToNext()) {
                    rows[c.getString(0)] = PageRow(c.getString(1), c.getString(2), c.getString(3), c.getInt(4) != 0, c.getInt(5) != 0)
                }
            }
            val ids = order.filter { it in rows }.ifEmpty { rows.keys.filter { it != defaultPage } }
            val hidden = HashSet<String>()
            if (columns(db, "PageLayerEntity").isNotEmpty()) {
                db.rawQuery("select id from PageLayerEntity where visible = 0", null).use { c -> while (c.moveToNext()) hidden += c.getString(0) }
            }
            for (table in UNSUPPORTED) {
                if (columns(db, table).isNotEmpty() && count(db, table) > 0) lossy = true
            }
            return ids.map { page(db, it, rows.getValue(it), hidden) }
        }

        private fun page(db: SQLiteDatabase, id: String, row: PageRow, hidden: Set<String>): Pair<PageMeta, List<PageItem>> {
            val theme = obj(row.theme)
            val spec = obj(row.spec)
            val specW = spec?.float("width")?.takeIf { it > 0f } ?: A4_W
            val specH = spec?.float("height")?.takeIf { it > 0f } ?: A4_H
            var meta: PageMeta? = null
            var k = PT
            if (theme?.str("type")?.endsWith("PdfPaperTheme") == true) {
                val num = theme.int("pageNum") ?: 0
                val pdf = pdf((theme["pdfInfo"] as? JsonObject)?.str("pdfPath").orEmpty())
                val size = pdf?.second?.getOrNull(num)
                if (pdf != null && size != null) {
                    val w = if (size.first > size.second) 842f else 595f
                    meta = PageMeta(stableId("page", id), w, w * size.second / size.first.coerceAtLeast(1), PaperTemplate.BLANK, PaperTone.WHITE, pdf.first, num, row.bookmarked)
                    k = w / specW
                } else {
                    lossy = true
                }
            }
            if (meta == null) {
                val style = theme?.get("paperStyle") as? JsonObject
                var w = style?.float("paperWidth")?.takeIf { it > 0f } ?: specW
                var h = style?.float("paperHeight")?.takeIf { it > 0f } ?: specH
                if (row.orientation == "HORIZONTAL" && w < h) w = h.also { h = w }
                meta = PageMeta(stableId("page", id), w * PT, h * PT, template(theme), tone(theme), bookmarked = row.bookmarked)
            }
            var items = items(db, id, k, hidden)
            if ((row.unbounded || unboundedNote) && items.isNotEmpty()) {
                // Foglio infinito: la pagina si allarga fino a contenere tutto.
                val u = RectF().also { r -> items.forEach { r.union(it.bounds) } }
                val dx = if (u.left < 0f) -u.left + MARGIN else 0f
                val dy = if (u.top < 0f) -u.top + MARGIN else 0f
                if (dx != 0f || dy != 0f) {
                    val m = Matrix().apply { setTranslate(dx, dy) }
                    items = items.map { it.transformed(m, 1f, 0f) }
                }
                meta = meta.copy(width = maxOf(meta.width, u.right + dx + MARGIN), height = maxOf(meta.height, u.bottom + dy + MARGIN))
            }
            return meta to items
        }

        private fun items(db: SQLiteDatabase, page: String, k: Float, hidden: Set<String>): List<PageItem> {
            val out = ArrayList<Pair<Long, PageItem>>()
            val args = arrayOf(page)
            val strokeCols = columns(db, "StrokeEntity")
            if (strokeCols.isNotEmpty()) {
                val blob = if ("ink_stroke_blob" in strokeCols) "ink_stroke_blob" else "NULL"
                db.rawQuery("select layer_id, creation_time, record_json, $blob from StrokeEntity where page_id = ?", args).use { c ->
                    while (c.moveToNext()) {
                        if (c.getString(0) in hidden) continue
                        val stroke = when {
                            !c.isNull(3) -> fromBlob(c.getBlob(3), k)
                            !c.isNull(2) -> fromRecord(c.getString(2), k)
                            else -> null
                        }
                        if (stroke != null) out += c.getLong(1) to stroke else lossy = true
                    }
                }
            }
            if (columns(db, "ShapeEntity").isNotEmpty()) {
                db.rawQuery("select layer_id, creation_time, type, color, width, points from ShapeEntity where page_id = ?", args).use { c ->
                    while (c.moveToNext()) {
                        if (c.getString(0) in hidden) continue
                        val shape = shape(c.getInt(2), c.getInt(3), c.getFloat(4), c.getString(5), k)
                        if (shape != null) out += c.getLong(1) to shape else lossy = true
                    }
                }
            }
            if (columns(db, "TextBoxEntity").isNotEmpty()) {
                db.rawQuery(
                    "select layer_id, creation_time, text, text_size, box_width, left, top, default_text_color from TextBoxEntity where page_id = ?", args,
                ).use { c ->
                    while (c.moveToNext()) {
                        if (c.getString(0) in hidden) continue
                        text(c.getString(2), c.getFloat(3), c.getFloat(4), c.getFloat(5), c.getFloat(6), c.getInt(7), k)?.let { out += c.getLong(1) to it }
                    }
                }
            }
            if (columns(db, "ImageEntity").isNotEmpty()) {
                db.rawQuery("select layer_id, creation_time, uri, left, top, right, bottom, rotation from ImageEntity where page_id = ?", args).use { c ->
                    while (c.moveToNext()) {
                        if (c.getString(0) in hidden) continue
                        val image = image(c.getString(2), c.getFloat(3), c.getFloat(4), c.getFloat(5), c.getFloat(6), c.getFloat(7), k)
                        if (image != null) out += c.getLong(1) to image else lossy = true
                    }
                }
            }
            out.sortBy { it.first }
            return out.map { it.second }
        }

        private fun fromBlob(blob: ByteArray, k: Float): InkStroke? {
            val s = NoteinFormat.parseStroke(blob) ?: return null
            return ink(kindOf(s.brush), s.color, s.width, s.xy, s.times, s.pressures, k)
        }

        private fun fromRecord(text: String, k: Float): InkStroke? {
            val r = obj(text) ?: return null
            val points = r["points"] as? JsonArray ?: return null
            val xy = FloatArray(points.size * 2)
            val pressures = FloatArray(points.size)
            points.forEachIndexed { i, p ->
                val o = p as? JsonObject ?: return null
                xy[i * 2] = o.float("x") ?: return null
                xy[i * 2 + 1] = o.float("y") ?: return null
                pressures[i] = o.float("p") ?: 0.5f
            }
            val kind = if (r.int("type") == 9) PenKind.HIGHLIGHTER else PenKind.BALL
            return ink(kind, r.int("color") ?: BLACK, r.float("width") ?: 2f, xy, null, pressures, k)
        }

        private fun ink(kind: PenKind, color: Int, width: Float, xy: FloatArray, times: FloatArray?, pressures: FloatArray?, k: Float): InkStroke? {
            val n = xy.size / 2
            if (n == 0) return null
            val c = if (kind == PenKind.HIGHLIGHTER) color and 0x00FFFFFF or (InkEngine.HIGHLIGHT_ALPHA shl 24) else color
            fun build(t: FloatArray?, p: FloatArray?): InkStroke {
                val pts = FloatArray(n * InkStroke.STRIDE)
                var last = 0f
                for (i in 0 until n) {
                    pts[i * 4] = xy[i * 2] * k
                    pts[i * 4 + 1] = xy[i * 2 + 1] * k
                    last = maxOf(last, t?.get(i) ?: (i * 6f))
                    pts[i * 4 + 2] = last
                    pts[i * 4 + 3] = p?.get(i)?.coerceIn(0f, 1f) ?: -1f
                }
                return InkStroke(newItemId(), kind, c, (width * k).coerceAtLeast(0.3f), sensitivity(kind), 3, 0f, pts)
            }
            // Il tratto si ricostruisce subito: se i dati non piacciono al motore d'inchiostro meglio saperlo qui.
            return runCatching { build(times, pressures).also { it.bounds } }.getOrNull()
                ?: runCatching { build(null, null).also { it.bounds } }.getOrNull()
        }

        private fun shape(type: Int, color: Int, width: Float, points: String?, k: Float): InkStroke? {
            val list = runCatching { Json.parseToJsonElement(points ?: return null) }.getOrNull() as? JsonArray ?: return null
            val raw = FloatArray(list.size * 2)
            list.forEachIndexed { i, p ->
                val o = p as? JsonObject ?: return null
                raw[i * 2] = (o.float("x") ?: return null) * k
                raw[i * 2 + 1] = (o.float("y") ?: return null) * k
            }
            val ellipse = if (type == SHAPE_ELLIPSE) NoteinFormat.ellipse(raw) else null
            val xy = ellipse ?: raw
            val n = xy.size / 2
            if (n < 2) return null
            val pts = FloatArray(n * InkStroke.STRIDE)
            for (i in 0 until n) {
                pts[i * 4] = xy[i * 2]
                pts[i * 4 + 1] = xy[i * 2 + 1]
                pts[i * 4 + 3] = -1f
            }
            val stroke = InkStroke(
                newItemId(), PenKind.BALL, color, (width * k).coerceAtLeast(0.3f), sensitivity(PenKind.BALL), 3, 0f, pts,
                shape = true, closed = ellipse != null || (type in SHAPE_POLYGONS && n >= 3),
            )
            return runCatching { stroke.also { it.bounds } }.getOrNull()
        }

        private fun text(html: String?, size: Float, boxWidth: Float, left: Float, top: Float, fallback: Int, k: Float): TextItem? {
            if (html.isNullOrBlank()) return null
            val clean = html.replace(STYLE, "")
            val text = Html.fromHtml(clean, Html.FROM_HTML_MODE_COMPACT).toString().trim()
            if (text.isEmpty()) return null
            val color = COLOR.find(clean)?.groupValues?.get(1)?.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() } ?: fallback
            return TextItem(newItemId(), text, left * k, top * k, (boxWidth * k).coerceAtLeast(24f), (size * k).coerceAtLeast(4f), color)
        }

        private fun image(uri: String?, left: Float, top: Float, right: Float, bottom: Float, rotation: Float, k: Float): ImageItem? {
            val base = uri?.substringAfterLast('/')?.takeIf { it.isNotEmpty() } ?: return null
            val file = dir.listFiles()?.firstOrNull { it.name == base || it.name.endsWith("_$base") } ?: return null
            val ext = base.substringAfterLast('.', "png").lowercase().take(5)
            val name = "notein-${assetCount++}.$ext"
            file.copyTo(File(staging, name), overwrite = true)
            return ImageItem(newItemId(), name, (left + right) / 2 * k, (top + bottom) / 2 * k, (right - left) * k, (bottom - top) * k, rotation)
        }

        /** Il PDF di una pagina, copiato una volta sola tra gli allegati, con le misure delle sue pagine. */
        private fun pdf(path: String): Pair<String, List<Pair<Int, Int>>>? = pdfs.getOrPut(path) {
            val base = File(path).name
            val candidates = dir.listFiles()?.filter { it.name.startsWith("note_pdf_") }.orEmpty()
            val file = candidates.firstOrNull { it.name == "note_pdf_$base" }
                ?: candidates.firstOrNull { base.isNotEmpty() && it.name.endsWith(base) }
                ?: candidates.singleOrNull()
                ?: return@getOrPut null
            val name = "notein-${assetCount++}.pdf"
            val target = File(staging, name)
            file.copyTo(target, overwrite = true)
            val sizes = runCatching {
                ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { r -> (0 until r.pageCount).map { i -> r.openPage(i).use { it.width to it.height } } }
                }
            }.getOrNull() ?: return@getOrPut null
            name to sizes
        }

        private fun template(theme: JsonObject?): PaperTemplate {
            val style = theme?.get("paperStyle") as? JsonObject ?: return PaperTemplate.BLANK
            val type = style.str("type").orEmpty()
            return when {
                "Square" in type || "Grid" in type -> if ((style.float("requiredItemSpace") ?: 30f) < 27f) PaperTemplate.GRID4 else PaperTemplate.GRID5
                "Dot" in type -> PaperTemplate.DOTS
                "Cornell" in type -> PaperTemplate.CORNELL
                "Music" in type || "Staff" in type -> PaperTemplate.MUSIC
                "Line" in type -> PaperTemplate.LINES
                else -> PaperTemplate.BLANK
            }
        }

        private fun tone(theme: JsonObject?): PaperTone {
            val color = (theme?.get("baseTheme") as? JsonObject)?.int("color") ?: return PaperTone.WHITE
            val r = color shr 16 and 0xFF
            val g = color shr 8 and 0xFF
            val b = color and 0xFF
            val light = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            return when {
                light < 0.35f -> PaperTone.NIGHT
                r - b > 12 && light > 0.8f -> PaperTone.IVORY
                else -> PaperTone.WHITE
            }
        }
    }

    /** Uno zip dentro uno zip: chiudere quello interno non deve chiudere quello esterno. */
    private class KeepOpen(input: InputStream) : FilterInputStream(input) {
        override fun close() = Unit
    }

    companion object {
        private const val TAG = "Stilo"

        /** Da cartella di Notein a cartella di Stilo, per chi reimporta senza folder.tree. */
        private const val PREFS = "notein"
        private const val REPAIRED = "cartelle-sistemate-1"

        /** Notein misura l'A4 1240 x 1754: da lì ai punti di Stilo (595 x 842). */
        private const val A4_W = 1240f
        private const val A4_H = 1754f
        private const val PT = 595f / A4_W
        private const val MARGIN = 20f
        /** Forme di Notein: 0 spezzata, 1 triangolo, 3 rettangolo, 6 ellisse (4 punti sugli assi), 7 e 19 linee. */
        private const val SHAPE_ELLIPSE = 6
        private val SHAPE_POLYGONS = setOf(1, 2, 3, 4, 5)
        private const val THUMB_WIDTH = 480
        private const val BLACK = 0xFF000000.toInt()
        private val UNSUPPORTED = listOf("QuoteEntity", "TableBlockEntity", "GlyphEntity", "AudioFileEntity", "HyperLinkEntity", "CommentEntity")
        private val STYLE = Regex("(?is)<style.*?</style>")
        private val COLOR = Regex("""color:\s*#([0-9a-fA-F]{6})""")

        /** Gli stessi colori delle copertine dell'interfaccia (Cloths). */
        private val CLOTHS = intArrayOf(
            0xFF2C47B8.toInt(), 0xFF1F7A74.toInt(), 0xFF2F6B4A.toInt(), 0xFFCB8C1C.toInt(), 0xFFC1553B.toInt(),
            0xFF3F4A60.toInt(), 0xFF8C2F45.toInt(), 0xFF6C4590.toInt(), 0xFFD58CA0.toInt(), 0xFFC9B68F.toInt(),
        )

        /** Stesso elemento di Notein, stesso id in Stilo: reimportare aggiorna invece di duplicare. */
        fun stableId(kind: String, id: String): String = UUID.nameUUIDFromBytes("notein:$kind:$id".toByteArray()).toString()

        private fun nearestCloth(color: Int): Int = CLOTHS.indices.minBy { i ->
            val c = CLOTHS[i]
            val dr = (c shr 16 and 0xFF) - (color shr 16 and 0xFF)
            val dg = (c shr 8 and 0xFF) - (color shr 8 and 0xFF)
            val db = (c and 0xFF) - (color and 0xFF)
            dr * dr + dg * dg + db * db
        }

        private fun kindOf(brush: String): PenKind {
            val b = brush.lowercase()
            return when {
                "highlight" in b -> PenKind.HIGHLIGHTER
                "pencil" in b -> PenKind.PENCIL
                "fountain" in b || "calligraph" in b -> PenKind.FOUNTAIN
                "brush" in b -> PenKind.BRUSH
                else -> PenKind.BALL
            }
        }

        private fun sensitivity(kind: PenKind) = when (kind) {
            PenKind.FOUNTAIN -> 6
            PenKind.BALL -> 3
            PenKind.BRUSH -> 8
            PenKind.PENCIL -> 4
            PenKind.HIGHLIGHTER -> 0
        }

        private fun columns(db: SQLiteDatabase, table: String): Set<String> =
            db.rawQuery("pragma table_info(`$table`)", null).use { c ->
                val out = HashSet<String>()
                while (c.moveToNext()) out += c.getString(1)
                out
            }

        private fun count(db: SQLiteDatabase, table: String): Long =
            db.rawQuery("select count(*) from `$table`", null).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }

        private fun obj(text: String?): JsonObject? =
            text?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() as? JsonObject }

        private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.float(key: String) = (this[key] as? JsonPrimitive)?.floatOrNull
        private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
        private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.longOrNull
        private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}
