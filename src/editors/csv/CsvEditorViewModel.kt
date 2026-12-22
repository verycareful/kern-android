package dev.kern.editors.csv

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kern.shared.EditableSheet
import dev.kern.shared.SheetCells
import dev.kern.shared.find.CellRef
import dev.kern.shared.find.FindMark
import dev.kern.shared.find.FindMessages
import dev.kern.shared.find.FindSearch
import dev.kern.shared.find.FindState
import dev.kern.shared.find.GridFindTarget
import dev.kern.shared.find.GridSearch
import dev.kern.shared.find.SegmentMatch
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.place.PlaceKeeper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiReasonOrNull

/**
 * Holds the editable CSV grid and drives load/save/export. File I/O runs off the
 * main thread; the grid is Compose snapshot state so cell edits recompose directly.
 */
class CsvEditorViewModel(app: Application) : AndroidViewModel(app), GridFindTarget {

    private var grid by mutableStateOf(EditableSheet(SheetCells.blank()))

    /** The grid by rows, for the screen and find. */
    val rows: List<List<String>> get() = grid

    override val find = FindState()

    /** The matches, searched off the main thread and grouped by cell for painting. */
    internal val search = FindSearch(viewModelScope, find, groupOf = { ref: CellRef -> ref }) { GridSearch.cells(listOf(rows)) }
    private val matches: List<SegmentMatch<CellRef>> get() = search.matches

    override val matchCount: Int get() = matches.size
    override val matchesCapped: Boolean get() = search.capped
    override val canReplace: Boolean get() = true
    override val currentCell: CellRef? get() = matches.getOrNull(find.currentIn(matches.size))?.key

    override fun cellMark(sheet: Int, row: Int, col: Int): FindMark {
        val ref = CellRef(sheet, row, col)
        return when {
            ref == currentCell -> FindMark.CURRENT
            search.hasGroup(ref) -> FindMark.MATCH
            else -> FindMark.NONE
        }
    }

    override fun replaceCurrent() {
        val finder = find.finder ?: return
        val match = matches.getOrNull(find.currentIn(matches.size)) ?: return
        val ref = match.key
        if (ref.row !in grid.indices || ref.col !in 0 until grid.columnCount) return
        finder.replaceAt(grid[ref.row, ref.col], match.match, find.replacement)
            .onSuccess {
                grid[ref.row, ref.col] = it
                dirty = true
                find.message = null
                find.reveal()
            }
            .onFailure { find.message = FindMessages.failed(it) }
    }

    override fun replaceAll() {
        val finder = find.finder ?: return
        GridSearch.replaceAll(finder, listOf(rows), find.replacement)
            .onSuccess { result ->
                for ((ref, value) in result.values) grid[ref.row, ref.col] = value
                if (result.values.isNotEmpty()) dirty = true
                find.message = GridSearch.replacedMessage(result, find.deletes)
            }
            .onFailure { find.message = FindMessages.failed(it) }
    }

    var fileName by mutableStateOf("")
        private set
    var loading by mutableStateOf(true)
        private set
    var dirty by mutableStateOf(false)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    var selectedRow by mutableIntStateOf(0)
        private set
    var selectedCol by mutableIntStateOf(0)
        private set

    private var uri: Uri? = null
    private var started = false

    var colWidths by mutableStateOf<Map<Int, Float>>(emptyMap())
        private set
    var rowHeights by mutableStateOf<Map<Int, Float>>(emptyMap())
        private set

    val columnCount: Int get() = grid.columnCount

    /** Where the reader is in the document. */
    val places = PlaceKeeper(app, viewModelScope)

    override fun onCleared() = places.close()

    /** Loads the document once for the URI in an editor route argument (safe to call on recomposition). */
    fun start(routeArgument: String?) {
        if (started) return
        started = true
        val ctx = getApplication<Application>()
        val decoded = DocumentIo.fromRouteArgument(routeArgument)
        if (decoded == null) {
            loading = false
            error = uiText(R.string.open_no_file)
            return
        }
        uri = decoded
        viewModelScope.launch {
            // Read apart from the content, so a file that fails to open still shows its name.
            var name = ""
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    DocumentIo.tryPersist(ctx, decoded)
                    places.open(decoded)
                    name = DocumentIo.displayName(ctx, decoded)
                    name to EditableSheet(DocumentIo.openReader(ctx, decoded).use(CsvDocument::read))
                }
            }
            result.onSuccess { (name, opened) ->
                fileName = name
                grid = opened
                selectedRow = 0
                selectedCol = 0
                loading = false
            }.onFailure {
                fileName = name
                error = it.uiReason(uiText(R.string.open_failed_file))
                loading = false
            }
        }
    }

    fun select(row: Int, col: Int) {
        selectedRow = row
        selectedCol = col
    }

    fun selectedValue(): String = rows.getOrNull(selectedRow)?.getOrNull(selectedCol) ?: ""

    fun editSelected(value: String) {
        if (selectedRow !in grid.indices || selectedCol !in 0 until grid.columnCount) return
        if (grid[selectedRow, selectedCol] != value) {
            grid[selectedRow, selectedCol] = value
            dirty = true
        }
    }

    fun resizeColumn(c: Int, dp: Float) {
        colWidths = colWidths + (c to dp)
    }

    fun resizeRow(r: Int, dp: Float) {
        rowHeights = rowHeights + (r to dp)
    }

    fun autoResizeColumn(c: Int) {
        var maxLen = 4
        for (row in rows) {
            val cell = row.getOrNull(c) ?: continue
            if (cell.length > maxLen) maxLen = cell.length
        }
        resizeColumn(c, (maxLen * 8f + 24f).coerceIn(40f, 600f))
    }

    fun autoResizeRow(r: Int) {
        val row = rows.getOrNull(r) ?: return
        var maxLines = 1
        for (cell in row) {
            val lines = cell.count { it == '\n' } + 1
            if (lines > maxLines) maxLines = lines
        }
        resizeRow(r, (maxLines * 20f + 16f).coerceIn(24f, 400f))
    }

    /** Inserts a blank row just below the selected row (appends if nothing useful is selected). */
    fun addRow() {
        grid.insertRow((selectedRow + 1).coerceIn(0, grid.size))
        dirty = true
    }

    /** Inserts a blank column just to the right of the selected column. */
    fun addColumn() {
        grid.insertColumn((selectedCol + 1).coerceIn(0, grid.columnCount))
        dirty = true
    }

    /** Writes back to the original URI. */
    fun save(onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val target = uri ?: run { onResult(false, uiText(R.string.save_nothing)); return }
        write(target) { ok, msg ->
            if (ok) dirty = false
            onResult(ok, msg)
        }
    }

    /** Writes a copy to a user-chosen URI (Save as). */
    fun exportTo(target: Uri, onResult: (ok: Boolean, message: UiText?) -> Unit) = write(target, onResult)

    private fun write(target: Uri, onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val ctx = getApplication<Application>()
        val snapshot = grid.frozen()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { DocumentIo.writeText(ctx, target, CsvDocument.toCsv(snapshot)) }
            }
            onResult(result.isSuccess, result.exceptionOrNull()?.uiReasonOrNull())
        }
    }
}
