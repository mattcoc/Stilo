package com.matteo.stilo.data

import android.content.Context
import android.net.ConnectivityManager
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
import com.matteo.stilo.ink.InkRecognizer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Il riconoscitore della scrittura (ML Kit). Si inizializza solo quando lo si usa: chi lo chiama deve
 * prima avere il consenso dell'utente, perché la prima volta scarica il modello della lingua.
 */
class HandRecognizer(private val context: Context) {
    /** ML Kit si può inizializzare una volta sola finché l'app è aperta. */
    private val start by lazy { MlKit.initialize(context) }

    /** La lingua in cui legge: quella dell'app, se c'è un modello, altrimenti l'inglese. */
    val language: String get() = context.resources.configuration.locales[0].toLanguageTag()

    val offline: Boolean get() = context.getSystemService(ConnectivityManager::class.java).activeNetwork == null

    suspend fun <T> use(onDownload: () -> Unit, block: suspend (InkRecognizer) -> T): T {
        val model = model() ?: throw IllegalStateException("Lingua non riconosciuta")
        val models = RemoteModelManager.getInstance()
        if (!models.isModelDownloaded(model).await()) {
            onDownload()
            models.download(model, DownloadConditions.Builder().build()).await()
        }
        val reader = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
        return reader.use {
            block { strokes, w, h ->
                val hint = RecognitionContext.builder().setPreContext("").setWritingArea(WritingArea(w.coerceAtLeast(1f), h.coerceAtLeast(1f))).build()
                reader.recognize(ink(strokes), hint).await().candidates.map { it.text }
            }
        }
    }

    private fun model(): DigitalInkRecognitionModel? {
        start
        val locale = context.resources.configuration.locales[0]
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
