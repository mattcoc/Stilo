package com.matteo.stilo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.matteo.stilo.R
import com.matteo.stilo.data.PenKind
import com.matteo.stilo.data.SettingsStore
import com.matteo.stilo.data.Tool
import com.matteo.stilo.editor.EditorHost
import com.matteo.stilo.editor.NoteDocument
import com.matteo.stilo.str

/** A schermo intero restano gli strumenti che servono mentre si scrive: in colonna accanto al foglio, in riga sui telefoni. */
@Composable
fun FocusTools(store: SettingsStore, host: EditorHost, doc: NoteDocument, vertical: Boolean, modifier: Modifier = Modifier) {
    val s = store.value
    /** L'ultima penna usata che non è l'evidenziatore. */
    var writing by remember { mutableStateOf(s.pen.takeIf { it != PenKind.HIGHLIGHTER } ?: PenKind.FOUNTAIN) }
    if (s.pen != PenKind.HIGHLIGHTER) writing = s.pen

    fun use(tool: Tool, pen: PenKind = s.pen) {
        if (tool != s.tool) {
            host.finishText()
            host.clearSelection()
        }
        store.update { it.copy(tool = tool, pen = pen) }
    }

    val inking = s.tool == Tool.PEN
    val tools: @Composable () -> Unit = {
        ToolButton(StiloIcons.Edit, writing.label, selected = inking && s.pen != PenKind.HIGHLIGHTER) { use(Tool.PEN, writing) }
        ToolButton(StiloIcons.Marker, PenKind.HIGHLIGHTER.label, selected = inking && s.pen == PenKind.HIGHLIGHTER) { use(Tool.PEN, PenKind.HIGHLIGHTER) }
        ToolButton(StiloIcons.Eraser, str(R.string.eraser), selected = s.tool == Tool.ERASER) { use(Tool.ERASER) }
        ToolButton(StiloIcons.Lasso, str(R.string.lasso), selected = s.tool == Tool.LASSO) { use(Tool.LASSO) }
        FocusRule(vertical)
        val preset = s.preset(s.pen)
        preset.colors.forEachIndexed { i, c ->
            Swatch(Color(c), i == preset.colorIndex, str(R.string.color_n, i + 1), 20.dp) {
                use(Tool.PEN)
                store.update { it.withPreset(it.pen, it.preset(it.pen).copy(colorIndex = i)) }
            }
        }
        FocusRule(vertical)
        ToolButton(StiloIcons.Undo, str(R.string.undo), enabled = doc.canUndo) { host.undo() }
        ToolButton(StiloIcons.Redo, str(R.string.redo), enabled = doc.canRedo) { host.redo() }
    }
    Surface(modifier, RoundedCornerShape(26.dp), MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 3.dp) {
        if (vertical) Column(Modifier.verticalScroll(rememberScrollState()).padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally) { tools() }
        else Row(Modifier.horizontalScroll(rememberScrollState()).padding(5.dp), verticalAlignment = Alignment.CenterVertically) { tools() }
    }
}

@Composable
private fun FocusRule(vertical: Boolean) {
    val line = MaterialTheme.colorScheme.outlineVariant
    if (vertical) Box(Modifier.padding(vertical = 6.dp).width(22.dp).height(1.dp).background(line)) else VerticalRule()
}
