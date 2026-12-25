@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package dev.kern.editors.text

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kern.shared.spell.Checked
import dev.kern.shared.spell.Misspelt
import dev.kern.shared.spell.SpellSession
import dev.kern.shared.spell.Spelling
import dev.kern.shared.DocumentFormat
import dev.kern.shared.find.FindMessages
import dev.kern.shared.find.FindSearch
import dev.kern.shared.find.FindState
import dev.kern.shared.find.FindTarget
import dev.kern.shared.find.TextMatch
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.io.DocumentTooLargeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.i18n.UiTextException
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiReasonOrNull
import dev.kern.markdownbridge.KernkraftMarkdown
import java.io.File
import dev.kern.editors.markdown.MarkdownProblems
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.snapshotFlow

/**
 * Holds one plain text or Markdown file: the text (a [TextFieldState], changed only
 * through [edit] so each change goes into [history]), the byte-level details needed
 * to save it as it came ([TextDocument]), and for Markdown the rendered preview.
 *
 * The file counts as changed while the history is at another step than the one it
 * was last loaded or saved at, so undoing back to the saved text clears the unsaved
 * mark, and no keystroke compares the whole text.
 */
@OptIn(ExperimentalFoundationApi::class)
class TextEditorViewModel(app: Application) : AndroidViewModel(app), FindTarget {

    enum class Mode { EDIT, PREVIEW }

    val state = TextFieldState()

    /** The undo history of [state]: each step keeps only the text it changed. */
    val history = EditHistory()

    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo

    /**
     * Replaces [start] to [end] of the text with [replacement] and leaves [selection],
     * as one step of the history; [typed] lets typing in one word join one step.
     */
    fun edit(start: Int, end: Int, replacement: String, selection: TextRange, typed: Boolean = false) {
        val before = state.selection
        val removed = state.text.subSequence(start, end).toString()
        state.edit {
            replace(start, end, replacement)
            this.selection = selection
        }
        history.record(EditHistory.Edit(start, removed, replacement, before, selection, typed))
    }

    /** Moves the caret or the selection, which is no step of the history. */
    fun select(start: Int, end: Int) {
        val length = state.text.length
        val range = TextRange(start.coerceIn(0, length), end.coerceIn(0, length))
        if (range != state.selection) state.edit { selection = range }
    }

    override val find = FindState()

    var fileName by mutableStateOf("")
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    var markdown by mutableStateOf(false)
        private set
    var mode by mutableStateOf(Mode.EDIT)
        private set
    var preview by mutableStateOf<KernkraftMarkdown.Result?>(null)
        private set

    /** The maths and diagrams the page could not draw in the body it shows now. */
    private var pageProblems by mutableStateOf<List<KernkraftMarkdown.Problem>>(emptyList())

    /** The problems of the document as last rendered, for the notice above the preview, by line. */
    val problems: List<KernkraftMarkdown.Problem> by derivedStateOf {
        val renderer = (preview as? KernkraftMarkdown.Result.Ok)?.rendered?.problems.orEmpty()
        MarkdownProblems.merge(renderer, pageProblems)
    }

    /** The source offset the editor last moved to for a problem; [jumpRevision] changes on each move. */
    var jumpOffset by mutableIntStateOf(0)
        private set
    var jumpRevision by mutableIntStateOf(0)
        private set

    /** The file's language as kernkraft names it from the file's name; null for Markdown and plain text. */
    var codeLanguage by mutableStateOf<KernkraftMarkdown.CodeLanguage?>(null)
        private set

    /** The format the text is checked as (`json`, `toml`, `yaml` or `xml`), as kernkraft gives it; null when it is not. */
    val syntaxFormat: String? get() = codeLanguage?.syntaxFormat

    /** The syntax errors kernkraft found in code, worded in the notice; empty for the four formats. */
    var codeErrors by mutableStateOf<List<KernkraftMarkdown.CodeError>>(emptyList())
        private set

    /** The syntax errors of the text as last checked, a moment after typing stops. */
    var syntaxErrors by mutableStateOf<List<KernkraftMarkdown.SyntaxError>>(emptyList())
        private set

    /** Whether the last check failed or stopped short, so that finding no error does not mean the text has none. */
    var checkIncomplete by mutableStateOf(false)
        private set

    /** Checks the text as [format] now and again each time typing pauses. */
    private fun watchSyntax(format: String) {
        viewModelScope.launch {
            // The text is copied only once typing pauses, and off the main thread: the
            // field's own value is immutable, so taking it here costs nothing.
            snapshotFlow { state.text }
                .debounce(SYNTAX_PAUSE_MS)
                .map { text -> withContext(Dispatchers.Default) { text.toString() } }
                .distinctUntilChanged()
                .collectLatest { text ->
                    val (answer, lines) = withContext(Dispatchers.Default) {
                        val answer = check(format, text) as? KernkraftMarkdown.Check.Ok
                        answer to SyntaxProblems.linesOf(text, answer?.errors.orEmpty().map { it.from })
                    }
                    checkIncomplete = answer == null
                    syntaxErrors = answer?.errors.orEmpty()
                    syntaxErrorLines = lines
                }
        }
    }

    /** Checks the text of [code] now and again each time typing pauses. */
    private fun watchCode(code: CodeDocument) {
        viewModelScope.launch {
            snapshotFlow { state.text }
                .debounce(SYNTAX_PAUSE_MS)
                .map { text -> withContext(Dispatchers.Default) { text.toString() } }
                .distinctUntilChanged()
                .collectLatest { text ->
                    val answer = code.check(text) as? KernkraftMarkdown.CodeCheck.Ok
                    val (errors, lines) = withContext(Dispatchers.Default) {
                        val found = answer?.errors.orEmpty()
                        found to SyntaxProblems.linesOf(text, found.map { it.from })
                    }
                    checkIncomplete = answer?.complete != true
                    codeErrors = errors
                    // The marks in the text: where each error is; its words are the notice's.
                    syntaxErrors = errors.map { KernkraftMarkdown.SyntaxError(it.from, it.to, it.symbol) }
                    syntaxErrorLines = lines
                }
        }
    }

    /** The line (counted from 1) of each of [syntaxErrors], in the text that was checked. */
    var syntaxErrorLines by mutableStateOf<List<Int>>(emptyList())
        private set

    /**
     * The colours of the text as last read: Markdown syntax for a Markdown file, kernkraft's code
     * classes for the part of a code file around the screen; empty for plain text.
     */
    var sourceSpans by mutableStateOf<List<KernkraftMarkdown.SourceSpan>>(emptyList())
        private set

    /** The part of the text the editor paints, which is what a code file is coloured for; null before its first layout. */
    private var paintedPart by mutableStateOf<Pair<Int, Int>?>(null)

    /** Tells which part of the text, chars [from] to [to], the editor paints from now on. */
    fun onPaintedPart(from: Int, to: Int) {
        paintedPart = from to to
    }

    /**
     * Reads the colours of the painted part of [code] again after each change of the text or of
     * the part; a file too large is left plain. Only typing is waited out, so a scroll gets its
     * colours at once.
     */
    private fun watchCodeSpans(code: CodeDocument) {
        viewModelScope.launch {
            val texts = snapshotFlow { state.text }
                .debounce(SPANS_PAUSE_MS)
                .map { text ->
                    if (text.length > MAX_COLOURED_CHARS) null
                    else withContext(Dispatchers.Default) { text.toString() }
                }
                .distinctUntilChanged()
            texts.combine(snapshotFlow { paintedPart }.filterNotNull()) { text, part -> text to part }
                .collectLatest { (text, part) ->
                    // The part moves with each keystroke, before the pause that brings the new text.
                    if (text != null && text.length != state.text.length) return@collectLatest
                    sourceSpans = if (text == null) emptyList()
                    else code.highlight(text, part.first, part.second).map { KernkraftMarkdown.SourceSpan(it.start, it.end, it.kind) }
                }
        }
    }

    /** Reads the colours with [read] again after each change, off the main thread; a file too large is left plain. */
    private fun watchSpans(read: (String) -> List<KernkraftMarkdown.SourceSpan>) {
        viewModelScope.launch {
            // A short pause lets fast typing skip parses that would be stale at once; a text
            // too large is never copied.
            snapshotFlow { state.text }
                .debounce(SPANS_PAUSE_MS)
                .map { text ->
                    if (text.length > MAX_COLOURED_CHARS) null
                    else withContext(Dispatchers.Default) { text.toString() }
                }
                .distinctUntilChanged()
                .collectLatest { text ->
                    // A native pass is not stopped by cancelling its coroutine, so only one runs
                    // at a time; newer text waits for it, and only the newest of what waits runs.
                    sourceSpans = if (text == null) emptyList()
                    else withContext(Dispatchers.Default) { spansLock.withLock { read(text) } }
                }
        }
    }

    private val spansLock = Mutex()

    /** Finds the Markdown syntax of a source; kernkraft's, replaced in tests on the JVM. */
    internal var spans: (String) -> List<KernkraftMarkdown.SourceSpan> = KernkraftMarkdown::sourceSpans

    /** Checks text against a format; kernkraft's, replaced in tests on the JVM, where the library is absent. */
    internal var check: (format: String, text: String) -> KernkraftMarkdown.Check = KernkraftMarkdown::check

    /** Names a file's code language by its name, else its MIME type; kernkraft's, replaced in tests on the JVM. */
    internal var language: (name: String, mime: String?) -> KernkraftMarkdown.CodeLanguage? =
        { name, mime -> KernkraftMarkdown.codeLanguage(name, mime) }

    /** Keeps a code file open, coloured and checked; kernkraft's, replaced in tests on the JVM. */
    internal var codeEngine: CodeEngine = KernkraftCodeEngine

    private var codeDocument: CodeDocument? = null

    /** The [jumpRevision] the editor has moved to, so showing the editor again does not repeat the move. */
    internal var jumpShown = 0

    /** Opens the editor with the caret at [offset] of the text, scrolled into view. */
    fun goToOffset(offset: Int) {
        val at = offset.coerceIn(0, state.text.length)
        showEditor()
        select(at, at)
        jumpOffset = at
        jumpRevision++
    }

    fun onPageProblems(problems: List<KernkraftMarkdown.Problem>) {
        pageProblems = problems
    }

    /** Opens the editor with the caret at the start of [line] (counted from 1), scrolled into view. */
    fun goToLine(line: Int) {
        val text = state.text
        var offset = 0
        var at = 1
        while (at < line && offset < text.length) {
            val next = text.indexOf('\n', offset)
            if (next < 0) break
            offset = next + 1
            at++
        }
        goToOffset(offset)
    }

    /** The history's position when the file was last loaded or saved. */
    private var savedAt by mutableIntStateOf(0)
    val dirty: Boolean by derivedStateOf { !loading && history.position != savedAt }

    /** The source's matches, searched off the main thread while the find bar is open in Edit mode. */
    internal val search = FindSearch(viewModelScope, find, groupOf = {}) {
        if (mode == Mode.EDIT) sequenceOf(Unit to state.text) else emptySequence()
    }

    /** Matches in the source while the find bar is open in Edit mode. */
    val sourceMatches: List<TextMatch> by derivedStateOf { search.matches.map { it.match } }

    /** Matches the preview's WebView reports; it searches literally and ignores case. */
    var previewMatchCount by mutableIntStateOf(0)
        private set

    /** What the preview searches for: the find text while the bar is open, else nothing. */
    val previewQuery: String get() = if (find.isOpen) find.query else ""

    fun onPreviewFindResult(total: Int) {
        previewMatchCount = total
    }

    override val matchCount: Int get() = when {
        mode == Mode.EDIT -> sourceMatches.size
        previewQuery.isEmpty() -> 0
        else -> previewMatchCount
    }
    override val matchesCapped: Boolean get() = mode == Mode.EDIT && search.capped
    override val canReplace: Boolean get() = mode == Mode.EDIT
    override val supportsOptions: Boolean get() = mode == Mode.EDIT

    /** Replaces the current match as one undoable edit; the next match becomes current. */
    override fun replaceCurrent() {
        val finder = find.finder ?: return
        val matches = sourceMatches
        if (matches.isEmpty()) return
        val match = matches[find.currentIn(matches.size)]
        finder.expand(state.text, match, find.replacement)
            .onSuccess { value ->
                edit(match.start, match.end, value, TextRange(match.start + value.length))
                find.message = null
                find.reveal()
            }
            .onFailure { find.message = FindMessages.failed(it) }
    }

    /**
     * Replaces every match as one undoable edit; nothing changes if any replacement fails.
     * It searches the whole text again, since [sourceMatches] stops at [FindSearch.LIMIT].
     */
    override fun replaceAll() {
        val finder = find.finder ?: return
        if (mode != Mode.EDIT) return
        val text = state.text
        val matches = finder.findAll(text)
        if (matches.isEmpty()) return
        val values = runCatching { matches.map { finder.expand(text, it, find.replacement).getOrThrow() } }
            .getOrElse { find.message = FindMessages.failed(it); return }
        // One step from the first match to the last, with the text between kept.
        val from = matches.first().start
        val to = matches.last().end
        val replaced = StringBuilder()
        var copied = from
        for (i in matches.indices) {
            replaced.append(text, copied, matches[i].start).append(values[i])
            copied = matches[i].end
        }
        edit(from, to, replaced.toString(), TextRange(from + replaced.length))
        find.message = FindMessages.replaced(matches.size, find.deletes)
    }

    private var document: TextDocument? = null
    private var uri: Uri? = null
    private var started = false
    private var renderJob: Job? = null

    /** Renders Markdown beside its folder; kernkraft's, replaced in tests on the JVM, where the library is absent. */
    internal var render: (text: String, folder: File?) -> KernkraftMarkdown.Result = KernkraftMarkdown::render
    private var renderedText: String? = null

    /** Where the reader is in the document. */
    val places = PlaceKeeper(app, viewModelScope)

    override fun onCleared() {
        places.close()
        codeDocument?.close()
    }

    /** Loads the document once for the URI in an editor route argument (safe to call on recomposition). */
    fun start(routeArgument: String?, format: DocumentFormat) {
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
                    val bytes = try {
                        DocumentIo.readBytes(ctx, decoded, MAX_FILE_BYTES.toLong())
                    } catch (_: DocumentTooLargeException) {
                        throw UiTextException(uiText(R.string.text_file_too_large), "The file is over 8 MB")
                    }
                    val mime = runCatching { ctx.contentResolver.getType(decoded) }.getOrNull()
                    Loaded(name, mime, TextDocument.decode(bytes), isMarkdown(format, name))
                }
            }
            result.onSuccess { loaded ->
                fileName = loaded.name
                document = loaded.document
                markdown = loaded.markdown
                state.edit {
                    replace(0, length, loaded.document.text)
                    selection = TextRange(places[PlaceKeeper.CARET].coerceIn(0, length))
                }
                state.undoState.clearHistory()
                history.clear()
                savedAt = history.position
                loading = false
                if (markdown) {
                    if (places[PlaceKeeper.EDITING] == 0) showPreview()
                    watchSpans(spans)
                } else {
                    val found = withContext(Dispatchers.Default) { language(loaded.name, loaded.mime) }
                    codeLanguage = found
                    if (found != null) {
                        val code = CodeDocument(found.id, codeEngine)
                        codeDocument = code
                        watchCodeSpans(code)
                        val format = found.syntaxFormat
                        if (format != null) watchSyntax(format) else watchCode(code)
                    }
                }
            }.onFailure {
                fileName = name
                error = it.uiReason(uiText(R.string.open_failed_file))
                loading = false
            }
        }
    }

    private data class Loaded(val name: String, val mime: String?, val document: TextDocument, val markdown: Boolean)

    fun showEditor() {
        mode = Mode.EDIT
        places.note(PlaceKeeper.EDITING to 1)
        find.reveal()
    }

    /** Switches to the preview, rendering the current text unless it was rendered already. */
    fun showPreview() {
        if (!markdown) return
        mode = Mode.PREVIEW
        places.note(PlaceKeeper.EDITING to 0)
        val text = state.text.toString()
        if (text == renderedText && preview != null) return
        renderJob?.cancel()
        val folder = uri?.let(DocumentIo::localFile)?.parentFile
        renderJob = viewModelScope.launch {
            // Local images are read from the document's folder, so off the main thread.
            val rendered = withContext(Dispatchers.IO) { render(text, folder) }
            renderedText = text
            pageProblems = emptyList()
            preview = rendered
        }
    }

    /** Applies a toolbar edit as one undoable step. */
    fun apply(edit: (text: String, selStart: Int, selEnd: Int) -> MarkdownFormatting.TextEdit) {
        val current = state.selection
        val change = edit(state.text.toString(), current.start, current.end)
        this.edit(change.start, change.end, change.replacement, TextRange(change.selectionStart, change.selectionEnd))
    }

    fun undo() {
        val step = history.undo() ?: return
        state.edit {
            replace(step.start, step.start + step.inserted.length, step.removed)
            selection = step.selectionBefore
        }
    }

    fun redo() {
        val step = history.redo() ?: return
        state.edit {
            replace(step.start, step.start + step.removed.length, step.inserted)
            selection = step.selectionAfter
        }
    }

    /** Writes back to the original URI. */
    fun save(onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val target = uri ?: run { onResult(false, uiText(R.string.save_nothing)); return }
        val text = state.text.toString()
        val position = history.position
        write(target, text) { ok, msg ->
            if (ok) savedAt = position
            onResult(ok, msg)
        }
    }

    /** Writes a copy to a user-chosen URI (Save as). */
    fun exportTo(target: Uri, onResult: (ok: Boolean, message: UiText?) -> Unit) =
        write(target, state.text.toString(), onResult)

    private fun write(target: Uri, text: String, onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val doc = document ?: run { onResult(false, uiText(R.string.save_nothing)); return }
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { DocumentIo.writeBytes(ctx, target, doc.encode(text)) }
            }
            onResult(result.isSuccess, result.exceptionOrNull()?.uiReasonOrNull())
        }
    }

    /** Spelling of the text; code is not checked. Declared last: it reads the state above as soon as it is made. */
    val spell = SpellSession(Spelling.of(app), viewModelScope) {
        if (loading || codeLanguage != null) null else Checked(state.text, markdown)
    }

    /** Puts [with] where the marked word stands. */
    fun replaceWord(word: Misspelt, with: String) {
        if (word.standsIn(state.text)) edit(word.from, word.to, with, TextRange(word.from + with.length))
    }

    companion object {
        /** Beyond this the editor shows plain text: reading a very large file on every change would lag typing. */
        const val MAX_COLOURED_CHARS = 200_000

        /** How long typing pauses before the text is checked again. */
        private const val SYNTAX_PAUSE_MS = 600L

        /** How long typing must pause before the colours are read again. */
        private const val SPANS_PAUSE_MS = 75L

        /** Large enough for any hand-written document; beyond it a phone text field becomes unusable. */
        const val MAX_FILE_BYTES = 8 * 1024 * 1024

        /**
         * A file opened as plain text still gets the Markdown preview when its name
         * says Markdown: "Open with" often labels `.md` files `text/plain`.
         */
        internal fun isMarkdown(format: DocumentFormat, fileName: String): Boolean =
            format.hasPreview || DocumentFormat.fromExtension(fileName.substringAfterLast('.', ""))?.hasPreview == true
    }
}
