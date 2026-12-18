package com.matteo.stilo.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.matteo.stilo.BuildConfig
import com.matteo.stilo.StiloApp
import com.matteo.stilo.data.Cover
import com.matteo.stilo.data.CoverPattern
import com.matteo.stilo.data.Folder
import com.matteo.stilo.data.FolderTree
import com.matteo.stilo.data.NotebookMeta
import com.matteo.stilo.data.PageFormat
import com.matteo.stilo.data.PageMeta
import com.matteo.stilo.data.PaperTemplate
import com.matteo.stilo.data.PaperTone
import com.matteo.stilo.data.PenButtonAction
import com.matteo.stilo.data.ThemeMode
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Finestra di dialogo larga quanto serve, con contenuto scorrevole e azioni sempre visibili. */
@Composable
fun StiloDialog(
    title: String, onDismiss: () -> Unit, width: Dp, actions: (@Composable RowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(24.dp).widthIn(max = width).fillMaxWidth().imePadding(), shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 12.dp,
        ) {
            Column {
                Row(Modifier.padding(start = 26.dp, end = 14.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    ToolButton(StiloIcons.Close, "Chiudi", onClick = onDismiss)
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp, vertical = 10.dp),
                    content = content,
                )
                if (actions != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 26.dp, end = 26.dp, top = 8.dp, bottom = 20.dp),
                        Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically, content = actions,
                    )
                } else Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun CoverPicker(cover: Cover, onChange: (Cover) -> Unit, withPreview: Boolean) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), maxItemsInEachRow = 10) {
        Cloths.forEachIndexed { i, (name, c) -> Swatch(c, i == cover.color, name, 28.dp) { onChange(cover.copy(color = i)) } }
    }
    Spacer(Modifier.height(8.dp))
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        for (p in CoverPattern.entries) {
            if (p == CoverPattern.PREVIEW && !withPreview) continue
            Chip(p.label, p == cover.pattern) { onChange(cover.copy(pattern = p)) }
        }
    }
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        selected = selected, onClick = onClick, shape = MaterialTheme.shapes.small,
        color = if (selected) scheme.primary else scheme.surfaceVariant, contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
    ) { Text(label, Modifier.padding(horizontal = 14.dp, vertical = 9.dp), style = MaterialTheme.typography.labelMedium) }
}

@Composable
fun NotebookDialog(app: StiloApp, onDismiss: () -> Unit, onCreate: (String, Cover, PaperTemplate, PaperTone, PageFormat) -> Unit) {
    val s = app.settings.value
    var title by remember { mutableStateOf("") }
    var cover by remember {
        val n = app.repo.library.value.notebooks.size
        mutableStateOf(Cover(n % Cloths.size, CoverPattern.entries[n % 5]))
    }
    var template by remember { mutableStateOf(s.lastTemplate) }
    var tone by remember { mutableStateOf(s.lastTone) }
    var format by remember { mutableStateOf(s.lastFormat) }
    val name = title.trim().ifEmpty { "Quaderno ${LocalDate.now().dayOfMonth}/${LocalDate.now().monthValue}" }

    StiloDialog("Nuovo quaderno", onDismiss, 800.dp, actions = {
        TextButton(onDismiss) { Text("Annulla") }
        Button({ onCreate(name, cover, template, tone, format) }) { Text("Crea quaderno") }
    }) {
        BoxWithConstraints {
            val wide = maxWidth > 620.dp
            val left: @Composable () -> Unit = {
                OutlinedTextField(
                    title, { title = it }, label = { Text("Titolo") }, placeholder = { Text(name) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                )
                Spacer(Modifier.height(18.dp))
                SectionLabel("Copertina")
                CoverPicker(cover, { cover = it }, withPreview = true)
                Spacer(Modifier.height(18.dp))
                SectionLabel("Formato")
                Segmented(PageFormat.entries, format, { it.label }, Modifier.fillMaxWidth()) { format = it }
                Spacer(Modifier.height(18.dp))
                SectionLabel("Carta")
                PaperPicker(template, tone, format.w, format.h, { template = it }, { tone = it })
            }
            val sample = PageMeta("", format.w, format.h, template, tone)
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    Column(Modifier.width(196.dp).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        NotebookCover(cover, name, null, sample, Modifier.fillMaxWidth(), 10.dp)
                    }
                    Column(Modifier.weight(1f)) { left() }
                }
            } else Column { left() }
        }
    }
}

@Composable
fun CoverDialog(n: NotebookMeta, onDismiss: () -> Unit, onApply: (Cover) -> Unit) {
    var cover by remember { mutableStateOf(n.cover) }
    StiloDialog("Cambia copertina", onDismiss, 640.dp, actions = {
        TextButton(onDismiss) { Text("Annulla") }
        Button({ onApply(cover) }) { Text("Applica") }
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            NotebookCover(cover, n.title, null, n.pages.firstOrNull(), Modifier.width(150.dp), 8.dp)
            Column(Modifier.weight(1f)) { CoverPicker(cover, { cover = it }, withPreview = true) }
        }
    }
}

@Composable
fun FolderDialog(folder: Folder, isNew: Boolean, parentName: String?, onDismiss: () -> Unit, onSave: (Folder) -> Unit) {
    var name by remember { mutableStateOf(folder.name) }
    var color by remember { mutableIntStateOf(folder.color.mod(Cloths.size)) }
    val save = { if (name.isNotBlank()) onSave(folder.copy(name = name.trim(), color = color)) }
    val title = when {
        !isNew -> "Modifica cartella"
        parentName != null -> "Nuova cartella in “$parentName”"
        else -> "Nuova cartella"
    }
    StiloDialog(title, onDismiss, 480.dp, actions = {
        TextButton(onDismiss) { Text("Annulla") }
        Button(save, enabled = name.isNotBlank()) {
            Text(if (isNew) "Crea cartella" else "Salva")
        }
    }) {
        OutlinedTextField(
            name, { name = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
        Spacer(Modifier.height(14.dp))
        FlowRow(Modifier.fillMaxWidth()) {
            Cloths.forEachIndexed { i, (label, c) -> Swatch(c, i == color, label, 28.dp) { color = i } }
        }
    }
}

@Composable
fun MoveDialog(n: NotebookMeta, tree: FolderTree, onDismiss: () -> Unit, onNewFolder: () -> Unit, onMove: (String?) -> Unit) {
    StiloDialog("Sposta “${n.title}”", onDismiss, 440.dp) {
        MoveRow("Nessuna cartella", null, n.folderId == null) { onMove(null) }
        tree.ordered().forEach { (f, depth) -> MoveRow(f.name, cloth(f.color), n.folderId == f.id, depth) { onMove(f.id) } }
        TextButton(onNewFolder, Modifier.padding(top = 4.dp)) { Text("Crea una cartella") }
    }
}

@Composable
private fun MoveRow(label: String, color: Color?, current: Boolean, depth: Int = 0, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick)
            .padding(start = 8.dp + 22.dp * depth.coerceAtMost(4), end = 8.dp).height(48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(if (color == null) StiloIcons.Library else StiloIcons.Folder, null, Modifier.size(21.dp), tint = color ?: MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (current) Icon(StiloIcons.Check, "Posizione attuale", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun SettingsDialog(app: StiloApp, inEditor: Boolean, onDismiss: () -> Unit, onProbe: () -> Unit) {
    val store = app.settings
    val s = store.value
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    fun run(done: suspend () -> String, failure: String) {
        working = true
        result = null
        scope.launch {
            result = runCatching { done() }.getOrElse {
                android.util.Log.e("Stilo", failure, it)
                failure
            }
            working = false
        }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) run({ app.repo.backup(uri); "Backup salvato." }, "Non sono riuscito a salvare il backup.")
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) run({
            when (val n = app.repo.restore(uri)) {
                0 -> "Hai già tutti i quaderni di questo backup, aggiornati."
                1 -> "Ripristinato 1 quaderno."
                else -> "Ripristinati $n quaderni."
            }
        }, "Non riesco a leggere questo file. Scegli un backup creato con Stilo.")
    }

    StiloDialog("Impostazioni", onDismiss, 600.dp) {
        SectionLabel("Scrittura", Modifier.padding(top = 4.dp))
        SwitchRow("Scrivi anche con il dito", s.fingerDraws, "Spento, le dita servono solo a scorrere e ingrandire") { on ->
            store.update { it.copy(fingerDraws = on) }
        }
        SwitchRow("Ignora il palmo", s.palmGuard, "Blocca i tocchi mentre la penna è vicina allo schermo") { on ->
            store.update { it.copy(palmGuard = on) }
        }
        SwitchRow("Raddrizza tenendo fermo", s.holdToShape, "Fermati a fine tratto per ottenere linee e figure perfette") { on ->
            store.update { it.copy(holdToShape = on) }
        }
        SwitchRow("Dopo la gomma torna alla penna", s.eraserReturns) { on -> store.update { it.copy(eraserReturns = on) } }

        Section("Pulsanti della penna")
        ChoiceRow("Pulsante principale", s.primaryButton, PenButtonAction.entries, { it.label }) { a -> store.update { it.copy(primaryButton = a) } }
        ChoiceRow("Secondo pulsante", s.secondaryButton, PenButtonAction.entries, { it.label }) { a -> store.update { it.copy(secondaryButton = a) } }
        Text(
            "Alcuni tablet riservano un pulsante agli screenshot e non lo passano alle app. Con la prova vedi quali segnali arrivano davvero.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onProbe) { Text("Prova la penna") }

        Section("Aspetto")
        Segmented(ThemeMode.entries, s.theme, { it.label }, Modifier.fillMaxWidth()) { m -> store.update { it.copy(theme = m) } }

        if (!inEditor) {
            Section("Backup")
            Text(
                "Salva una copia su Drive, su una chiavetta o sul computer. Con Nextcloud, qui sotto, i backup si fanno da soli.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button({ export.launch("Stilo ${LocalDate.now()}.zip") }, enabled = !working) { Text("Salva backup") }
                TextButton({ import.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }, enabled = !working) {
                    Text("Ripristina")
                }
            }
            val line = if (working) "Un momento…" else result
            if (line != null) Text(line, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            NextcloudSection(app)
            if (app.updater.enabled) {
                Section("Aggiornamenti")
                UpdateSection(app)
            }
        }
        Text(
            "Stilo ${BuildConfig.VERSION_NAME}", Modifier.padding(top = 26.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Section(title: String) = SectionLabel(title, Modifier.padding(top = 24.dp))

@Composable
private fun <T> ChoiceRow(label: String, value: T, options: List<T>, text: (T) -> String, onChange: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Box {
            Text(
                text(value),
                Modifier.clip(MaterialTheme.shapes.small).border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                    .clickable { open = true }.padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            )
            Menu(open, { open = false }) {
                for (o in options) MenuItem(text(o), if (o == value) StiloIcons.Check else StiloIcons.Pen) { open = false; onChange(o) }
            }
        }
    }
}
