package com.matteo.stilo.ui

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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import com.matteo.stilo.editor.NoteDocument
import com.matteo.stilo.editor.PageState
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Miniature delle pagine, con riordino, segnalibri ed eliminazione. */
@Composable
fun PagesPanel(
    doc: NoteDocument,
    onGo: (Int) -> Unit,
    onAdd: () -> Unit,
    onDelete: (Int) -> Unit,
    onPaper: (PageState) -> Unit,
) {
    var marked by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val shown = if (marked) doc.pages.filter { it.meta.bookmarked } else doc.pages.toList()
    LaunchedEffect(marked) {
        val i = shown.indexOfFirst { it === doc.pages.getOrNull(doc.currentPage) }
        if (i >= 0) list.scrollToItem(i)
    }
    Surface(Modifier.width(216.dp).fillMaxHeight(), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (marked) str(R.string.bookmarks) else str(R.string.pages_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                ToolButton(
                    if (marked) StiloIcons.BookmarkFilled else StiloIcons.Bookmark,
                    if (marked) str(R.string.show_all_pages) else str(R.string.show_bookmarks),
                    tint = if (marked) LocalExtras.current.marker else null,
                ) { marked = !marked }
                ToolButton(StiloIcons.Plus, str(R.string.add_page), onClick = onAdd)
            }
            if (shown.isEmpty()) {
                Text(
                    str(R.string.no_bookmarks),
                    Modifier.padding(18.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(
                state = list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(shown, key = { it.id }) { page ->
                    val index = doc.pages.indexOf(page)
                    PageThumb(doc, page, index, index == doc.currentPage, Modifier.animateItem(), { onGo(index) }, { onDelete(index) }, { onPaper(page) })
                }
            }
        }
    }
}

@Composable
private fun PageThumb(
    doc: NoteDocument, page: PageState, index: Int, current: Boolean, modifier: Modifier,
    onGo: () -> Unit, onDelete: () -> Unit, onPaper: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(page) { doc.ensurePreview(page) }
    Column(modifier) {
        Box {
            Box(
                Modifier.fillMaxWidth().aspectRatio(page.width / page.height)
                    .shadow(2.dp, MaterialTheme.shapes.extraSmall)
                    .clip(MaterialTheme.shapes.extraSmall).background(Color(page.meta.tone.paper))
                    .border(if (current) 2.5.dp else 1.dp, if (current) scheme.primary else scheme.outlineVariant, MaterialTheme.shapes.extraSmall)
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
                ToolButton(StiloIcons.More, str(R.string.page_actions_n, index + 1), tint = scheme.onSurfaceVariant) { menu = true }
                Menu(menu, { menu = false }) {
                    MenuItem(str(R.string.duplicate), StiloIcons.Duplicate) { menu = false; doc.duplicatePage(index) }
                    MenuItem(str(R.string.move_up), StiloIcons.ArrowUp, enabled = index > 0) { menu = false; doc.movePage(index, index - 1) }
                    MenuItem(str(R.string.move_down), StiloIcons.ArrowDown, enabled = index < doc.pages.size - 1) { menu = false; doc.movePage(index, index + 1) }
                    MenuItem(if (page.meta.bookmarked) str(R.string.remove_bookmark) else str(R.string.add_bookmark), StiloIcons.Bookmark) {
                        menu = false
                        doc.toggleBookmark(page)
                    }
                    MenuItem(str(R.string.change_paper), StiloIcons.Paper, enabled = page.meta.pdfAsset == null) { menu = false; onPaper() }
                    MenuItem(str(R.string.delete), StiloIcons.Trash, danger = true, enabled = doc.pages.size > 1) { menu = false; onDelete() }
                }
            }
        }
    }
}
