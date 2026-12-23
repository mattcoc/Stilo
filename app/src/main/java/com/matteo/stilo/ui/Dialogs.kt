package com.matteo.stilo.ui

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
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
import com.matteo.stilo.R
import com.matteo.stilo.str
import com.matteo.stilo.plural

/** Finestra di dialogo larga quanto serve, con contenuto scorrevole e azioni sempre visibili. */
@Composable
fun StiloDialog(
    title: String, onDismiss: () -> Unit, width: Dp, actions: (@Composable RowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        val scroll = rememberScrollState()
        val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        Surface(
            Modifier.padding(24.dp).widthIn(max = width).fillMaxWidth().imePadding(), shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 12.dp,
        ) {
            Column {
                Row(Modifier.padding(start = 26.dp, end = 14.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    ToolButton(StiloIcons.Close, str(R.string.close), onClick = onDismiss)
                }
                if (scroll.canScrollBackward) HorizontalDivider(color = dividerColor)
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(horizontal = 26.dp, vertical = 10.dp),
                    content = content,
                )
                if (actions != null) {
                    if (scroll.canScrollForward) HorizontalDivider(color = dividerColor)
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
        Cloths.forEachIndexed { i, (name, c) -> Swatch(c, i == cover.color, str(name), 28.dp) { onChange(cover.copy(color = i)) } }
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
    val name = title.trim().ifEmpty { str(R.string.default_notebook_title, LocalDate.now().dayOfMonth, LocalDate.now().monthValue) }

    StiloDialog(str(R.string.new_notebook), onDismiss, 800.dp, actions = {
        TextButton(onDismiss) { Text(str(R.string.cancel)) }
        Button({ onCreate(name, cover, template, tone, format) }) { Text(str(R.string.create_notebook)) }
    }) {
        BoxWithConstraints {
            val wide = maxWidth > 620.dp
            val left: @Composable () -> Unit = {
                OutlinedTextField(
                    title, { title = it }, label = { Text(str(R.string.title)) }, placeholder = { Text(name) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                )
                Spacer(Modifier.height(18.dp))
                SectionLabel(str(R.string.cover))
                CoverPicker(cover, { cover = it }, withPreview = true)
                Spacer(Modifier.height(18.dp))
                SectionLabel(str(R.string.format))
                Segmented(PageFormat.entries, format, { it.label }, Modifier.fillMaxWidth()) { format = it }
                Spacer(Modifier.height(18.dp))
                SectionLabel(str(R.string.paper))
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
    StiloDialog(str(R.string.change_cover), onDismiss, 640.dp, actions = {
        TextButton(onDismiss) { Text(str(R.string.cancel)) }
        Button({ onApply(cover) }) { Text(str(R.string.apply)) }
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
        !isNew -> str(R.string.edit_folder)
        parentName != null -> str(R.string.new_folder_in, parentName)
        else -> str(R.string.new_folder)
    }
    StiloDialog(title, onDismiss, 480.dp, actions = {
        TextButton(onDismiss) { Text(str(R.string.cancel)) }
        Button(save, enabled = name.isNotBlank()) {
            Text(if (isNew) str(R.string.create_folder) else str(R.string.save))
        }
    }) {
        OutlinedTextField(
            name, { name = it }, label = { Text(str(R.string.name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
        Spacer(Modifier.height(14.dp))
        FlowRow(Modifier.fillMaxWidth()) {
            Cloths.forEachIndexed { i, (label, c) -> Swatch(c, i == color, str(label), 28.dp) { color = i } }
        }
    }
}

@Composable
fun MoveDialog(n: NotebookMeta, tree: FolderTree, onDismiss: () -> Unit, onNewFolder: () -> Unit, onMove: (String?) -> Unit) {
    StiloDialog(str(R.string.move_x, n.title), onDismiss, 440.dp) {
        MoveRow(str(R.string.no_folder), null, n.folderId == null) { onMove(null) }
        tree.ordered().forEach { (f, depth) -> MoveRow(f.name, cloth(f.color), n.folderId == f.id, depth) { onMove(f.id) } }
        TextButton(onNewFolder, Modifier.padding(top = 4.dp)) { Text(str(R.string.create_a_folder)) }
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
        if (current) Icon(StiloIcons.Check, str(R.string.current_location), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

private enum class SettingsSection(@param:StringRes val titleRes: Int, val icon: ImageVector) {
    WRITING(R.string.writing, StiloIcons.Pen),
    APPEARANCE(R.string.appearance, StiloIcons.Palette),
    BACKUP(R.string.backup, StiloIcons.Backup),
    UPDATES(R.string.updates, StiloIcons.Restore),
}

@Composable
fun SettingsDialog(app: StiloApp, inEditor: Boolean, onDismiss: () -> Unit, onProbe: () -> Unit) {
    val store = app.settings
    val s = store.value
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val dark = LocalExtras.current.dark
    var result by remember { mutableStateOf<String?>(null) }
    var resultIsError by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }

    val sections = remember(inEditor, app.updater.enabled) {
        buildList {
            add(SettingsSection.WRITING)
            add(SettingsSection.APPEARANCE)
            if (!inEditor) {
                add(SettingsSection.BACKUP)
                if (app.updater.enabled) add(SettingsSection.UPDATES)
            }
        }
    }
    var section by rememberSaveable { mutableStateOf(SettingsSection.WRITING) }
    val active = section.takeIf { it in sections } ?: SettingsSection.WRITING

    fun run(done: suspend () -> String, failure: String) {
        working = true
        result = null
        resultIsError = false
        scope.launch {
            runCatching { done() }
                .onSuccess {
                    result = it
                    resultIsError = false
                }
                .onFailure {
                    android.util.Log.e("Stilo", failure, it)
                    result = failure
                    resultIsError = true
                }
            working = false
        }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) run({ app.repo.backup(uri); str(R.string.backup_saved) }, str(R.string.backup_save_failed))
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) run({
            when (val n = app.repo.restore(uri)) {
                0 -> str(R.string.restore_nothing)
                else -> plural(R.plurals.restored, n, n)
            }
        }, str(R.string.backup_unreadable))
    }

    val sectionContent: @Composable (SettingsSection) -> Unit = { current ->
        when (current) {
            SettingsSection.WRITING -> {
                SettingsCard {
                    SettingsSwitchRow(str(R.string.finger_draws), s.fingerDraws, str(R.string.finger_draws_hint)) { on ->
                        store.update { it.copy(fingerDraws = on) }
                    }
                    SettingsDivider()
                    SettingsSwitchRow(str(R.string.palm_guard), s.palmGuard, str(R.string.palm_guard_hint)) { on ->
                        store.update { it.copy(palmGuard = on) }
                    }
                    SettingsDivider()
                    SettingsSwitchRow(str(R.string.finger_undo), s.fingerTapUndo, str(R.string.finger_undo_hint)) { on ->
                        store.update { it.copy(fingerTapUndo = on) }
                    }
                    SettingsDivider()
                    SettingsSwitchRow(str(R.string.hold_to_shape), s.holdToShape, str(R.string.hold_to_shape_hint)) { on ->
                        store.update { it.copy(holdToShape = on) }
                    }
                    SettingsDivider()
                    SettingsSwitchRow(str(R.string.eraser_returns), s.eraserReturns) { on ->
                        store.update { it.copy(eraserReturns = on) }
                    }
                    SettingsDivider()
                    PressureEraseRows(store, inCard = true)
                }
                SettingsSectionHeader(str(R.string.script_title), Modifier.padding(top = 20.dp))
                HandSection(app)
                SettingsSectionHeader(str(R.string.pen_buttons), Modifier.padding(top = 20.dp))
                SettingsCard {
                    ChoiceRow(str(R.string.primary_button), s.primaryButton, PenButtonAction.entries, { it.label }) { a ->
                        store.update { it.copy(primaryButton = a) }
                    }
                    SettingsDivider()
                    ChoiceRow(str(R.string.secondary_button), s.secondaryButton, PenButtonAction.entries, { it.label }) { a ->
                        store.update { it.copy(secondaryButton = a) }
                    }
                    Text(
                        str(R.string.pen_buttons_hint),
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    SettingsDivider()
                    SettingsActionRow(str(R.string.test_pen), onClick = onProbe)
                }
            }
            SettingsSection.APPEARANCE -> {
                SettingsCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(str(R.string.theme), style = MaterialTheme.typography.bodyMedium)
                        Segmented(ThemeMode.entries, s.theme, { it.label }, Modifier.fillMaxWidth()) { m ->
                            store.update { it.copy(theme = m) }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        SettingsDivider()
                        val context = LocalContext.current
                        var language by remember { mutableStateOf(appLanguage(context)) }
                        ChoiceRow(str(R.string.language), language, Languages, ::languageName) { tag ->
                            language = tag
                            setAppLanguage(context, tag)
                        }
                    }
                }
            }
            SettingsSection.BACKUP -> {
                SettingsCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(str(R.string.backup_hint), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button({ export.launch("Stilo ${LocalDate.now()}.zip") }, enabled = !working) {
                                Text(str(R.string.save_backup))
                            }
                            TextButton(
                                { import.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) },
                                enabled = !working,
                            ) {
                                Text(str(R.string.restore))
                            }
                        }
                        if (working) {
                            SettingsStatusBanner(str(R.string.one_moment), busy = true)
                        } else {
                            val line = result
                            if (line != null) SettingsStatusBanner(line, isError = resultIsError)
                        }
                    }
                }
                NextcloudSection(app)
            }
            SettingsSection.UPDATES -> UpdateSection(app)
        }
    }

    val shellColor = if (dark) scheme.surfaceContainerLow else scheme.surfaceContainer
    val dividerColor = scheme.outlineVariant.copy(alpha = if (dark) 0.45f else 0.6f)

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            val wide = maxWidth >= 680.dp
            val dialogHeight = minOf(maxHeight, 580.dp)
            if (wide) {
                Surface(
                    Modifier.widthIn(max = 840.dp).fillMaxWidth().height(dialogHeight),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = shellColor,
                    shadowElevation = 12.dp,
                ) {
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.width(228.dp).fillMaxHeight().background(scheme.surface)) {
                            Text(
                                str(R.string.settings),
                                Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 14.dp),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Column(
                                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                for (item in sections) {
                                    SettingsNavItem(item, selected = item == active) { section = item }
                                }
                            }
                            Text(
                                "Stilo ${BuildConfig.VERSION_NAME}",
                                Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        VerticalDivider(thickness = 1.dp, color = dividerColor)
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    str(active.titleRes),
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                ToolButton(StiloIcons.Close, str(R.string.close), onClick = onDismiss)
                            }
                            HorizontalDivider(thickness = 1.dp, color = dividerColor)
                            AnimatedContent(
                                active,
                                Modifier.weight(1f).fillMaxWidth(),
                                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(90)) },
                                label = "settings-section",
                            ) { current ->
                                Column(
                                    Modifier.fillMaxHeight().verticalScroll(rememberScrollState())
                                        .padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 24.dp),
                                ) {
                                    sectionContent(current)
                                }
                            }
                        }
                    }
                }
            } else {
                Surface(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = minOf(maxHeight, 680.dp)),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = shellColor,
                    shadowElevation = 12.dp,
                ) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 12.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(str(R.string.settings), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            ToolButton(StiloIcons.Close, str(R.string.close), onClick = onDismiss)
                        }
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                .padding(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (item in sections) {
                                SettingsTabChip(item, selected = item == active) { section = item }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = dividerColor)
                        AnimatedContent(
                            active,
                            Modifier.weight(1f, fill = false).fillMaxWidth(),
                            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(90)) },
                            label = "settings-section-compact",
                        ) { current ->
                            Column(
                                Modifier.verticalScroll(rememberScrollState())
                                    .padding(horizontal = 18.dp, vertical = 16.dp),
                            ) {
                                sectionContent(current)
                                Text(
                                    "Stilo ${BuildConfig.VERSION_NAME}",
                                    Modifier.padding(top = 20.dp, start = 4.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavItem(section: SettingsSection, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val fg by animateColorAsState(if (selected) scheme.onPrimaryContainer else scheme.onSurface, tween(180), label = "nav-fg")
    val bg by animateColorAsState(
        if (selected) scheme.primaryContainer else scheme.primaryContainer.copy(alpha = 0f),
        tween(180),
        label = "nav-bg",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(MaterialTheme.shapes.small)
            .background(bg)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(section.icon, null, Modifier.size(20.dp), tint = fg)
        Text(
            str(section.titleRes),
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsTabChip(section: SettingsSection, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val fg by animateColorAsState(if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant, tween(180), label = "tab-fg")
    val bg by animateColorAsState(
        if (selected) scheme.primaryContainer else Color.Transparent,
        tween(180),
        label = "tab-bg",
    )
    val border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f))
    Surface(
        shape = MaterialTheme.shapes.small,
        color = bg,
        border = border,
    ) {
        Row(
            Modifier
                .heightIn(min = 40.dp)
                .clickable(role = Role.Tab, onClick = onClick)
                .semantics { this.selected = selected }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(section.icon, null, Modifier.size(18.dp), tint = fg)
            Text(str(section.titleRes), style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1)
        }
    }
}

@Composable
private fun <T> ChoiceRow(label: String, value: T, options: List<T>, text: (T) -> String, onChange: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val anchor: @Composable () -> Unit = {
        Box {
            Row(
                Modifier
                    .heightIn(min = 42.dp)
                    .clip(MaterialTheme.shapes.small)
                    .border(1.dp, scheme.outlineVariant, MaterialTheme.shapes.small)
                    .clickable(role = Role.DropdownList) { open = true }
                    .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text(value),
                    Modifier.weight(1f, fill = false).widthIn(max = 190.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(StiloIcons.Chevron, null, Modifier.size(16.dp).rotate(90f), tint = scheme.onSurfaceVariant)
            }
            Menu(open, { open = false }) {
                for (o in options) {
                    MenuItem(text(o), if (o == value) StiloIcons.Check else null) {
                        open = false
                        onChange(o)
                    }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        if (maxWidth < 340.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                anchor()
            }
        } else {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                anchor()
            }
        }
    }
}
