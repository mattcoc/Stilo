package com.matteo.stilo.data

import android.content.Context
import android.net.ConnectivityManager
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKit
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import com.matteo.stilo.ink.HandReader
import com.matteo.stilo.ink.HandSynth
import com.matteo.stilo.ink.InkRecognizer
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Impara la scrittura dalle note, sul dispositivo e senza chiedere nulla: legge le pagine nuove o
 * cambiate quando si chiude un quaderno e all'avvio. Il riconoscitore (ML Kit) si inizializza solo se
 * la funzione è accesa: prima di allora non parte nulla e non si scarica nulla.
 */
class HandLearner(
    private val context: Context,
    private val repo: Repository,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    sealed interface State {
        data object Idle : State
        data object Preparing : State
        data object Downloading : State
        data class Reading(val done: Int, val total: Int) : State
        /** Non si è potuto leggere: senza rete, oppure per l'errore [reason]. */
        data class Failed(val offline: Boolean, val reason: String) : State
    }

    /** Sta nella cartella della libreria, così entra nei backup insieme ai quaderni. */
    private val file = AtomicFile(File(context.filesDir, "library/$FILE_NAME"))
    /** Pagine già lette e quando erano state salvate: vale solo per questo dispositivo. */
    private val seenFile = AtomicFile(File(context.filesDir, "handwriting-seen.json"))
    private val seenFormat = MapSerializer(String.serializer(), Long.serializer())
    private val work = Dispatchers.Default.limitedParallelism(1)

    var style by mutableStateOf(HandStyle())
        private set
    var synth by mutableStateOf(HandSynth(HandStyle()))
        private set
    var state by mutableStateOf<State>(State.Idle)
        private set
    val enabled: Boolean get() = settings.value.learnHand

    private var job: Job? = null

    init {
        scope.launch {
            show(withContext(work) { load() })
            if (enabled) {
                delay(START_DELAY)
                scan()
            }
        }
    }

    private fun load(): HandStyle = runCatching { HandCodec.decode(file.readFully()) }.getOrDefault(HandStyle())

    private fun show(s: HandStyle) {
        style = s
        synth = HandSynth(s)
    }

    fun enable() {
        settings.update { it.copy(learnHand = true) }
        scan()
    }

    fun disable() {
        settings.update { it.copy(learnHand = false) }
        job?.cancel()
        state = State.Idle
    }

    /** Dimentica tutto e smette di imparare. */
    fun forget() {
        disable()
        val old = job
        show(HandStyle())
        scope.launch(work) {
            old?.join()
            file.delete()
            seenFile.delete()
        }
    }

    /** Un backup ripristinato può portare con sé la scrittura. */
    fun reload() {
        scope.launch { show(withContext(work) { load() }) }
    }

    /** Legge le pagine nuove o cambiate. Se sta già leggendo non riparte. */
    fun scan() {
        if (!enabled || job?.isActive == true) return
        job = scope.launch {
            try {
                read()
                state = State.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Anche gli Error: un guasto del riconoscitore non deve mai impedire di aprire le note.
                Log.w("Stilo", "Apprendimento della scrittura interrotto", e)
                val net = context.getSystemService(ConnectivityManager::class.java)
                state = State.Failed(net.activeNetwork == null, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private class Todo(val notebook: String, val page: String, val stamp: Long) {
        val key get() = "$notebook/$page"
    }

    private suspend fun read() {
        val library = repo.library.first { it.ready }
        val seen = withContext(work) { loadSeen() }
        val books = library.notebooks.filter { it.trashedAt == null }.sortedByDescending { it.modified }
        val stamps = repo.pageStamps(books)
        var todo = stamps.filter { (k, stamp) -> seen[k] != stamp }.map { (k, t) -> Todo(k.substringBefore('/'), k.substringAfter('/'), t) }
            .sortedByDescending { it.stamp }
        todo = todo.take(if (style.words.size >= HandStyle.MAX_WORDS * 3 / 4) FEW_PAGES else MANY_PAGES)
        if (todo.isEmpty()) return

        // La prima volta il riconoscitore ci mette qualche secondo solo per capire che cosa gli serve.
        state = State.Preparing
        val model = model() ?: throw IllegalStateException("Lingua non riconosciuta")
        val models = RemoteModelManager.getInstance()
        if (!models.isModelDownloaded(model).await()) {
            state = State.Downloading
            models.download(model, DownloadConditions.Builder().build()).await()
        }
        val reader = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
        try {
            val recognizer = InkRecognizer { strokes, w, h ->
                val hint = RecognitionContext.builder().setPreContext("").setWritingArea(WritingArea(w.coerceAtLeast(1f), h.coerceAtLeast(1f))).build()
                reader.recognize(ink(strokes), hint).await().candidates.map { it.text }
            }
            var current = style
            for ((i, t) in todo.withIndex()) {
                state = State.Reading(i, todo.size)
                val items = repo.loadPage(t.notebook, t.page)
                if (!items.isNullOrEmpty()) {
                    val words = withContext(work) { HandReader.learn(items, t.key, current, recognizer) }
                    current = current.with(t.key, words)
                }
                seen[t.key] = t.stamp
                if (i % SAVE_EVERY == SAVE_EVERY - 1) {
                    keep(current, seen)
                }
            }
            current = withContext(work) { current.refined() }
            keep(current, seen)
        } finally {
            reader.close()
        }
    }

    private suspend fun keep(s: HandStyle, seen: Map<String, Long>) {
        withContext(work) {
            write(file, HandCodec.encode(s))
            write(seenFile, Json.encodeToString(seenFormat, seen).toByteArray())
        }
        show(s)
    }

    private fun loadSeen(): MutableMap<String, Long> =
        runCatching { Json.decodeFromString(seenFormat, seenFile.readFully().decodeToString()).toMutableMap() }.getOrDefault(HashMap())

    private fun write(f: AtomicFile, bytes: ByteArray) {
        f.baseFile.parentFile?.mkdirs()
        val out = f.startWrite()
        try {
            out.write(bytes)
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
    }

    private fun model(): DigitalInkRecognitionModel? {
        MlKit.initialize(context)
        val locale: Locale = context.resources.configuration.locales[0]
        val id = listOf(locale.toLanguageTag(), locale.language, "en-US").firstNotNullOfOrNull {
            runCatching { DigitalInkRecognitionModelIdentifier.fromLanguageTag(it) }.getOrNull()
        } ?: return null
        return DigitalInkRecognitionModel.builder(id).build()
    }

    private fun ink(strokes: List<FloatArray>): Ink {
        val ink = Ink.builder()
        var clock = 0L
        for (p in strokes) {
            val s = Ink.Stroke.builder()
            for (i in 0 until p.size / InkStroke.STRIDE) {
                val o = i * InkStroke.STRIDE
                s.addPoint(Ink.Point.create(p[o], p[o + 1], clock + (p[o + 2] - p[2]).toLong()))
            }
            clock += (p[p.size - 2] - p[2]).toLong() + 120
            ink.addStroke(s.build())
        }
        return ink.build()
    }

    companion object {
        const val FILE_NAME = "handwriting.bin"
        private const val START_DELAY = 4000L
        private const val MANY_PAGES = 150
        private const val FEW_PAGES = 12
        private const val SAVE_EVERY = 5
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnCompleteListener { t ->
        val e = t.exception
        when {
            e != null -> c.resumeWithException(e)
            t.isCanceled -> c.cancel()
            else -> c.resume(t.result)
        }
    }
}
