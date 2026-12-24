package com.matteo.stilo.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Paint
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.matteo.stilo.R
import com.matteo.stilo.StiloApp
import com.matteo.stilo.data.HandLearner
import com.matteo.stilo.data.InkIndex
import com.matteo.stilo.data.InkStroke
import com.matteo.stilo.data.MM
import com.matteo.stilo.editor.EditorHost
import com.matteo.stilo.editor.HandText
import com.matteo.stilo.ink.InkText
import com.matteo.stilo.str
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Oltre questa lunghezza la scrittura a mano diventa pesante da disegnare: il resto si incolla come testo. */
private const val MAX_HAND_TEXT = 6000

/** Disegna i tratti dentro il riquadro, mantenendo le proporzioni. */
@Composable
private fun InkPreview(ink: List<InkStroke>, left: Float, top: Float, right: Float, bottom: Float, modifier: Modifier) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier) {
        val k = min(size.width / (right - left).coerceAtLeast(1f), size.height / (bottom - top).coerceAtLeast(1f))
        drawIntoCanvas { c ->
            val n = c.nativeCanvas
            n.save()
            n.clipRect(0f, 0f, size.width, size.height)
            n.scale(k, k)
            n.translate(-left, -top)
            for (s in ink) {
                if (s.bounds.top > bottom) continue
                paint.color = s.color
                n.drawPath(s.path, paint)
            }
            n.restore()
        }
    }
}

/** A che punto è l'apprendimento; niente se non c'è nulla da dire. */
@Composable
private fun LearnStatus(app: StiloApp, modifier: Modifier = Modifier) {
    val hand = app.hand
    when (val s = hand.state) {
        HandLearner.State.Preparing -> SettingsStatusBanner(str(R.string.script_preparing), modifier, busy = true)
        HandLearner.State.Downloading -> SettingsStatusBanner(str(R.string.script_downloading), modifier, busy = true)
        is HandLearner.State.Reading -> SettingsStatusBanner(str(R.string.script_reading, s.done + 1, s.total), modifier, busy = true)
        is HandLearner.State.Failed -> Column(modifier) {
            SettingsStatusBanner(if (s.offline) str(R.string.script_no_model) else str(R.string.script_failed, s.reason.take(160)), isError = true)
            TextButton({ hand.scan() }) { Text(str(R.string.script_retry)) }
        }
        HandLearner.State.Idle -> if (hand.enabled) {
            val words = hand.style.words.size
            SettingsStatusBanner(
                if (words == 0) str(R.string.script_none) else str(R.string.script_status, hand.style.letters.size, words), modifier,
            )
        }
    }
}

/** Incolla un testo copiato altrove: con la propria scrittura oppure come casella di testo. */
@Composable
fun PasteTextDialog(app: StiloApp, host: EditorHost, initial: String, onDismiss: () -> Unit) {
    val hand = app.hand
    val synth = hand.synth
    val ready = hand.enabled && hand.style.ready
    var text by rememberSaveable { mutableStateOf(initial) }
    var seed by rememberSaveable { mutableLongStateOf(Random.nextLong()) }
    var size by rememberSaveable { mutableFloatStateOf(0f) }
    val xh = if (size > 0f) size else hand.style.size.coerceIn(MIN_SIZE, MAX_SIZE)
    val settings = app.settings.value
    var written by remember { mutableStateOf<HandText?>(null) }

    LaunchedEffect(synth, text, seed, xh, settings, ready) {
        if (!ready || text.isBlank()) {
            written = null
            return@LaunchedEffect
        }
        if (written != null) delay(180)
        written = host.handText(synth, text.take(MAX_HAND_TEXT), xh, seed)
    }

    StiloDialog(str(R.string.paste_title), onDismiss, 680.dp, actions = {
        TextButton({ host.insertText(text); onDismiss() }, enabled = text.isNotBlank()) { Text(str(R.string.paste_as_text)) }
        if (ready) {
            TextButton({ seed = Random.nextLong() }, enabled = text.isNotBlank()) { Text(str(R.string.paste_rewrite)) }
            Button({ written?.let(host::insertHand); onDismiss() }, enabled = written?.isEmpty == false) { Text(str(R.string.paste_by_hand)) }
        } else if (!hand.enabled) {
            Button({ host.doc.save(); hand.enable() }) { Text(str(R.string.script_learn)) }
        }
    }) {
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 6)
        Spacer(Modifier.height(12.dp))
        if (!ready) {
            Text(
                str(if (hand.enabled) R.string.paste_few else R.string.paste_intro), Modifier.padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (hand.enabled) LearnStatus(app) else ScriptPrivacy()
            return@StiloDialog
        }
        LabeledSlider(str(R.string.paste_size), xh, MIN_SIZE..MAX_SIZE, mm(xh)) { size = it }
        written?.takeIf { !it.isEmpty }?.let { w ->
            val a = w.layout
            val ink = w.pages.first { it.isNotEmpty() }
            val left = a.x - 5f * MM
            val top = a.baseline - a.xh * 3f
            val right = a.x + a.width + 5f * MM
            val bottom = min(ink.maxOf { it.bounds.bottom } + a.xh, a.baseline + a.lineHeight * 5)
            InkPreview(
                ink, left, top, right, bottom,
                Modifier.fillMaxWidth().aspectRatio((right - left) / (bottom - top)).clip(MaterialTheme.shapes.medium)
                    .background(Color(host.paperColor())),
            )
        }
        val missing = written?.missing.orEmpty()
        if (missing.isNotEmpty()) {
            Text(
                str(R.string.paste_missing, missing.joinToString(" ")), Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
        if (text.length > MAX_HAND_TEXT) {
            Text(
                str(R.string.paste_long, MAX_HAND_TEXT), Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private const val MIN_SIZE = 3.5f
private const val MAX_SIZE = 16f

/** Sotto il campo di ricerca: propone di cercare anche nella scrittura, poi dice a che punto è. */
@Composable
fun InkSearchRow(app: StiloApp, progress: String? = null, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val state = app.inkIndex.state
    val allowed = app.settings.value.canRead
    if (allowed && state == InkIndex.State.Idle && progress == null) return
    Row(
        Modifier.fillMaxWidth().padding(start = 26.dp, end = 12.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        val text = when {
            !allowed -> str(R.string.search_ink_offer) + " " + str(R.string.read_ink_privacy)
            state != InkIndex.State.Downloading && state !is InkIndex.State.Failed && progress != null -> progress
            state is InkIndex.State.Reading -> str(R.string.script_reading, state.done + 1, state.total)
            state is InkIndex.State.Failed -> if (state.offline) str(R.string.script_no_model) else str(R.string.script_failed, state.reason.take(160))
            else -> str(R.string.script_downloading)
        }
        val failed = allowed && state is InkIndex.State.Failed
        if (allowed && !failed) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (failed) scheme.error else scheme.onSurfaceVariant)
        if (!allowed) Button({ app.settings.update { it.copy(readInk = true) } }) { Text(str(R.string.turn_on)) }
        if (failed) TextButton(onRetry) { Text(str(R.string.script_retry)) }
    }
}

/** Legge la scrittura selezionata e, dopo un controllo dell'utente, la sostituisce con una casella di testo. */
@Composable
fun ConvertDialog(app: StiloApp, host: EditorHost, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val strokes = remember { InkText.strokes(host.selectedItems) }
    val allowed = app.settings.value.canRead
    var text by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(allowed, attempt) {
        if (!allowed) return@LaunchedEffect
        failure = null
        try {
            text = app.recognizer.use({ downloading = true }) { reader ->
                downloading = false
                withContext(Dispatchers.Default) { InkText.text(InkText.read(strokes, reader)) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w("Stilo", "Scrittura non convertita", e)
            failure = if (app.recognizer.offline) str(R.string.script_no_model) else str(R.string.script_failed, (e.message ?: e.javaClass.simpleName).take(160))
        }
    }

    StiloDialog(str(R.string.convert_text), onDismiss, 560.dp, actions = {
        val read = text
        when {
            !allowed -> Button({ app.settings.update { it.copy(readInk = true) } }) { Text(str(R.string.turn_on)) }
            failure != null -> Button({ attempt++ }) { Text(str(R.string.script_retry)) }
            read != null -> {
                TextButton({
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, read))
                    onDismiss()
                }, enabled = read.isNotBlank()) { Text(str(R.string.copy)) }
                Button({ host.convertSelection(read.trim()); onDismiss() }, enabled = read.isNotBlank()) { Text(str(R.string.convert_replace)) }
            }
        }
    }) {
        val read = text
        when {
            !allowed -> {
                Text(str(R.string.convert_offer), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium)
                Text(str(R.string.read_ink_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            failure != null -> SettingsStatusBanner(failure.orEmpty(), isError = true)
            read == null -> SettingsStatusBanner(str(if (downloading) R.string.script_downloading else R.string.convert_reading), busy = true)
            else -> {
                OutlinedTextField(read, { text = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 10)
                Text(
                    str(if (read.isBlank()) R.string.convert_empty else R.string.convert_check), Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ScriptPrivacy() {
    Text(str(R.string.script_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Riquadro delle impostazioni: accende l'apprendimento e dice quanto Stilo ha imparato. */
@Composable
fun HandSection(app: StiloApp) {
    val hand = app.hand
    var forgetting by remember { mutableStateOf(false) }
    SettingsCard {
        SettingsSwitchRow(str(R.string.script_learn), hand.enabled, str(R.string.script_learn_hint)) { on ->
            if (on) hand.enable() else hand.disable()
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LearnStatus(app)
            ScriptPrivacy()
        }
        SettingsDivider()
        SettingsSwitchRow(str(R.string.read_ink), app.settings.value.canRead, str(R.string.read_ink_hint)) { on ->
            app.settings.update { it.copy(readInk = on) }
            if (!on) app.inkIndex.clear()
        }
        if (hand.style.words.isNotEmpty()) {
            SettingsDivider()
            SettingsActionRow(str(R.string.script_forget), trailingIcon = null, tint = MaterialTheme.colorScheme.error) { forgetting = true }
        }
    }
    if (forgetting) {
        Confirm(str(R.string.script_forget), str(R.string.script_forget_body), str(R.string.script_forget), { forgetting = false }) {
            hand.forget()
            forgetting = false
        }
    }
}
