package com.matteo.stilo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.matteo.stilo.editor.NoteDocument
import com.matteo.stilo.editor.PageState
import com.matteo.stilo.R
import com.matteo.stilo.str

private enum class PanelMode { PAGES, BOOKMARKS, OUTLINE }

/** Miniature delle pagine, con riordino, segnalibri ed eliminazione, e sommario del quaderno. */
@Composable
fun PagesPanel(
    doc: NoteDocument,
    onGo: (Int) -> Unit,
    onAdd: () -> Unit,
    onDelete: (Int) -> Unit,
    onPaper: (PageState) -> Unit,
    onHeading: (PageState) -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(PanelMode.PAGES) }
    val marked = mode == PanelMode.BOOKMARKS
    val outline = mode == PanelMode.OUTLINE
    val list = rememberLazyListState()
    val shown = when (mode) {
        PanelMode.PAGES -> doc.pages.toList()
        PanelMode.BOOKMARKS -> doc.pages.filter { it.meta.bookmarked }
        PanelMode.OUTLINE -> doc.pages.filter { it.meta.heading != null }
    }
    LaunchedEffect(mode) {
        val i = shown.indexOfFirst { it === doc.pages.getOrNull(doc.currentPage) }
        if (i >= 0) list.scrollToItem(i)
    }
    val width by animateDpAsState(if (outline) 300.dp else 228.dp, spring(0.8f, 500f), label = "larghezza")
    Surface(
        Modifier.width(width).fillMaxHeight(), DrawerDefaults.shape,
        MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 3.dp,
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    str(if (marked) R.string.bookmarks else if (outline) R.string.outline else R.string.pages_title),
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                ToolButton(StiloIcons.Outline, str(if (outline) R.string.show_all_pages else R.string.outline), selected = outline) {
                    mode = if (outline) PanelMode.PAGES else PanelMode.OUTLINE
                }
                ToolButton(
                    if (marked) StiloIcons.BookmarkFilled else StiloIcons.Bookmark,
                    if (marked) str(R.string.show_all_pages) else str(R.string.show_bookmarks),
                    tint = if (marked) LocalExtras.current.marker else null,
                ) { mode = if (marked) PanelMode.PAGES else PanelMode.BOOKMARKS }
                if (!outline) ToolButton(StiloIcons.Plus, str(R.string.add_page), onClick = onAdd)
            }
            if (outline) {
                doc.pages.getOrNull(doc.currentPage)?.takeIf { it.meta.heading == null }?.let { page ->
                    TextButton({ onHeading(page) }, Modifier.padding(horizontal = 8.dp)) {
                        Icon(StiloIcons.Plus, null, Modifier.size(18.dp))
                        Text(str(R.string.outline_add), Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (shown.isEmpty()) {
                Text(
                    str(if (outline) R.string.outline_empty else R.string.no_bookmarks),
                    Modifier.padding(18.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (outline) LazyColumn(state = list, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 28.dp)) {
                items(shown, key = { it.id }) { page ->
                    val index = doc.pages.indexOf(page)
                    HeadingRow(doc, page, index, index == doc.currentPage, Modifier.animateItem(), { onGo(index) }, { onHeading(page) })
                }
            } else LazyColumn(
                state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(shown, key = { it.id }) { page ->
                    val index = doc.pages.indexOf(page)
                    PageThumb(doc, page, index, index == doc.currentPage, Modifier.animateItem(), { onGo(index) }, { onDelete(index) }, { onPaper(page) }, { onHeading(page) })
                }
            }
        }
    }
}

/** Una voce del sommario, rientrata secondo il suo livello. */
@Composable
private fun HeadingRow(
    doc: NoteDocument, page: PageState, index: Int, current: Boolean, modifier: Modifier, onGo: () -> Unit, onRename: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val level = page.meta.level
    val heading = page.meta.heading.orEmpty()
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .combinedClickable(onLongClick = { menu = true }, onLongClickLabel = str(R.string.page_actions), onClick = onGo)
            .padding(start = (10 + level * 18).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            heading, Modifier.weight(1f).padding(vertical = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = if (level == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            color = if (current) scheme.primary else scheme.onSurface,
        )
        Text("${index + 1}", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelMedium, color = if (current) scheme.primary else scheme.onSurfaceVariant)
        Box {
            ToolButton(StiloIcons.More, str(R.string.page_actions_n, index + 1)) { menu = true }
            Menu(menu, { menu = false }) {
                MenuItem(str(R.string.rename), StiloIcons.Edit) { menu = false; onRename() }
                MenuItem(str(R.string.outline_in), StiloIcons.ArrowRight, enabled = level < NoteDocument.MAX_LEVEL) { menu = false; doc.setHeading(page, heading, level + 1) }
                MenuItem(str(R.string.outline_out), StiloIcons.ArrowLeft, enabled = level > 0) { menu = false; doc.setHeading(page, heading, level - 1) }
                MenuItem(str(R.string.outline_remove), StiloIcons.Trash, danger = true) { menu = false; doc.setHeading(page, null) }
            }
        }
    }
}

@Composable
private fun PageThumb(
    doc: NoteDocument, page: PageState, index: Int, current: Boolean, modifier: Modifier,
    onGo: () -> Unit, onDelete: () -> Unit, onPaper: () -> Unit, onHeading: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(page) { doc.ensurePreview(page) }
    val edge by animateColorAsState(if (current) scheme.primary else scheme.outlineVariant, tween(200), label = "bordo")
    Column(modifier) {
        Box {
            Box(
                Modifier.fillMaxWidth().aspectRatio(page.width / page.height)
                    .shadow(2.dp, MaterialTheme.shapes.extraSmall)
                    .clip(MaterialTheme.shapes.extraSmall).background(Color(page.meta.tone.paper))
                    .border(if (current) 2.5.dp else 1.dp, edge, MaterialTheme.shapes.extraSmall)
                    .combinedClickable(onLongClick = { menu = true }, onLongClickLabel = str(R.string.page_actions), onClick = onGo)
                    .semantics { contentDescription = str(R.string.page_n, index + 1) },
            ) {
                page.preview?.let { Image(it.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds) }
            }
            if (page.meta.bookmarked) {
                Icon(
                    StiloIcons.BookmarkFilled, str(R.string.bookmarked), Modifier.align(Alignment.TopEnd).padding(end = 8.dp).size(22.dp),
                    tint = LocalExtras.current.marker,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${index + 1}", Modifier.weight(1f).padding(start = 2.dp), style = MaterialTheme.typography.labelMedium,
                color = if (current) scheme.primary else scheme.onSurfaceVariant,
            )
            Box {
                ToolButton(StiloIcons.More, str(R.string.page_actions_n, index + 1)) { menu = true }
                Menu(menu, { menu = false }) {
                    MenuItem(str(R.string.duplicate), StiloIcons.Duplicate) { menu = false; doc.duplicatePage(index) }
                    MenuItem(str(R.string.move_up), StiloIcons.ArrowUp, enabled = index > 0) { menu = false; doc.movePage(index, index - 1) }
                    MenuItem(str(R.string.move_down), StiloIcons.ArrowDown, enabled = index < doc.pages.size - 1) { menu = false; doc.movePage(index, index + 1) }
                    MenuItem(if (page.meta.bookmarked) str(R.string.remove_bookmark) else str(R.string.add_bookmark), StiloIcons.Bookmark) {
                        menu = false
                        doc.toggleBookmark(page)
                    }
                    MenuItem(str(if (page.meta.heading == null) R.string.outline_add_page else R.string.outline_rename), StiloIcons.Outline) { menu = false; onHeading() }
                    MenuItem(str(R.string.change_paper), StiloIcons.Paper, enabled = page.meta.pdfAsset == null) { menu = false; onPaper() }
                    MenuItem(str(R.string.delete), StiloIcons.Trash, danger = true, enabled = doc.pages.size > 1) { menu = false; onDelete() }
                }
            }
        }
    }
}
