package com.matteo.stilo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import com.matteo.stilo.R
import com.matteo.stilo.str

data class Library(
    val notebooks: List<NotebookMeta> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val ready: Boolean = false,
)

fun newId(): String = UUID.randomUUID().toString()

/**
 * Archivio su file. Ogni quaderno è una cartella autonoma (meta.json, pages/, assets/): backup,
 * duplicazione e ripristino si riducono a copiare file.
 */
class Repository(private val context: Context, private val scope: CoroutineScope) {
    private val root = File(context.filesDir, "library")
    private val notebooksDir = File(root, "notebooks")
    private val foldersFile = File(root, "folders.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val folderList = ListSerializer(Folder.serializer())

    /** Letture e scritture passano tutte da qui, in ordine: nessuna corsa tra chiudi e riapri. */
    private val io = Dispatchers.IO.limitedParallelism(1)

    private val _library = MutableStateFlow(Library())
    val library: StateFlow<Library> = _library

    /** Contatore per quaderno: cambia quando la sua miniatura viene riscritta. */
    private val _thumbs = MutableStateFlow<Map<String, Int>>(emptyMap())
    val thumbs: StateFlow<Map<String, Int>> = _thumbs

    init {
        scope.launch(io) { reload() }
    }

    private fun reload() {
        notebooksDir.mkdirs()
        val folders = runCatching {
            json.decodeFromString(folderList, AtomicFile(foldersFile).readFully().decodeToString())
        }.getOrDefault(emptyList())
        val books = notebooksDir.listFiles().orEmpty().mapNotNull { dir ->
            runCatching {
                val text = AtomicFile(File(dir, "meta.json")).readFully().decodeToString()
                json.decodeFromString(NotebookMeta.serializer(), text)
            }.onFailure { Log.w("Stilo", "Quaderno illeggibile: ${dir.name}", it) }.getOrNull()
        }
        val limit = System.currentTimeMillis() - TRASH_DAYS * 86_400_000L
        val (expired, kept) = books.partition { it.trashedAt != null && it.trashedAt < limit }
        expired.forEach { dir(it.id).deleteRecursively() }
        _library.value = Library(kept, folders, ready = true)
    }

    fun dir(id: String) = File(notebooksDir, id)
    fun assetsDir(id: String) = File(dir(id), "assets").apply { mkdirs() }
    private fun thumbFile(id: String) = File(dir(id), "thumb.webp")
    private fun pageFile(notebook: String, page: String) = File(File(dir(notebook), "pages"), "$page.ink")

    private fun write(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val atomic = AtomicFile(file)
        val out = atomic.startWrite()
        try {
            out.write(bytes)
            atomic.finishWrite(out)
        } catch (e: IOException) {
            atomic.failWrite(out)
            Log.e("Stilo", "Scrittura non riuscita: ${file.name}", e)
        }
    }

    private fun writeMeta(meta: NotebookMeta) =
        write(File(dir(meta.id), "meta.json"), json.encodeToString(NotebookMeta.serializer(), meta).toByteArray())

    // ---- Quaderni ----

    fun get(id: String): NotebookMeta? = _library.value.notebooks.firstOrNull { it.id == id }

    fun save(meta: NotebookMeta) {
        _library.update { lib ->
            val exists = lib.notebooks.any { it.id == meta.id }
            lib.copy(
                notebooks = if (exists) lib.notebooks.map { if (it.id == meta.id) meta else it } else lib.notebooks + meta,
            )
        }
        scope.launch(io) { writeMeta(meta) }
    }

    fun edit(id: String, change: (NotebookMeta) -> NotebookMeta) {
        get(id)?.let { save(change(it)) }
    }

    fun create(
        title: String,
        folderId: String?,
        cover: Cover,
        template: PaperTemplate,
        tone: PaperTone,
        format: PageFormat,
    ): NotebookMeta {
        val now = System.currentTimeMillis()
        val page = PageMeta(newId(), format.w, format.h, template, tone)
        return NotebookMeta(newId(), title, folderId, cover, now, now, pages = listOf(page)).also(::save)
    }

    fun deleteForever(id: String) {
        _library.update { it.copy(notebooks = it.notebooks.filterNot { n -> n.id == id }) }
        scope.launch(io) { dir(id).deleteRecursively() }
    }

    suspend fun duplicate(id: String): NotebookMeta? = withContext(io) {
        val src = get(id) ?: return@withContext null
        val now = System.currentTimeMillis()
        val copy = src.copy(id = newId(), title = str(R.string.copy_title, src.title), created = now, modified = now, favorite = false)
        dir(id).copyRecursively(dir(copy.id), overwrite = true)
        writeMeta(copy)
        _library.update { it.copy(notebooks = it.notebooks + copy) }
        copy
    }

    // ---- Cartelle ----

    fun saveFolder(folder: Folder) = updateFolders { list ->
        if (list.any { it.id == folder.id }) list.map { if (it.id == folder.id) folder else it } else list + folder
    }

    /** Elimina solo la cartella: quaderni e sottocartelle passano alla cartella che la conteneva (o in cima). */
    fun deleteFolder(id: String) = mergeFolder(id, FolderTree(_library.value.folders).parentOf(id)?.id)

    /** Sposta quaderni e sottocartelle di [from] in [into] e poi elimina [from]. */
    fun mergeFolder(from: String, into: String?) {
        if (from == into) return
        _library.value.notebooks.filter { it.folderId == from }.forEach { save(it.copy(folderId = into)) }
        updateFolders { list -> list.filterNot { it.id == from }.map { if (it.parentId == from) it.copy(parentId = into) else it } }
    }

    private fun updateFolders(change: (List<Folder>) -> List<Folder>) {
        _library.update { it.copy(folders = change(it.folders)) }
        val snapshot = _library.value.folders
        scope.launch(io) { write(foldersFile, json.encodeToString(folderList, snapshot).toByteArray()) }
    }

    // ---- Pagine ----

    /** Restituisce null se la pagina esiste ma non è leggibile: in quel caso non va sovrascritta. */
    suspend fun loadPage(notebook: String, page: String): List<PageItem>? {
        return withContext(Dispatchers.Default) {
            try {
                val bytes = withContext(io) { AtomicFile(pageFile(notebook, page)).readFully() }
                PageCodec.decode(bytes).onEach { it.bounds }
            } catch (_: FileNotFoundException) {
                emptyList() // pagina nuova, mai scritta
            } catch (e: Exception) {
                Log.e("Stilo", "Pagina $page illeggibile", e)
                null
            }
        }
    }

    fun savePage(notebook: String, page: String, items: List<PageItem>) {
        scope.launch(io) {
            if (dir(notebook).exists()) write(pageFile(notebook, page), PageCodec.encode(items))
        }
    }

    /** Quando è stata salvata ogni pagina scritta dei quaderni [books], con chiave "quaderno/pagina". */
    suspend fun pageStamps(books: List<NotebookMeta>): Map<String, Long> = withContext(io) {
        val out = LinkedHashMap<String, Long>()
        for (b in books) for (p in b.pages) {
            val f = pageFile(b.id, p.id)
            if (f.exists()) out["${b.id}/${p.id}"] = f.lastModified()
        }
        out
    }

    fun saveThumb(notebook: String, bitmap: Bitmap) {
        scope.launch(io) {
            if (!dir(notebook).exists()) return@launch
            val out = ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
            bitmap.compress(format, 85, out)
            write(thumbFile(notebook), out.toByteArray())
            _thumbs.update { it + (notebook to (it[notebook] ?: 0) + 1) }
        }
    }

    suspend fun loadThumb(id: String): Bitmap? = withContext(io) {
        thumbFile(id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    }

    // ---- Importazione ----

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    private fun copyIn(uri: Uri, target: File) {
        val inp = context.contentResolver.openInputStream(uri) ?: throw IOException("Impossibile aprire il file")
        inp.use { target.outputStream().use(it::copyTo) }
    }

    suspend fun importPdf(uri: Uri, folderId: String?): NotebookMeta = withContext(Dispatchers.IO) {
        val id = newId()
        val asset = "doc-${System.currentTimeMillis()}.pdf"
        val file = File(assetsDir(id), asset)
        try {
            copyIn(uri, file)
            val pages = pdfPages(file, asset)
            val now = System.currentTimeMillis()
            val name = displayName(uri)?.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")?.ifBlank { null }
            NotebookMeta(
                id, name ?: str(R.string.pdf_document), folderId, Cover(5, CoverPattern.PREVIEW), now, now, pages = pages,
            ).also(::save)
        } catch (e: Exception) {
            dir(id).deleteRecursively()
            throw e
        }
    }

    suspend fun importPdfPages(uri: Uri, notebook: String): List<PageMeta> = withContext(Dispatchers.IO) {
        val asset = "doc-${System.currentTimeMillis()}.pdf"
        val file = File(assetsDir(notebook), asset)
        try {
            copyIn(uri, file)
            pdfPages(file, asset)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    private fun pdfPages(file: File, asset: String): List<PageMeta> =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                if (pdf.pageCount == 0) throw IOException("Il PDF non contiene pagine")
                (0 until pdf.pageCount).map { i ->
                    pdf.openPage(i).use { p ->
                        // Stessa larghezza dei nostri fogli, così gli spessori di penna restano coerenti.
                        val w = if (p.width > p.height) 842f else 595f
                        PageMeta(
                            newId(), w, w * p.height / p.width.coerceAtLeast(1),
                            PaperTemplate.BLANK, PaperTone.WHITE, asset, i,
                        )
                    }
                }
            }
        }

    /** Copia un'immagine negli allegati del quaderno, ridotta a una risoluzione ragionevole. */
    suspend fun importImage(uri: Uri, notebook: String): Triple<String, Int, Int> = withContext(Dispatchers.IO) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val k = 2400f / maxOf(info.size.width, info.size.height)
            if (k < 1f) {
                decoder.setTargetSize(
                    (info.size.width * k).toInt().coerceAtLeast(1),
                    (info.size.height * k).toInt().coerceAtLeast(1),
                )
            }
        }
        val png = bmp.hasAlpha()
        val name = "img-${System.currentTimeMillis()}.${if (png) "png" else "jpg"}"
        File(assetsDir(notebook), name).outputStream().use {
            bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it)
        }
        Triple(name, bmp.width, bmp.height)
    }

    /**
     * Scrive per intero un quaderno importato da un'altra app, sostituendo quello con lo stesso id.
     * [assets] è la cartella degli allegati già pronta: viene spostata dentro il quaderno.
     */
    suspend fun putImported(meta: NotebookMeta, pages: List<Pair<String, List<PageItem>>>, assets: File) = withContext(io) {
        val target = dir(meta.id)
        target.deleteRecursively()
        target.mkdirs()
        if (assets.exists()) {
            val dest = File(target, "assets")
            if (!assets.renameTo(dest)) {
                assets.copyRecursively(dest, overwrite = true)
                assets.deleteRecursively()
            }
        }
        for ((page, items) in pages) write(pageFile(meta.id, page), PageCodec.encode(items))
        writeMeta(meta)
        _library.update { lib -> lib.copy(notebooks = lib.notebooks.filterNot { it.id == meta.id } + meta) }
    }

    // ---- Backup ----

    suspend fun backup(target: Uri) = withContext(io) {
        writeBackup(context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("Impossibile scrivere il file"))
    }

    /** Scrive l'archivio completo in [out] e lo chiude. */
    suspend fun backup(out: OutputStream) = withContext(io) { writeBackup(out) }

    /** Quando è cambiato qualcosa per l'ultima volta (anche una cancellazione), per saltare i backup inutili. */
    suspend fun lastChange(): Long = withContext(io) { root.walkTopDown().maxOfOrNull { it.lastModified() } ?: 0L }

    private fun writeBackup(out: OutputStream) {
        ZipOutputStream(out.buffered()).use { zip ->
            root.walkTopDown().filter { it.isFile }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.relativeTo(root).invariantSeparatorsPath))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Chiamato (su un thread di lavoro) dopo un ripristino. */
    var onRestored: () -> Unit = {}

    /** Aggiunge i quaderni del backup a quelli presenti; a parità di quaderno vince il più recente. */
    suspend fun restore(source: Uri): Int = restore {
        context.contentResolver.openInputStream(source) ?: throw IOException("Impossibile aprire il file")
    }

    suspend fun restore(open: () -> InputStream): Int = withContext(io) {
        val tmp = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        try {
            ZipInputStream(open().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val f = File(tmp, entry.name)
                    if (!f.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) throw IOException("Backup non valido")
                    if (entry.isDirectory) {
                        f.mkdirs()
                    } else {
                        f.parentFile?.mkdirs()
                        f.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            val books = File(tmp, "notebooks").listFiles().orEmpty()
            if (books.isEmpty()) throw IOException("Il file non è un backup di Stilo")
            var count = 0
            for (d in books) {
                val meta = runCatching {
                    json.decodeFromString(NotebookMeta.serializer(), File(d, "meta.json").readText())
                }.getOrNull() ?: continue
                // L'id diventa un percorso su disco: si accettano solo gli UUID generati dall'app.
                val id = runCatching { UUID.fromString(meta.id).toString() }.getOrNull()
                if (id == null || id != meta.id || id != d.name) continue
                val mine = get(id)
                if (mine != null && mine.modified >= meta.modified) continue
                dir(id).deleteRecursively()
                d.copyRecursively(dir(id), overwrite = true)
                count++
            }
            val extra = runCatching {
                json.decodeFromString(folderList, File(tmp, "folders.json").readText())
            }.getOrDefault(emptyList())
            val merged = _library.value.folders + extra.filter { f -> _library.value.folders.none { it.id == f.id } }
            write(foldersFile, json.encodeToString(folderList, merged).toByteArray())
            // La scrittura del backup si prende solo se qui non se n'è ancora imparata una.
            val hand = File(tmp, HandLearner.FILE_NAME)
            val mineHand = File(root, HandLearner.FILE_NAME)
            if (hand.isFile && !mineHand.exists()) hand.copyTo(mineHand)
            reload()
            onRestored()
            count
        } finally {
            tmp.deleteRecursively()
        }
    }

    companion object {
        const val TRASH_DAYS = 30
    }
}
