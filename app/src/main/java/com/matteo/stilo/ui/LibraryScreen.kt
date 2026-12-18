package com.matteo.stilo.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.matteo.stilo.StiloApp
import com.matteo.stilo.data.Cover
import com.matteo.stilo.data.CoverPattern
import com.matteo.stilo.data.Folder
import com.matteo.stilo.data.FolderTree
import com.matteo.stilo.data.NoteinImport
import com.matteo.stilo.data.Library
import com.matteo.stilo.data.NotebookMeta
import com.matteo.stilo.data.PageFormat
import com.matteo.stilo.data.PaperTemplate
import com.matteo.stilo.data.PaperTone
import com.matteo.stilo.data.Repository
import com.matteo.stilo.data.newId
import kotlinx.coroutines.launch
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.matteo.stilo.R
import com.matteo.stilo.str
import com.matteo.stilo.plural

private const val ALL = "all"
private const val RECENT = "recent"
private const val FAVORITE = "favorite"
private const val TRASH = "trash"

@Composable
fun LibraryScreen(app: StiloApp, library: Library, onOpen: (String) -> Unit, onSettings: () -> Unit) {
    val repo = app.repo
    val settings = app.settings.value
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var saved by rememberSaveable { mutableStateOf(ALL) }
    val tree = remember(library.folders) { FolderTree(library.folders) }
    val folder = tree[saved]
    val section = if (folder != null || saved in setOf(ALL, RECENT, FAVORITE, TRASH)) saved else ALL
    var query by rememberSaveable { mutableStateOf("") }
    var opened by remember { mutableStateOf(emptySet<String>()) }

    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<NotebookMeta?>(null) }
    var moving by remember { mutableStateOf<NotebookMeta?>(null) }
    var dressing by remember { mutableStateOf<NotebookMeta?>(null) }
    var deleting by remember { mutableStateOf<NotebookMeta?>(null) }
    var emptying by remember { mutableStateOf(false) }
    var folderEdit by remember { mutableStateOf<Folder?>(null) }
    var folderDelete by remember { mutableStateOf<Folder?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = str(R.string.importing_pdf)
            scope.launch {
                runCatching { repo.importPdf(uri, folder?.id) }
                    .onSuccess { onOpen(it.id) }
                    .onFailure { snack.showSnackbar(str(R.string.pdf_open_failed)) }
                busy = null
            }.invokeOnCompletion { busy = null }
        }
    }

    val pickNotein = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        app.notein.start(uris)
    }
    val notein by app.notein.state.collectAsState()

    fun quickNote() {
        val day = LocalDate.now().format(DateTimeFormatter.ofPattern(str(R.string.date_day_month), Locale.getDefault()))
        val s = app.settings.value
        onOpen(repo.create(str(R.string.quick_note_title, day), folder?.id, Cover(5, CoverPattern.PREVIEW), s.lastTemplate, s.lastTone, s.lastFormat).id)
    }

    fun trash(n: NotebookMeta) {
        repo.save(n.copy(trashedAt = System.currentTimeMillis()))
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            if (snack.showSnackbar(str(R.string.moved_to_trash, n.title), str(R.string.undo)) == SnackbarResult.ActionPerformed) {
                repo.edit(n.id) { it.copy(trashedAt = null) }
            }
        }
    }

    BackHandler(section != ALL || query.isNotEmpty()) {
        if (query.isNotEmpty()) query = "" else saved = folder?.let { tree.parentOf(it.id)?.id } ?: ALL
    }

    /** Una cartella nuova nasce dentro quella aperta, con il suo colore. */
    fun newFolder(parent: Folder?) = Folder(newId(), "", parent?.color ?: library.folders.size, parent?.id)

    val live = library.notebooks.filter { it.trashedAt == null }
    /** I quaderni di una sezione: una funzione, così durante il passaggio tra sezioni ognuna mostra i suoi. */
    fun shownFor(section: String): List<NotebookMeta> {
        val base = when (section) {
            ALL -> live
            RECENT -> live.sortedByDescending { it.modified }.take(12)
            FAVORITE -> live.filter { it.favorite }
            TRASH -> library.notebooks.filter { it.trashedAt != null }
            else -> live.filter { it.folderId == section }
        }.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
        val collator = Collator.getInstance(Locale.getDefault())
        return when {
            section == TRASH -> base.sortedByDescending { it.trashedAt }
            settings.sortByName && section != RECENT -> base.sortedWith { a, b -> collator.compare(a.title, b.title) }
            else -> base.sortedByDescending { it.born }
        }
    }
    val shown = shownFor(section)

    val sidebar: @Composable (close: () -> Unit) -> Unit = { close ->
        Sidebar(
            library, tree, live, section, opened + tree.path(section).map { it.id }.dropLast(1),
            onToggle = { id -> opened = if (id in opened) opened - id else opened + id },
            onPick = { saved = it; close() },
            onNewFolder = { parent -> folderEdit = newFolder(parent) },
            onEditFolder = { folderEdit = it },
            onDeleteFolder = { folderDelete = it },
            onSettings = { close(); onSettings() },
        )
    }

    val content: @Composable (menu: (() -> Unit)?) -> Unit = { openDrawer ->
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End)),
        ) {
        val roomy = maxWidth >= 820.dp
        val sideInset = if (maxWidth < 420.dp) 16.dp else 24.dp
        val gridGap = if (maxWidth < 520.dp) 16.dp else 24.dp
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = if (openDrawer == null) sideInset else 12.dp, end = sideInset, top = 18.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (openDrawer != null) ToolButton(StiloIcons.Library, str(R.string.open_menu), onClick = openDrawer)
                AnimatedContent(
                    section, Modifier.weight(1f), contentAlignment = Alignment.CenterStart, label = "titolo",
                    transitionSpec = { fadeIn(tween(200, delayMillis = 40)) togetherWith fadeOut(tween(100)) using SizeTransform(clip = false) },
                ) { section ->
                val folder = tree[section]
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (folder != null) tree.path(folder.id).dropLast(1).forEach { up ->
                        Text(
                            up.name,
                            Modifier.weight(1f, fill = false).clip(MaterialTheme.shapes.small).clickable { saved = up.id }.padding(horizontal = 2.dp),
                            style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Icon(StiloIcons.Chevron, null, Modifier.padding(horizontal = 2.dp).size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        when (section) {
                            ALL -> str(R.string.all_notes)
                            RECENT -> str(R.string.recent)
                            FAVORITE -> str(R.string.favorites)
                            TRASH -> str(R.string.trash)
                            else -> folder?.name.orEmpty()
                        },
                        Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                }
                if (roomy) SearchField(query, Modifier.width(260.dp)) { query = it }
                if (section != TRASH && section != RECENT) SortButton(settings.sortByName) { byName ->
                    app.settings.update { it.copy(sortByName = byName) }
                }
                if (section == TRASH) {
                    TextButton({ emptying = true }, enabled = shown.isNotEmpty()) { Text(str(R.string.empty_trash)) }
                } else {
                    NewButton(
                        onNotebook = { creating = true }, onQuick = ::quickNote,
                        onPdf = { pickPdf.launch(arrayOf("application/pdf")) },
                        onNotein = { pickNotein.launch(arrayOf("*/*")) },
                        onFolder = { folderEdit = newFolder(folder) },
                    )
                }
            }
            if (!roomy) {
                SearchField(query, Modifier.padding(start = sideInset, end = sideInset, top = 8.dp).fillMaxWidth()) { query = it }
            }
            if (section == TRASH && shown.isNotEmpty()) {
                Text(
                    plural(R.plurals.trash_kept, Repository.TRASH_DAYS, Repository.TRASH_DAYS),
                    Modifier.padding(horizontal = 32.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedContent(
                section, label = "sezione",
                transitionSpec = {
                    (fadeIn(tween(240, delayMillis = 60)) + slideInVertically(tween(320)) { it / 28 }) togetherWith fadeOut(tween(110))
                },
            ) { section ->
            val folder = tree[section]
            val shown = shownFor(section)
            val subfolders = if (folder != null && query.isBlank()) tree.children(folder.id) else emptyList()
            if (shown.isEmpty() && subfolders.isEmpty()) {
                Empty(section, query, live.isEmpty(), onNotebook = { creating = true }, onQuick = ::quickNote)
            } else {
                LazyVerticalGrid(
                    GridCells.Adaptive(164.dp), contentPadding = PaddingValues(start = sideInset, end = sideInset, top = 18.dp, bottom = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(gridGap), verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    if (subfolders.isNotEmpty()) item(key = "subfolders", span = { GridItemSpan(maxLineSpan) }) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            subfolders.forEach { f ->
                                val ids = tree.descendants(f.id) + f.id
                                FolderChip(f, live.count { it.folderId in ids }) { saved = f.id }
                            }
                        }
                    }
                    items(shown, key = { it.id }) { n ->
                        val home = tree[n.folderId]?.takeIf { section != it.id }
                        NotebookCard(
                            app, n, Modifier.animateItem(), home, home?.let { tree.label(it.id) }.orEmpty(),
                            onOpen = { onOpen(n.id) },
                        ) { dismiss ->
                            if (n.trashedAt != null) {
                                MenuItem(str(R.string.restore), StiloIcons.Restore) { dismiss(); repo.save(n.copy(trashedAt = null)) }
                                MenuItem(str(R.string.delete_forever), StiloIcons.Trash, danger = true) { dismiss(); deleting = n }
                            } else {
                                MenuItem(str(R.string.rename), StiloIcons.Edit) { dismiss(); renaming = n }
                                MenuItem(str(R.string.change_cover), StiloIcons.Palette) { dismiss(); dressing = n }
                                MenuItem(if (n.favorite) str(R.string.remove_favorite) else str(R.string.add_favorite), StiloIcons.Star) {
                                    dismiss()
                                    repo.save(n.copy(favorite = !n.favorite))
                                }
                                MenuItem(str(R.string.move_to_folder), StiloIcons.Folder) { dismiss(); moving = n }
                                MenuItem(str(R.string.duplicate), StiloIcons.Duplicate) { dismiss(); scope.launch { repo.duplicate(n.id) } }
                                MenuItem(str(R.string.move_to_trash), StiloIcons.Trash, danger = true) { dismiss(); trash(n) }
                            }
                        }
                    }
                }
            }
            }
        }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 720.dp) {
            Row {
                sidebar {}
                Box(Modifier.weight(1f)) { content(null) }
            }
        } else {
            val drawer = rememberDrawerState(DrawerValue.Closed)
            ModalNavigationDrawer({ sidebar { scope.launch { drawer.close() } } }, drawerState = drawer) {
                content { scope.launch { drawer.open() } }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 24.dp).widthIn(max = 480.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SnackbarHost(snack)
            UpdateBanner(app.updater)
        }
    }

    notein?.let { state -> NoteinDialog(state, onDismiss = app.notein::dismiss) }

    if (creating) {
        NotebookDialog(app, { creating = false }) { title, cover, template, tone, format ->
            creating = false
            app.settings.update { it.copy(lastTemplate = template, lastTone = tone, lastFormat = format) }
            onOpen(repo.create(title, folder?.id, cover, template, tone, format).id)
        }
    }
    renaming?.let { n ->
        TextPrompt(str(R.string.rename_notebook), str(R.string.title), n.title, str(R.string.rename), { renaming = null }) { t ->
            repo.edit(n.id) { it.copy(title = t) }
            renaming = null
        }
    }
    dressing?.let { n ->
        CoverDialog(n, { dressing = null }) { c ->
            repo.edit(n.id) { it.copy(cover = c) }
            dressing = null
        }
    }
    moving?.let { n ->
        MoveDialog(n, tree, { moving = null }, onNewFolder = { moving = null; folderEdit = newFolder(folder) }) { target ->
            repo.edit(n.id) { it.copy(folderId = target) }
            moving = null
        }
    }
    deleting?.let { n ->
        Confirm(
            str(R.string.delete_forever_q, n.title), plural(R.plurals.delete_notebook_body, n.pages.size, n.pages.size),
            str(R.string.delete_forever), { deleting = null },
        ) {
            repo.deleteForever(n.id)
            deleting = null
        }
    }
    if (emptying) {
        val all = library.notebooks.filter { it.trashedAt != null }
        Confirm(
            str(R.string.empty_trash_q), plural(R.plurals.empty_trash_body, all.size, all.size),
            str(R.string.empty_trash), { emptying = false },
        ) {
            all.forEach { repo.deleteForever(it.id) }
            emptying = false
        }
    }
    folderEdit?.let { f ->
        FolderDialog(f, isNew = library.folders.none { it.id == f.id }, f.parentId?.let { tree[it]?.name }, { folderEdit = null }) {
            repo.saveFolder(it)
            folderEdit = null
        }
    }
    folderDelete?.let { f ->
        val up = tree.parentOf(f.id)
        val withFolders = tree.children(f.id).isNotEmpty()
        Confirm(
            str(R.string.delete_folder_q, f.name),
            when {
                up != null && withFolders -> str(R.string.delete_folder_move_all, up.name)
                up != null -> str(R.string.delete_folder_move, up.name)
                withFolders -> str(R.string.delete_folder_keep_all)
                else -> str(R.string.delete_folder_keep)
            },
            str(R.string.delete_folder), { folderDelete = null },
        ) {
            if (saved == f.id) saved = up?.id ?: ALL
            repo.deleteFolder(f.id)
            folderDelete = null
        }
    }
    busy?.let { BusyOverlay(it) }
}

@Composable
private fun Sidebar(
    library: Library, tree: FolderTree, live: List<NotebookMeta>, section: String, opened: Set<String>, onToggle: (String) -> Unit,
    onPick: (String) -> Unit, onNewFolder: (Folder?) -> Unit, onEditFolder: (Folder) -> Unit, onDeleteFolder: (Folder) -> Unit,
    onSettings: () -> Unit,
) {
    Surface(Modifier.width(252.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
            ).padding(horizontal = 12.dp),
        ) {
            Row(Modifier.padding(start = 12.dp, top = 22.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Stilo", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 27.sp, color = MaterialTheme.colorScheme.primary)
            }
            SideItem(StiloIcons.Library, str(R.string.all_notes), live.size, section == ALL) { onPick(ALL) }
            SideItem(StiloIcons.Clock, str(R.string.recent), null, section == RECENT) { onPick(RECENT) }
            SideItem(StiloIcons.Star, str(R.string.favorites), live.count { it.favorite }, section == FAVORITE) { onPick(FAVORITE) }
            SideItem(StiloIcons.Trash, str(R.string.trash), library.notebooks.size - live.size, section == TRASH) { onPick(TRASH) }
            Row(Modifier.padding(start = 12.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    str(R.string.folders), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToolButton(StiloIcons.Plus, str(R.string.new_folder), tint = MaterialTheme.colorScheme.onSurfaceVariant) { onNewFolder(null) }
            }
            LazyColumn(Modifier.weight(1f)) {
                items(tree.ordered { it in opened }, key = { it.first.id }) { (f, depth) ->
                    var menu by remember { mutableStateOf(false) }
                    val nested = tree.children(f.id).isNotEmpty()
                    val ids = tree.descendants(f.id) + f.id
                    Box(Modifier.animateItem()) {
                        SideItem(
                            StiloIcons.Folder, f.name, live.count { it.folderId in ids }, section == f.id, cloth(f.color), { menu = true },
                            indent = depth, folderRow = true, expanded = if (nested) f.id in opened else null, onExpand = { onToggle(f.id) },
                        ) { onPick(f.id) }
                        Menu(menu, { menu = false }) {
                            MenuItem(str(R.string.new_subfolder), StiloIcons.FolderPlus) { menu = false; onNewFolder(f) }
                            MenuItem(str(R.string.edit_folder), StiloIcons.Edit) { menu = false; onEditFolder(f) }
                            MenuItem(str(R.string.delete_folder), StiloIcons.Trash, danger = true) { menu = false; onDeleteFolder(f) }
                        }
                    }
                }
                if (library.folders.isEmpty()) item {
                    Text(
                        str(R.string.folders_hint), Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            SideItem(StiloIcons.Gear, str(R.string.settings), null, false, onClick = onSettings)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SideItem(
    icon: ImageVector, label: String, count: Int?, selected: Boolean, tint: Color? = null, onLong: (() -> Unit)? = null,
    indent: Int = 0, folderRow: Boolean = false, expanded: Boolean? = null, onExpand: () -> Unit = {}, onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val fg by animateColorAsState(if (selected) scheme.onPrimaryContainer else scheme.onSurface, tween(220), label = "testo")
    val bg by animateColorAsState(if (selected) scheme.primaryContainer else scheme.primaryContainer.copy(alpha = 0f), tween(220), label = "sfondo")
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(MaterialTheme.shapes.small)
            .background(bg)
            .combinedClickable(onLongClick = onLong, onLongClickLabel = onLong?.let { str(R.string.actions) }, onClick = onClick)
            .padding(start = 12.dp + 18.dp * indent.coerceAtMost(4), end = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(21.dp), tint = tint ?: fg)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null && count > 0) Text("$count", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        if (folderRow) {
            // Lo spazio della freccia c'è sempre, così i numeri restano in colonna.
            Box(Modifier.size(30.dp).offset(x = 6.dp), contentAlignment = Alignment.Center) {
                if (expanded != null) {
                    val turn by animateFloatAsState(if (expanded) 90f else 0f, label = "freccia")
                    Box(
                        Modifier.fillMaxSize().clip(CircleShape)
                            .clickable(onClickLabel = if (expanded) str(R.string.collapse_x, label) else str(R.string.expand_x, label), onClick = onExpand),
                        contentAlignment = Alignment.Center,
                    ) { Icon(StiloIcons.Chevron, null, Modifier.size(18.dp).rotate(turn), tint = scheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, modifier: Modifier, onChange: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    BasicTextField(
        query, onChange, singleLine = true, cursorBrush = SolidColor(scheme.primary),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
        modifier = modifier.semantics { contentDescription = str(R.string.search_title) },
        decorationBox = { field ->
            Row(
                Modifier.height(44.dp).clip(CircleShape).background(scheme.surface).padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(StiloIcons.Search, null, Modifier.size(19.dp), tint = scheme.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(str(R.string.search_title), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    field()
                }
                if (query.isNotEmpty()) ToolButton(StiloIcons.Close, str(R.string.clear_search)) { onChange("") }
            }
        },
    )
}

@Composable
private fun SortButton(byName: Boolean, onChange: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(StiloIcons.Sort, str(R.string.sort)) { open = true }
        Menu(open, { open = false }) {
            MenuItem(str(R.string.sort_created), if (byName) StiloIcons.Clock else StiloIcons.Check) { open = false; onChange(false) }
            MenuItem(str(R.string.title), if (byName) StiloIcons.Check else StiloIcons.Text) { open = false; onChange(true) }
        }
    }
}

@Composable
private fun NewButton(onNotebook: () -> Unit, onQuick: () -> Unit, onPdf: () -> Unit, onNotein: () -> Unit, onFolder: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Button({ open = true }, Modifier.height(44.dp), contentPadding = PaddingValues(start = 14.dp, end = 20.dp)) {
            Icon(StiloIcons.Plus, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(str(R.string.new_item))
        }
        Menu(open, { open = false }) {
            MenuItem(str(R.string.notebook), StiloIcons.Notebook) { open = false; onNotebook() }
            MenuItem(str(R.string.quick_note), StiloIcons.Lightning) { open = false; onQuick() }
            MenuItem(str(R.string.import_pdf), StiloIcons.PdfFile) { open = false; onPdf() }
            MenuItem(str(R.string.import_notein), StiloIcons.Import) { open = false; onNotein() }
            MenuItem(str(R.string.folder), StiloIcons.FolderPlus) { open = false; onFolder() }
        }
    }
}

@Composable
private fun NotebookCard(
    app: StiloApp, n: NotebookMeta, modifier: Modifier, folder: Folder?, folderLabel: String, onOpen: () -> Unit,
    menuItems: @Composable (dismiss: () -> Unit) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val versions by app.repo.thumbs.collectAsState()
    val preview = n.cover.pattern == CoverPattern.PREVIEW
    val thumb by produceState<ImageBitmap?>(null, n.id, preview, versions[n.id]) {
        if (preview) value = app.repo.loadThumb(n.id)?.asImageBitmap()
    }
    val open = { if (n.trashedAt != null) menu = true else onOpen() }
    // Premuta, la copertina si abbassa appena, e torna su con un piccolo rimbalzo.
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val sink by animateFloatAsState(
        if (pressed || menu) 0.95f else 1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "pressione",
    )
    Column(modifier) {
        Box(Modifier.graphicsLayer { scaleX = sink; scaleY = sink }) {
            NotebookCover(
                n.cover, n.title, thumb, n.pages.firstOrNull(),
                Modifier.fillMaxWidth().combinedClickable(
                    interactionSource = press, indication = LocalIndication.current,
                    onClickLabel = str(R.string.open_x, n.title), onLongClickLabel = str(R.string.actions), onLongClick = { menu = true }, onClick = open,
                ),
            )
            FavoriteBadge(n.favorite, Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Box(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Column(Modifier.padding(top = 7.dp, start = 2.dp)) {
                Text(
                    // Va a capo tra le parole, con le due righe bilanciate; oltre la seconda si accorcia.
                    n.title, Modifier.padding(end = 40.dp), style = MaterialTheme.typography.titleSmall.copy(lineBreak = LineBreak.Heading),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val pages = plural(R.plurals.pages, n.pages.size, n.pages.size)
                Text(
                    "${whenText(n.born)}, $pages", Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (folder != null) Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(StiloIcons.Folder, null, Modifier.size(14.dp), tint = cloth(folder.color))
                    Text(
                        folderLabel, Modifier.padding(start = 5.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-4).dp)) {
                ToolButton(StiloIcons.More, str(R.string.actions_for, n.title), tint = MaterialTheme.colorScheme.onSurfaceVariant) { menu = true }
                Menu(menu, { menu = false }) { menuItems { menu = false } }
            }
        }
    }
}

/** La stella dei preferiti: entra con un piccolo rimbalzo. */
@Composable
private fun FavoriteBadge(visible: Boolean, modifier: Modifier) {
    AnimatedVisibility(
        visible, modifier,
        enter = scaleIn(spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium)) + fadeIn(),
        exit = scaleOut(tween(150)) + fadeOut(tween(150)),
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(Color(0xE6FFFFFF)),
            contentAlignment = Alignment.Center,
        ) { Icon(StiloIcons.StarFilled, str(R.string.favorite), Modifier.size(17.dp), tint = Color(0xFFF2B200)) }
    }
}

/** La data di creazione; per i quaderni salvati prima che ci fosse, l'ultima modifica. */
private val NotebookMeta.born get() = created.takeIf { it > 0 } ?: modified

private fun whenText(time: Long): String {
    val zone = ZoneId.systemDefault()
    val at = Instant.ofEpochMilli(time).atZone(zone)
    val today = LocalDate.now(zone)
    return when {
        at.toLocalDate() == today -> str(R.string.today_at, at.format(DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)))
        at.toLocalDate() == today.minusDays(1) -> str(R.string.yesterday)
        at.year == today.year -> at.format(DateTimeFormatter.ofPattern(str(R.string.date_day_month), Locale.getDefault()))
        else -> at.format(DateTimeFormatter.ofPattern(str(R.string.date_full), Locale.getDefault()))
    }
}

@Composable
private fun Empty(section: String, query: String, nothingAtAll: Boolean, onNotebook: () -> Unit, onQuick: () -> Unit) {
    when {
        query.isNotBlank() -> CenterMessage(str(R.string.no_results), str(R.string.no_results_body, query.trim()))
        section == TRASH -> CenterMessage(str(R.string.trash_empty), plural(R.plurals.trash_empty_body, Repository.TRASH_DAYS, Repository.TRASH_DAYS))
        section == FAVORITE && !nothingAtAll ->
            CenterMessage(str(R.string.no_favorites), str(R.string.no_favorites_body))
        else -> Column(
            Modifier.fillMaxSize().padding(bottom = 60.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NotebookCover(Cover(0, CoverPattern.BAND), str(R.string.first_notebook), null, null, Modifier.width(150.dp))
            Spacer(Modifier.height(26.dp))
            Text(
                if (nothingAtAll) str(R.string.start_writing) else str(R.string.folder_empty), style = MaterialTheme.typography.titleLarge,
            )
            Text(
                str(R.string.empty_body),
                Modifier.padding(top = 6.dp, bottom = 20.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onNotebook) { Text(str(R.string.create_notebook)) }
                TextButton(onQuick) { Text(str(R.string.quick_note)) }
            }
        }
    }
}

/** Una sottocartella in cima alla cartella aperta. */
@Composable
private fun FolderChip(f: Folder, count: Int, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.height(52.dp).widthIn(min = 164.dp, max = 320.dp).clip(MaterialTheme.shapes.medium).background(scheme.surface)
            .clickable(onClickLabel = str(R.string.open_folder_x, f.name), onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(StiloIcons.Folder, null, Modifier.size(22.dp), tint = cloth(f.color))
        Text(f.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count > 0) Text("$count", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
    }
}

/** Avanzamento e risultato dell'importazione da Notein. Mentre lavora non si chiude: resta visibile il conteggio. */
@Composable
private fun NoteinDialog(state: NoteinImport.State, onDismiss: () -> Unit) {
    if (state.running) {
        val count = when (state.notes) {
            0 -> str(R.string.notein_reading)
            else -> plural(R.plurals.notein_progress, state.notes, state.notes)
        }
        BusyOverlay(if (state.current != null) "$count\n${state.current}" else count)
        return
    }
    StiloDialog(str(R.string.import_notein), onDismiss, 460.dp, actions = { Button(onDismiss) { Text(str(R.string.ok)) } }) {
        Text(state.summary.orEmpty(), style = MaterialTheme.typography.bodyLarge)
        if (state.notes > 0) {
            Spacer(Modifier.height(12.dp))
            Text(
                str(R.string.notein_after),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
