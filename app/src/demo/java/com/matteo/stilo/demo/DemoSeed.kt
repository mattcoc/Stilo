package com.matteo.stilo.demo

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.util.Log
import com.matteo.stilo.StiloApp
import com.matteo.stilo.data.Cover
import com.matteo.stilo.data.CoverPattern
import com.matteo.stilo.data.Folder
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.NotebookMeta
import com.matteo.stilo.data.PageFormat
import com.matteo.stilo.data.PageItem
import com.matteo.stilo.data.PageMeta
import com.matteo.stilo.data.PaperTemplate
import com.matteo.stilo.data.PaperTone
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.data.Settings
import com.matteo.stilo.data.ThemeMode
import com.matteo.stilo.data.newId
import com.matteo.stilo.data.newItemId
import com.matteo.stilo.editor.NoteDocument
import com.matteo.stilo.ink.InkEngine
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Contenuti di esempio per il video: al primo avvio, con la libreria vuota, crea cartelle e quaderni
 * da `assets/demo/library.json` usando le classi dell'app (inchiostro, copertine, PDF importato).
 */
object DemoSeed {
    const val TAG = "StiloDemo"

    @Volatile
    var ready = false
        private set

    fun start(app: StiloApp) {
        app.scope.launch {
            val lib = app.repo.library.first { it.ready }
            val prefs = app.getSharedPreferences("stilo-demo", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("seeded", false) && lib.notebooks.isEmpty() && lib.folders.isEmpty()) {
                runCatching { seed(app) }.onFailure { Log.e(TAG, "Contenuti di esempio non creati", it) }
                prefs.edit().putBoolean("seeded", true).apply()
            }
            // Aspetta che le scritture in coda siano finite.
            app.repo.lastChange()
            ready = true
            Log.i(TAG, "ready")
        }
    }

    private val defaults = Settings()

    private fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.num(key: String) = this[key]?.jsonPrimitive?.floatOrNull
    private fun JsonObject.flag(key: String) = this[key]?.jsonPrimitive?.booleanOrNull == true
    private fun JsonObject.list(key: String) = (this[key] as? JsonArray).orEmpty()

    private fun color(hex: String?, fallback: Int = Color.BLACK) = hex?.let { runCatching { Color.parseColor(it) }.getOrNull() } ?: fallback

    private suspend fun seed(app: StiloApp) {
        val repo = app.repo
        val root = Json.parseToJsonElement(app.assets.open("demo/library.json").bufferedReader().use { it.readText() }).jsonObject
        val theme = root.str("theme")?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.LIGHT
        app.settings.update { it.copy(theme = theme) }

        val folders = HashMap<String, String>()
        for (f in root.list("folders").map { it.jsonObject }) {
            val id = newId()
            folders[f.str("key").orEmpty()] = id
            repo.saveFolder(Folder(id, f.str("name").orEmpty(), f.num("color")?.toInt() ?: 0, f.str("parent")?.let(folders::get)))
        }

        val now = System.currentTimeMillis()
        val previews = ArrayList<String>()
        for (n in root.list("notebooks").map { it.jsonObject }) {
            val title = n.str("title").orEmpty()
            val created = now - ((n.num("age") ?: 1f) * 3_600_000f).toLong()
            val folderId = n.str("folder")?.let(folders::get)
            val c = n.list("cover")
            val cover = Cover(c.getOrNull(0)?.jsonPrimitive?.int ?: 0, c.getOrNull(1)?.jsonPrimitive?.contentOrNull?.let(CoverPattern::valueOf) ?: CoverPattern.PLAIN)
            val template = n.str("template")?.let(PaperTemplate::valueOf) ?: PaperTemplate.LINES
            val tone = n.str("tone")?.let(PaperTone::valueOf) ?: PaperTone.WHITE
            val pages = n.list("pages").map { it.jsonObject }
            val pdf = n["pdf"] as? JsonObject

            val id = if (pdf != null) {
                // Il PDF nasce qui e poi si importa come qualsiasi altro PDF.
                val (file, marks) = makePdf(app, pdf)
                val imported = try {
                    repo.importPdf(Uri.fromFile(file), folderId)
                } finally {
                    file.delete()
                }
                repo.save(imported.copy(title = title, created = created, modified = created, cover = cover))
                imported.pages.forEachIndexed { i, p ->
                    val items = marks[i].orEmpty() + pages.getOrNull(i)?.let(::items).orEmpty()
                    if (items.isNotEmpty()) repo.savePage(imported.id, p.id, items)
                }
                imported.id
            } else {
                val format = PageFormat.A4
                val metas = pages.map { p ->
                    PageMeta(
                        newId(), format.w, format.h, p.str("template")?.let(PaperTemplate::valueOf) ?: template, tone,
                        bookmarked = p.flag("bookmarked"),
                    )
                }
                val meta = NotebookMeta(newId(), title, folderId, cover, created, created, favorite = n.flag("favorite"), pages = metas)
                repo.putImported(meta, metas.mapIndexed { i, m -> m.id to items(pages[i]) }, File(app.cacheDir, "demo-none"))
                meta.id
            }
            if (cover.pattern == CoverPattern.PREVIEW) previews += id
        }

        // Le copertine "anteprima" (PDF, nota rapida) mostrano la prima pagina.
        for (id in previews) {
            val meta = repo.get(id) ?: continue
            val doc = NoteDocument(repo, meta)
            val first = doc.pages.firstOrNull() ?: continue
            runCatching { repo.saveThumb(id, doc.renderImage(first) { NoteDocument.PREVIEW_WIDTH }) }
            doc.pdfText.close()
            doc.assets.close()
        }
    }

    private fun items(page: JsonObject): List<PageItem> = page.list("items").mapNotNull { e ->
        val o = e.jsonObject
        runCatching {
            val kind = PenKind.valueOf(o.str("k") ?: "FOUNTAIN")
            var c = color(o.str("c"))
            if (kind == PenKind.HIGHLIGHTER) c = c and 0x00FFFFFF or (InkEngine.HIGHLIGHT_ALPHA shl 24)
            val pts = o.list("p").map { it.jsonPrimitive.float }.toFloatArray()
            val preset = defaults.preset(kind)
            InkStroke(
                newItemId(), kind, c, o.num("w") ?: preset.width, preset.sensitivity, preset.smoothing, 0f, pts,
                shape = o.flag("shape"), closed = o.flag("closed"), tape = o.flag("tape"),
            ).also { it.bounds }
        }.onFailure { Log.w(TAG, "Tratto scartato", it) }.getOrNull()
    }

    /**
     * Scrive il PDF della lezione: ogni riga ha posizione e stile fissi. Restituisce anche, per pagina,
     * le fasce di evidenziatore sopra le righe segnate con "hl", come quelle agganciate al testo.
     */
    private fun makePdf(app: StiloApp, pdf: JsonObject): Pair<File, Map<Int, List<PageItem>>> {
        val doc = PdfDocument()
        val marks = HashMap<Int, List<PageItem>>()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        pdf.list("pages").forEachIndexed { index, pg ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
            val canvas = page.canvas
            val bands = ArrayList<PageItem>()
            for (e in pg.jsonArray.map { it.jsonObject }) {
                val rule = e.list("rule").map { it.jsonPrimitive.float }
                if (rule.size == 3) {
                    line.color = color(e.str("c"), 0xFF9AA3B5.toInt())
                    line.strokeWidth = e.num("w") ?: 0.8f
                    canvas.drawLine(rule[0], rule[1], rule[2], rule[1], line)
                    continue
                }
                val box = e.list("box").map { it.jsonPrimitive.float }
                if (box.size == 4) {
                    paint.style = Paint.Style.FILL
                    paint.color = color(e.str("c"), 0xFFEEF1F7.toInt())
                    canvas.drawRoundRect(box[0], box[1], box[2], box[3], 6f, 6f, paint)
                    continue
                }
                val text = e.str("t") ?: continue
                val x = e.num("x") ?: 60f
                val y = e.num("y") ?: 60f
                paint.style = Paint.Style.FILL
                paint.textSize = e.num("s") ?: 11f
                paint.color = color(e.str("c"), 0xFF1E2230.toInt())
                paint.typeface = when (e.str("f")) {
                    "bold" -> Typeface.create("sans-serif", Typeface.BOLD)
                    "medium" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    "italic" -> Typeface.create("sans-serif", Typeface.ITALIC)
                    "serif" -> Typeface.create("serif", Typeface.BOLD)
                    else -> Typeface.create("sans-serif", Typeface.NORMAL)
                }
                canvas.drawText(text, x, y, paint)
                e.str("hl")?.let { hex ->
                    val fm = paint.fontMetrics
                    val top = y + fm.ascent * 0.92f
                    val bottom = y + fm.descent
                    val h = bottom - top
                    val right = x + paint.measureText(text)
                    val cy = (top + bottom) / 2
                    val c = color(hex) and 0x00FFFFFF or (InkEngine.HIGHLIGHT_ALPHA shl 24)
                    val a = x + h / 2
                    val z = maxOf(a, right - h / 2)
                    bands += InkStroke(
                        newItemId(), PenKind.HIGHLIGHTER, c, h, defaults.highlighter.sensitivity, defaults.highlighter.smoothing, 0f,
                        floatArrayOf(a, cy, 0f, -1f, z, cy, 0f, -1f), shape = true,
                    )
                }
            }
            doc.finishPage(page)
            marks[index] = bands
        }
        val file = File(app.cacheDir, "demo-lecture.pdf")
        file.outputStream().use(doc::writeTo)
        doc.close()
        return file to marks
    }
}
