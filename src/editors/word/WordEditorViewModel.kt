package dev.kern.editors.word

import dev.kern.shared.spell.Misspelt
import dev.kern.shared.spell.SpellSession
import dev.kern.shared.spell.Spelling
import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kern.shared.find.FindMessage
import dev.kern.shared.find.FindMessages
import dev.kern.shared.find.FindState
import dev.kern.shared.find.FindTarget
import dev.kern.shared.find.SegmentMatch
import dev.kern.shared.find.FindSearch
import dev.kern.shared.find.replaceAll
import dev.kern.shared.find.replaceAt
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.place.PlaceKeeper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.i18n.uiQuantity
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiReasonOrNull

/**
 * Word editor state with full rich-text character formatting, paragraph/list styles,
 * interactive table mutations, find & replace, undo/redo history, and word counts.
 */
class WordEditorViewModel(app: Application) : AndroidViewModel(app), FindTarget {

    var fileName by mutableStateOf("")
        private set
    var loading by mutableStateOf(true)
        private set
    var dirty by mutableStateOf(false)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set

    /** Body blocks in order. */
    var blocks by mutableStateOf<List<WordDocument.Block>>(emptyList())
        private set

    /** Editable paragraph values, keyed by block index. */
    val fields = mutableStateMapOf<Int, TextFieldValue>()

    /** Paragraph properties (kind, alignment, list type, indent), keyed by block index. */
    val paraProps = mutableStateMapOf<Int, WordDocument.ParaProps>()

    /** Editable table cell states, keyed by block index. */
    val tableStates = mutableStateMapOf<Int, WordDocument.TableEdit>()

    var focusedIndex by mutableStateOf<Int?>(null)
        private set

    /** Most-recently-used colours (6-hex), newest first. */
    var recentColors by mutableStateOf<List<String>>(emptyList())
        private set

    /** User-editable custom colour slots. */
    val customSlots = mutableStateListOf<String?>(null, null)

    // ---- Undo / Redo --------------------------------------------------------

    /**
     * One undo step: for each block a change touched, the value it had before the change
     * (null where the map had no entry). Blocks the change left alone are not stored.
     */
    private class Step(
        val fields: Map<Int, TextFieldValue?> = emptyMap(),
        val paraProps: Map<Int, WordDocument.ParaProps?> = emptyMap(),
        val tables: Map<Int, WordDocument.TableEdit?> = emptyMap(),
    )

    private val undoStack = ArrayDeque<Step>()
    private val redoStack = ArrayDeque<Step>()

    /** The paragraph whose keystrokes the newest undo step is still taking, or null. */
    private var typingIn: Int? = null
    private var lastTypedAt = 0L

    /** Milliseconds since boot; tests replace it to control which keystrokes join one step. */
    internal var clock: () -> Long = SystemClock::uptimeMillis

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    // ---- Find & Replace -----------------------------------------------------

    override val find = FindState()

    /** Where a match is: a paragraph ([row] and [col] -1) or one cell of a table. */
    data class WordSpot(val block: Int, val row: Int = -1, val col: Int = -1) {
        val isCell: Boolean get() = row >= 0
    }

    /** The matches, searched off the main thread and grouped by block for the page. */
    internal val search = FindSearch(viewModelScope, find, groupOf = WordSpot::block, segments = ::searchSegments)

    val matches: List<SegmentMatch<WordSpot>> get() = search.matches

    override val matchCount: Int get() = matches.size
    override val matchesCapped: Boolean get() = search.capped
    override val canReplace: Boolean get() = true

    /** The current match, for the page to highlight and scroll to. */
    val currentMatch: SegmentMatch<WordSpot>? get() = matches.getOrNull(find.currentIn(matches.size))

    private fun searchSegments(): Sequence<Pair<WordSpot, CharSequence>> = sequence {
        blocks.forEachIndexed { i, block ->
            when (block) {
                is WordDocument.ParagraphBlock -> yield(WordSpot(i) to (fields[i]?.text ?: block.text))
                is WordDocument.TableBlock -> (tableStates[i]?.rows ?: block.rows).forEachIndexed { r, row ->
                    row.forEachIndexed { c, cell -> yield(WordSpot(i, r, c) to cell) }
                }
                WordDocument.OpaqueBlock, is WordDocument.ImageBlock -> Unit
            }
        }
    }

    // ---- Statistics ---------------------------------------------------------

    /** Words in the document, kept up to date block by block as the text changes. */
    var totalWordCount by mutableIntStateOf(0)
        private set

    /** Characters in the document, kept up to date like [totalWordCount]. */
    var totalCharCount by mutableIntStateOf(0)
        private set

    private var blockWords = IntArray(0)
    private var blockChars = IntArray(0)

    private var uri: Uri? = null
    private var originalBytes: ByteArray? = null
    private var started = false

    /** Where the reader is in the document. */
    val places = PlaceKeeper(app, viewModelScope)

    override fun onCleared() = places.close()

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
                    val bytes = DocumentIo.readBytes(ctx, decoded)
                    Opened(name, bytes, WordDocument.read(bytes).blocks)
                }
            }
            result.onSuccess { opened ->
                fileName = opened.name
                originalBytes = opened.bytes
                blocks = opened.blocks
                fields.clear()
                fields.putAll(opened.fields)
                paraProps.clear()
                paraProps.putAll(opened.paraProps)
                tableStates.clear()
                tableStates.putAll(opened.tables)
                blockWords = opened.words
                blockChars = opened.chars
                totalWordCount = blockWords.sum()
                totalCharCount = blockChars.sum()
                loading = false
            }.onFailure {
                fileName = name
                error = it.uiReason(uiText(R.string.open_failed_document))
                loading = false
            }
        }
    }

    fun setFocus(index: Int) {
        focusedIndex = index
    }

    fun onValueChange(index: Int, value: TextFieldValue) {
        val previous = fields[index] ?: return
        val typed = previous.text != value.text
        if (typed) recordTyping(index)
        // The field reports plain text, so the styles are carried over from the previous value.
        setField(index, value.copy(annotatedString = WordRichText.mergeEdit(previous.annotatedString, value.text)))
        focusedIndex = index
        if (typed) dirty = true
    }

    fun canFormat(): Boolean {
        val idx = focusedIndex ?: return false
        return (blocks.getOrNull(idx) as? WordDocument.ParagraphBlock)?.editable == true
    }

    fun activeStyle(): WordDocument.RunStyle? =
        focusedIndex?.let { fields[it] }?.let { WordRichText.styleAt(it) }

    fun activeParaProps(): WordDocument.ParaProps? =
        focusedIndex?.let { paraProps[it] }

    // ---- Character Formatting -----------------------------------------------

    fun toggleBold() {
        mutateFocused { v ->
            val target = !WordRichText.styleAt(v).bold
            WordRichText.restyleSelection(v) { it.copy(bold = target) }
        }
    }

    fun toggleItalic() {
        mutateFocused { v ->
            val target = !WordRichText.styleAt(v).italic
            WordRichText.restyleSelection(v) { it.copy(italic = target) }
        }
    }

    fun toggleUnderline() {
        mutateFocused { v ->
            val target = !WordRichText.styleAt(v).underline
            WordRichText.restyleSelection(v) { it.copy(underline = target) }
        }
    }

    fun toggleStrike() {
        mutateFocused { v ->
            val target = !WordRichText.styleAt(v).strike
            WordRichText.restyleSelection(v) { it.copy(strike = target) }
        }
    }

    fun setColor(hex: String?) {
        val applied = mutateFocused { v -> WordRichText.restyleSelection(v) { it.copy(colorHex = hex) } }
        if (applied && hex != null) pushRecent(hex)
    }

    fun setFontSize(points: Float?) {
        mutateFocused { v -> WordRichText.restyleSelection(v) { it.copy(sizePt = points) } }
    }

    fun setCustomSlot(slot: Int, input: String): Boolean {
        val hex = WordRichText.normalizeHex(input) ?: return false
        if (slot in customSlots.indices) customSlots[slot] = hex
        setColor(hex)
        return true
    }

    // ---- Paragraph & List Formatting ----------------------------------------

    fun setParagraphKind(kind: WordDocument.Kind) {
        val idx = focusedIndex ?: return
        val current = paraProps[idx] ?: return
        record(Step(paraProps = mapOf(idx to current)))
        val updated = current.copy(kind = kind)
        paraProps[idx] = updated
        dirty = true
    }

    fun setAlignment(align: WordDocument.Align) {
        val idx = focusedIndex ?: return
        val current = paraProps[idx] ?: return
        record(Step(paraProps = mapOf(idx to current)))
        val updated = current.copy(align = align)
        paraProps[idx] = updated
        dirty = true
    }

    fun toggleBulletList() {
        val idx = focusedIndex ?: return
        val current = paraProps[idx] ?: return
        record(Step(paraProps = mapOf(idx to current)))
        val target = if (current.listType == WordDocument.ListType.BULLET) WordDocument.ListType.NONE else WordDocument.ListType.BULLET
        val updated = current.copy(listType = target)
        paraProps[idx] = updated
        dirty = true
    }

    fun toggleNumberedList() {
        val idx = focusedIndex ?: return
        val current = paraProps[idx] ?: return
        record(Step(paraProps = mapOf(idx to current)))
        val target = if (current.listType == WordDocument.ListType.NUMBER) WordDocument.ListType.NONE else WordDocument.ListType.NUMBER
        val updated = current.copy(listType = target)
        paraProps[idx] = updated
        dirty = true
    }

    fun increaseIndent() {
        val idx = focusedIndex ?: return
        val current = paraProps[idx] ?: return
        record(Step(paraProps = mapOf(idx to current)))
        val newIndent = current.indentTwips + 360 // 0.25 in
        val updated = current.copy(indentTwips = newIndent)
        paraProps[idx] = updated
        dirty = true
    }

    fun decreaseIndent() {
        val idx = focusedIndex ?: return
        val current = paraProps[idx] ?: return
        record(Step(paraProps = mapOf(idx to current)))
        val newIndent = (current.indentTwips - 360).coerceAtLeast(0)
        val updated = current.copy(indentTwips = newIndent)
        paraProps[idx] = updated
        dirty = true
    }

    // ---- Table Operations & Dedicated Modal --------------------------------

    var activeTableBlockIndex by mutableStateOf<Int?>(null)
        private set
    private var activeTable by mutableStateOf<WordDocument.TableEdit?>(null)
    val activeTableData: List<List<String>> get() = activeTable?.rows.orEmpty()
    var activeSelectedRow by mutableIntStateOf(0)
    var activeSelectedCol by mutableIntStateOf(0)

    private val activeBlock: WordDocument.TableBlock?
        get() = activeTableBlockIndex?.let { blocks.getOrNull(it) as? WordDocument.TableBlock }

    /** Merged cells tie the table's structure; see [WordDocument.TableBlock]. */
    val activeRowsLocked: Boolean get() = activeBlock?.rowsLocked == true
    val activeColumnsLocked: Boolean get() = activeBlock?.columnsLocked == true

    /** The first column of the table being edited is the rightmost one. */
    val activeTableRightToLeft: Boolean get() = activeBlock?.rightToLeft == true

    /** The grid columns the table being edited has, merged cells counted by their width. */
    val activeColumnCount: Int get() = activeTable?.let { activeBlock?.columnCount(it) } ?: 0

    /** The widths of the grid columns of the table being edited, as the file gives them. */
    val activeColumnWeights: List<Int> get() = activeTable?.let { activeBlock?.columnWeights(it) }.orEmpty()

    fun activeCellSpan(row: Int, col: Int): Int = activeTable?.let { activeBlock?.spanOf(it, row, col) } ?: 1

    fun activeColumnOf(row: Int, col: Int): Int = activeTable?.let { activeBlock?.columnOf(it, row, col) } ?: col

    fun activeColumnsBefore(row: Int): Int = activeTable?.let { activeBlock?.columnsBefore(it, row) } ?: 0

    fun isActiveCellRightToLeft(row: Int, col: Int): Boolean {
        val table = activeTable ?: return false
        if (row !in table.rows.indices || col !in table.rows[row].indices) return false
        return activeBlock?.isCellRightToLeft(table, row, col) == true
    }

    /** The file protects the selected cell of the table being edited. */
    val activeCellReadOnly: Boolean get() = isActiveCellReadOnly(activeSelectedRow, activeSelectedCol)

    private fun isActiveCellReadOnly(row: Int, col: Int): Boolean {
        val table = activeTable ?: return false
        return row in table.rows.indices && activeBlock?.isReadOnly(table, row, col) == true
    }

    /** The file's protection, not a merged cell, keeps a row or column from being added or removed here. */
    val activeTableProtected: Boolean
        get() {
            val table = activeTable ?: return false
            val block = activeBlock ?: return false
            val rows = if (block.rowsLocked) {
                emptyList()
            } else {
                listOf(table.insertRow(activeSelectedRow), table.insertRow(activeSelectedRow + 1), table.deleteRow(activeSelectedRow))
            }
            val columns = if (block.columnsLocked) {
                emptyList()
            } else {
                listOf(table.insertColumn(activeSelectedCol), table.insertColumn(activeSelectedCol + 1), table.deleteColumn(activeSelectedCol))
            }
            return (rows + columns).any { !block.allows(it) }
        }

    fun canInsertTableRow(at: Int): Boolean = canChange { block, table -> block.canInsertRow(table, at) }

    fun canDeleteTableRow(at: Int): Boolean = canChange { block, table -> block.canDeleteRow(table, at) }

    fun canInsertTableColumn(at: Int): Boolean = canChange { block, table -> block.canInsertColumn(table, at) }

    fun canDeleteTableColumn(at: Int): Boolean = canChange { block, table -> block.canDeleteColumn(table, at) }

    private fun canChange(allowed: (WordDocument.TableBlock, WordDocument.TableEdit) -> Boolean): Boolean {
        val table = activeTable ?: return false
        val block = activeBlock ?: return false
        return allowed(block, table)
    }

    fun openTableEditor(blockIndex: Int) {
        val table = tableStates[blockIndex] ?: return
        activeTableBlockIndex = blockIndex
        activeTable = table
        activeSelectedRow = 0
        activeSelectedCol = 0
    }

    fun closeTableEditor() {
        activeTableBlockIndex = null
        activeTable = null
    }

    fun updateActiveTableCell(row: Int, col: Int, text: String) {
        val table = activeTable ?: return
        if (row !in table.rows.indices || col !in table.rows[row].indices) return
        if (isActiveCellReadOnly(row, col)) return
        activeTable = table.setCell(row, col, text)
    }

    fun insertTableRow(atIndex: Int) {
        val table = activeTable ?: return
        val position = atIndex.coerceIn(0, table.rows.size)
        if (!canInsertTableRow(position)) return
        activeTable = table.insertRow(position)
        activeSelectedRow = position
    }

    fun deleteTableRow(atIndex: Int) {
        val table = activeTable ?: return
        if (table.rows.size <= 1 || atIndex !in table.rows.indices || !canDeleteTableRow(atIndex)) return
        activeTable = table.deleteRow(atIndex)
        activeSelectedRow = activeSelectedRow.coerceAtMost(table.rows.size - 2)
    }

    fun insertTableColumn(atIndex: Int) {
        val table = activeTable ?: return
        val position = atIndex.coerceIn(0, table.rows.firstOrNull()?.size ?: 0)
        if (!canInsertTableColumn(position)) return
        activeTable = table.insertColumn(position)
        activeSelectedCol = position
    }

    fun deleteTableColumn(atIndex: Int) {
        val table = activeTable ?: return
        val columns = table.rows.firstOrNull()?.size ?: 0
        if (columns <= 1 || atIndex !in 0 until columns || !canDeleteTableColumn(atIndex)) return
        activeTable = table.deleteColumn(atIndex)
        activeSelectedCol = activeSelectedCol.coerceAtMost(columns - 2)
    }

    fun saveTableEditor() {
        val blockIndex = activeTableBlockIndex ?: return
        val table = activeTable ?: return
        record(Step(tables = mapOf(blockIndex to tableStates[blockIndex])))
        setTable(blockIndex, table)
        dirty = true
        closeTableEditor()
    }

    fun editTableCell(blockIndex: Int, row: Int, col: Int, text: String) {
        val table = tableStates[blockIndex] ?: return
        if (row !in table.rows.indices || col !in table.rows[row].indices) return
        if (table.rows[row][col] == text || isReadOnly(blockIndex, table, row, col)) return
        record(Step(tables = mapOf(blockIndex to table)))
        setTable(blockIndex, table.setCell(row, col, text))
        dirty = true
    }

    private fun isReadOnly(blockIndex: Int, table: WordDocument.TableEdit, row: Int, col: Int): Boolean =
        (blocks[blockIndex] as? WordDocument.TableBlock)?.isReadOnly(table, row, col) == true

    // ---- Find & Replace Actions ---------------------------------------------

    /**
     * Replaces the current match as one undo step. In a paragraph the replacement keeps
     * the formatting of the first character it replaces.
     */
    override fun replaceCurrent() {
        val finder = find.finder ?: return
        val match = currentMatch ?: return
        val spot = match.key
        if (spot.isCell) {
            val table = tableStates[spot.block] ?: return
            val cell = table.rows.getOrNull(spot.row)?.getOrNull(spot.col) ?: return
            if (isReadOnly(spot.block, table, spot.row, spot.col)) {
                find.message = PROTECTED_CELL
                return
            }
            finder.replaceAt(cell, match.match, find.replacement)
                .onSuccess { editTableCell(spot.block, spot.row, spot.col, it); afterReplace() }
                .onFailure { find.message = FindMessages.failed(it) }
            return
        }
        val field = fields[spot.block] ?: run { find.message = READ_ONLY_PARAGRAPH; return }
        finder.replaceAt(field.annotatedString, match.match, find.replacement)
            .onSuccess { replaced ->
                record(Step(fields = mapOf(spot.block to field)))
                setParagraph(spot.block, field, replaced)
                afterReplace()
            }
            .onFailure { find.message = FindMessages.failed(it) }
    }

    /** Replaces every match as one undo step; nothing changes if any replacement fails. */
    override fun replaceAll() {
        val finder = find.finder ?: return
        val replacement = find.replacement
        val outcome = runCatching {
            val paragraphs = HashMap<Int, AnnotatedString>()
            val tables = HashMap<Int, WordDocument.TableEdit>()
            var count = 0
            var readOnly = 0
            var protectedCells = 0
            blocks.forEachIndexed { i, block ->
                when (block) {
                    is WordDocument.ParagraphBlock -> {
                        val field = fields[i]
                        if (field == null) {
                            if (finder.count(block.text) > 0) readOnly++
                        } else if (finder.count(field.text) > 0) {
                            val result = finder.replaceAll(field.annotatedString, replacement).getOrThrow()
                            paragraphs[i] = result.value
                            count += result.count
                        }
                    }
                    is WordDocument.TableBlock -> {
                        var table = tableStates[i] ?: return@forEachIndexed
                        table.rows.forEachIndexed { r, row ->
                            row.forEachIndexed { c, cell ->
                                if (isReadOnly(i, table, r, c)) {
                                    if (finder.count(cell) > 0) protectedCells++
                                    return@forEachIndexed
                                }
                                val result = finder.replaceAll(cell, replacement).getOrThrow()
                                if (result.count > 0) {
                                    table = table.setCell(r, c, result.value)
                                    tables[i] = table
                                    count += result.count
                                }
                            }
                        }
                    }
                    WordDocument.OpaqueBlock, is WordDocument.ImageBlock -> Unit
                }
            }
            Triple(paragraphs, tables, Triple(count, readOnly, protectedCells))
        }
        val (paragraphs, tables, counts) = outcome.getOrElse { find.message = FindMessages.failed(it); return }
        if (paragraphs.isNotEmpty() || tables.isNotEmpty()) {
            record(
                Step(
                    fields = paragraphs.keys.associateWith { fields[it] },
                    tables = tables.keys.associateWith { tableStates[it] },
                ),
            )
            for ((i, text) in paragraphs) setParagraph(i, fields.getValue(i), text)
            for ((i, table) in tables) setTable(i, table)
            dirty = true
        }
        val (count, readOnly, protectedCells) = counts
        var message = FindMessages.replaced(count, replacement.isEmpty())
        fun skipped(note: UiText) {
            message = FindMessage(uiText(R.string.find_replaced_and_skipped, message.text, note), isError = false)
        }
        if (readOnly > 0) skipped(uiQuantity(R.plurals.word_find_skipped_read_only, readOnly))
        if (protectedCells > 0) skipped(uiText(R.string.word_find_skipped_protected))
        find.message = message
    }

    private fun setParagraph(index: Int, field: TextFieldValue, text: AnnotatedString) {
        setField(index, field.copy(annotatedString = text, selection = TextRange(field.selection.start.coerceAtMost(text.length))))
        dirty = true
    }

    private fun afterReplace() {
        find.message = null
        find.reveal()
    }

    // ---- History Management -------------------------------------------------

    /** Records [step] as the newest undo step, which ends any run of keystrokes. */
    private fun record(step: Step) {
        undoStack.addLast(step)
        if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
        typingIn = null
        updateHistoryState()
    }

    /**
     * Keystrokes in one paragraph share an undo step while each comes within
     * [TYPING_RUN_MS] of the one before; any other change or a pause starts a new step.
     */
    private fun recordTyping(index: Int) {
        val now = clock()
        val continues = typingIn == index && now - lastTypedAt <= TYPING_RUN_MS && undoStack.isNotEmpty()
        if (!continues) {
            record(Step(fields = mapOf(index to fields[index])))
            typingIn = index
        }
        lastTypedAt = now
    }

    fun undo() {
        val step = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(currentValues(step))
        apply(step)
    }

    fun redo() {
        val step = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(currentValues(step))
        apply(step)
    }

    /** The step that puts back what the blocks [step] touches hold now. */
    private fun currentValues(step: Step) = Step(
        fields = step.fields.keys.associateWith { fields[it] },
        paraProps = step.paraProps.keys.associateWith { paraProps[it] },
        tables = step.tables.keys.associateWith { tableStates[it] },
    )

    private fun apply(step: Step) {
        for ((i, value) in step.fields) {
            if (value == null) {
                fields.remove(i)
                recount(i)
            } else {
                setField(i, value)
            }
        }
        for ((i, value) in step.paraProps) {
            if (value == null) paraProps.remove(i) else paraProps[i] = value
        }
        for ((i, value) in step.tables) {
            if (value == null) {
                tableStates.remove(i)
                recount(i)
            } else {
                setTable(i, value)
            }
        }
        typingIn = null
        dirty = true
        updateHistoryState()
    }

    private fun updateHistoryState() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    // ---- Block writes -------------------------------------------------------

    private fun setField(index: Int, value: TextFieldValue) {
        val textChanged = fields[index]?.text != value.text
        fields[index] = value
        if (textChanged) recount(index)
    }

    private fun setTable(index: Int, table: WordDocument.TableEdit) {
        val textChanged = tableStates[index]?.rows != table.rows
        tableStates[index] = table
        if (textChanged) recount(index)
    }

    /** Counts block [index] again and moves the document totals by the difference. */
    private fun recount(index: Int) {
        if (index !in blockWords.indices) return
        val text = BlockText(blocks[index], fields[index], tableStates[index])
        totalWordCount += text.words - blockWords[index]
        totalCharCount += text.chars - blockChars[index]
        blockWords[index] = text.words
        blockChars[index] = text.chars
    }

    private fun pushRecent(hex: String) {
        recentColors = (listOf(hex) + recentColors).distinct().take(6)
    }

    private fun mutateFocused(block: (TextFieldValue) -> TextFieldValue): Boolean {
        val idx = focusedIndex ?: return false
        val current = fields[idx] ?: return false
        record(Step(fields = mapOf(idx to current)))
        setField(idx, block(current))
        dirty = true
        return true
    }

    // ---- Save & Export ------------------------------------------------------

    fun save(onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val target = uri ?: run { onResult(false, uiText(R.string.save_nothing)); return }
        write(target) { ok, msg ->
            if (ok) dirty = false
            onResult(ok, msg)
        }
    }

    fun exportTo(target: Uri, onResult: (ok: Boolean, message: UiText?) -> Unit) = write(target, onResult)

    private fun write(target: Uri, onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val ctx = getApplication<Application>()
        val bytes = originalBytes ?: run { onResult(false, uiText(R.string.save_nothing)); return }
        // What to save is the difference between the editor and the file as opened, so an undone
        // change is not written.
        val editsSnap = changedText()
        val propsSnap = changedProps()
        val tablesSnap = changedTables()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val serialized = WordDocument.applyEditsAndSerialize(
                        originalBytes = bytes,
                        edits = editsSnap,
                        paraProps = propsSnap,
                        tableEdits = tablesSnap,
                    )
                    DocumentIo.writeBytes(ctx, target, serialized)
                }
            }
            onResult(result.isSuccess, result.exceptionOrNull()?.uiReasonOrNull())
        }
    }

    private fun changedText(): Map<Int, List<WordDocument.Run>> = buildMap {
        for ((i, field) in fields) {
            val block = blocks[i] as WordDocument.ParagraphBlock
            val now = WordRichText.toRuns(field.annotatedString)
            if (now != WordRichText.toRuns(WordRichText.toAnnotated(block.runs))) put(i, now)
        }
    }

    private fun changedProps(): Map<Int, WordDocument.ParaPropsUpdate> = buildMap {
        for ((i, now) in paraProps) {
            val was = (blocks[i] as WordDocument.ParagraphBlock).props
            if (now == was) continue
            put(
                i,
                WordDocument.ParaPropsUpdate(
                    kind = now.kind.takeIf { it != was.kind },
                    align = now.align.takeIf { it != was.align },
                    listType = now.listType.takeIf { it != was.listType },
                    indentTwips = now.indentTwips.takeIf { it != was.indentTwips },
                ),
            )
        }
    }

    private fun changedTables(): Map<Int, WordDocument.TableEdit> = tableStates.filter { (i, now) ->
        now != WordDocument.TableEdit.of((blocks[i] as WordDocument.TableBlock).rows)
    }

    /** What [start] reads off the main thread: the parsed blocks and the editor state built from them. */
    private class Opened(val name: String, val bytes: ByteArray, val blocks: List<WordDocument.Block>) {
        val fields = HashMap<Int, TextFieldValue>()
        val paraProps = HashMap<Int, WordDocument.ParaProps>()
        val tables = HashMap<Int, WordDocument.TableEdit>()
        val words = IntArray(blocks.size)
        val chars = IntArray(blocks.size)

        init {
            blocks.forEachIndexed { i, block ->
                when (block) {
                    is WordDocument.ParagraphBlock -> {
                        paraProps[i] = block.props
                        if (block.editable) fields[i] = TextFieldValue(WordRichText.toAnnotated(block.runs))
                    }
                    is WordDocument.TableBlock -> tables[i] = WordDocument.TableEdit.of(block.rows)
                    WordDocument.OpaqueBlock, is WordDocument.ImageBlock -> Unit
                }
                val text = BlockText(block, fields[i], tables[i])
                words[i] = text.words
                chars[i] = text.chars
            }
        }
    }

    /** The words and characters of one block, read from its edited value where it has one. */
    private class BlockText(block: WordDocument.Block, field: TextFieldValue?, table: WordDocument.TableEdit?) {
        var words = 0
            private set
        var chars = 0
            private set

        init {
            when (block) {
                is WordDocument.ParagraphBlock -> add(field?.text ?: block.text)
                is WordDocument.TableBlock -> (table?.rows ?: block.rows).forEach { row -> row.forEach(::add) }
                WordDocument.OpaqueBlock, is WordDocument.ImageBlock -> Unit
            }
        }

        private fun add(text: String) {
            words += countWords(text)
            chars += text.length
        }
    }

    private companion object {
        const val MAX_HISTORY = 30

        /** Keystrokes closer together than this, in one paragraph, undo as one step. */
        const val TYPING_RUN_MS = 1_500L

        val WHITESPACE = Regex("\\s+")

        fun countWords(text: String): Int {
            if (text.isBlank()) return 0
            return text.trim().split(WHITESPACE).count { it.isNotEmpty() }
        }

        val PROTECTED_CELL = FindMessage(uiText(R.string.word_cell_protected), isError = true)
        val READ_ONLY_PARAGRAPH = FindMessage(uiText(R.string.word_find_read_only_paragraph), isError = true)
    }
    /** Each paragraph is checked by itself; this keeps what was ignored and which word is picked. */
    val spell = SpellSession(Spelling.of(app), viewModelScope) { null }

    /** Puts [with] where the marked word stands in the paragraph being typed in, keeping its styles. */
    fun replaceWord(word: Misspelt, with: String) {
        val index = focusedIndex ?: return
        val value = fields[index] ?: return
        if (!word.standsIn(value.text)) return
        val text = value.text.replaceRange(word.from, word.to, with)
        onValueChange(index, TextFieldValue(text, TextRange(word.from + with.length)))
    }

}
