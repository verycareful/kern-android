package dev.kern.editors.pdf

import dev.kern.shared.spell.Misspelt
import dev.kern.shared.spell.SpellSession
import dev.kern.shared.spell.Spelling
import dev.kern.shared.spell.replaced
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kern.pdfbridge.KernkraftPdf
import dev.kern.pdfbridge.MarkupKind
import dev.kern.pdfbridge.PdfAnnotation
import dev.kern.pdfbridge.PdfAnnotationId
import dev.kern.pdfbridge.PdfAnnotationKind
import dev.kern.pdfbridge.PdfBox
import dev.kern.pdfbridge.PdfColour
import dev.kern.pdfbridge.PdfDate
import dev.kern.pdfbridge.PdfEngineException
import dev.kern.pdfbridge.PdfOp
import dev.kern.pdfbridge.PdfPageBlocks
import dev.kern.pdfbridge.PdfPageFont
import dev.kern.pdfbridge.PdfPageFonts
import dev.kern.pdfbridge.PdfLeftOut
import dev.kern.pdfbridge.PdfPoint
import dev.kern.pdfbridge.PdfStep
import dev.kern.pdfbridge.PdfTextBlock
import dev.kern.shared.find.FindMessage
import dev.kern.shared.find.FindState
import dev.kern.shared.find.FindTarget
import dev.kern.shared.io.ContentDocumentTarget
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.ui.ExternalLinks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import dev.kern.i18n.uiQuantity
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiReasonOrNull

/**
 * PDF editor state: opens a PDF in a [PdfEditSession] on the kernkraft engine, which
 * draws its pages, reads its text and applies each edit as one undo step. The page
 * tools (merge, extract) run through [KernkraftPdf]. Export writes a copy of the
 * document as it stands, edits included.
 */
class PdfEditorViewModel(app: Application) : AndroidViewModel(app), FindTarget {

    var fileName by mutableStateOf("")
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    var pageCount by mutableIntStateOf(0)
        private set

    private var uri: Uri? = null
    @Volatile private var document: PdfDocument? = null
    private var started = false

    /** Pages already drawn, so one that scrolls back into view shows without the engine drawing it again. */
    private val pageCache = PageCache.forHeap()

    /** Height over width of every page, once all are read; null until then. */
    private var pageShapes by mutableStateOf<FloatArray?>(null)

    /** Height over width of the first page, which stands in for the others until they are read. */
    private var firstPageShape by mutableStateOf<Float?>(null)

    /** Whether every page has its own height, not a likely one. */
    val pageShapesRead: Boolean get() = pageShapes != null

    private var shapesJob: Job? = null

    /** True until the shapes of the document as it stands are read to the end. */
    private var shapesUnread = true

    /** Height over width of [index], for the space the page takes before its picture is drawn. */
    fun pageShape(index: Int): Float = PageShapes.of(index, pageShapes, firstPageShape)

    /**
     * Reads the shape of every page of [doc] in the background, away from the engine's thread: the
     * first page first, so the list has a likely height for every page at once, then the rest.
     */
    private fun readPageShapes(doc: PdfDocument) {
        shapesJob?.cancel()
        shapesUnread = true
        shapesJob = viewModelScope.launch {
            val count = doc.pageCount
            if (count == 0) return@launch
            val first = withContext(Dispatchers.IO) { runCatching { doc.pageShape(0) }.getOrNull() } ?: return@launch
            firstPageShape = first
            val all = withContext(Dispatchers.IO) {
                runCatching {
                    FloatArray(count).also { shapes ->
                        for (i in 0 until count) {
                            ensureActive()
                            shapes[i] = doc.pageShape(i)
                        }
                    }
                }.getOrNull()
            } ?: return@launch
            pageShapes = all
            shapesUnread = false
        }
    }

    /**
     * Shows [doc], the same pages opened again after the document was closed under them. Closing it
     * stops a reading of the shapes that was under way, so that starts over.
     */
    private fun reopened(doc: PdfDocument) {
        document = doc
        if (shapesUnread) readPageShapes(doc)
    }

    // Find

    override val find = FindState()

    /** The text of the document: set once the engine session is open, and the same layer through every edit. */
    private var textLayer by mutableStateOf<PdfTextLayer?>(null)

    /** Why there is no text layer, when the session could not be opened; null while it is still opening. */
    private var textFailure by mutableStateOf<UiText?>(null)

    /** Bumped by every edit, undo and redo: what was found or read from the text is out of date. */
    private var textRevision by mutableIntStateOf(0)

    /** Matches of the current search across every page, in page order. */
    var pdfMatches by mutableStateOf<List<PdfTextMatch>>(emptyList())
        private set

    private val searchQuery: String get() = if (find.isOpen) find.query else ""

    override val matchCount: Int get() = if (searchQuery.isEmpty()) 0 else pdfMatches.size
    override val supportsOptions: Boolean get() = false
    override val unavailableReason: UiText?
        get() = if (loading || error != null || textLayer != null) null else textFailure ?: PREPARING_TEXT

    val currentMatch: PdfTextMatch? get() = if (searchQuery.isEmpty()) null else pdfMatches.getOrNull(find.currentIn(pdfMatches.size))

    // Text selection

    /** Whether page text can be selected here: the engine has opened the document. */
    val canSelectText: Boolean get() = textLayer != null

    private val lineCache = PageWindow<List<PdfTextLine>>(LINE_PAGES)

    /** The text lines of [page] for the selectable overlay; empty where there is no text layer. */
    suspend fun pageLines(page: Int): List<PdfTextLine> {
        val revision = textRevision
        val layer = textLayer ?: return emptyList()
        lineCache[page]?.let { return it }
        val lines = try {
            layer.lines(page)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return emptyList()
        }
        // An edit that came while the engine read may have changed the page: only keep what is still current.
        if (textRevision == revision) lineCache[page] = lines
        return lines
    }

    // Annotations

    private val annotationCache = PageWindow<List<PdfAnnotation>>(ANNOTATION_PAGES)

    /** What the engine reads of the annotations of [page], in drawing order; empty where it cannot read them. */
    suspend fun annotationsOf(page: Int): List<PdfAnnotation> {
        val revision = textRevision
        annotationCache[page]?.let { return it }
        val open = session ?: return emptyList()
        val read = try {
            withContext(sessionDispatcher) { open.annotations(page) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return emptyList()
        }
        if (textRevision == revision) annotationCache[page] = read
        return read
    }

    /** The annotation the last tap chose, with its outline drawn and what can be done to it offered. */
    var selectedAnnotation by mutableStateOf<SelectedAnnotation?>(null)
        private set

    /** How far, as fractions of the page, a finger has carried the selected annotation since it touched it. */
    var carriedOffset by mutableStateOf(PagePoint(0f, 0f))
        private set

    fun carry(by: PagePoint) { carriedOffset = by }

    private fun select(chosen: SelectedAnnotation?) {
        selectedAnnotation = chosen
        forgetCarry()
    }

    private fun forgetCarry() {
        carriedOffset = PagePoint(0f, 0f)
    }

    fun deselect() = select(null)

    /** After the edit now running or waiting: the annotation to select, read again from the document. */
    private data class Reselect(val page: Int, val id: PdfAnnotationId?)

    private var reselect: Reselect? = null

    /** Asks for [op], and for the annotation of [reselect] to be selected once it is in; nothing is kept when the request is not taken. */
    private fun requestEdit(op: PdfOp, reselect: Reselect?) {
        this.reselect = reselect
        if (!requestEdit(op)) {
            this.reselect = null
            forgetCarry()
        }
    }

    /** Asks for the edit [edit] makes of the selected annotation, when [allowed] says the engine can do it. */
    private fun withSelected(allowed: (AnnotationActions) -> Boolean, edit: (page: Int, id: PdfAnnotationId) -> PdfOp) {
        val chosen = selectedAnnotation ?: return
        val id = chosen.annotation.id ?: return
        if (!allowed(AnnotationSelectionModel.actionsOf(chosen.annotation))) return
        requestEdit(edit(chosen.page, id), Reselect(chosen.page, id))
    }

    fun recolourSelected(colour: MarkColour) =
        withSelected({ it.recolour }) { page, id -> PdfOp.EditAnnotation(page, id, PdfDate.now(), colour = colour.toEngine()) }

    /** Moves the selected annotation by [by], fractions of the page; the move is kept on the page. */
    fun moveSelected(by: PagePoint) {
        val box = selectedAnnotation?.annotation?.rect ?: return
        val clamped = AnnotationSelectionModel.clampMove(box, by.x, by.y)
        if (!AnnotationSelectionModel.isMove(clamped)) { forgetCarry(); return }
        withSelected({ it.move }) { page, id ->
            PdfOp.EditAnnotation(page, id, PdfDate.now(), translate = PdfPoint(clamped.x.toDouble(), clamped.y.toDouble()))
        }
    }

    fun deleteSelected() {
        val chosen = selectedAnnotation ?: return
        val id = chosen.annotation.id ?: return
        if (!AnnotationSelectionModel.actionsOf(chosen.annotation).delete) return
        requestEdit(PdfOp.DeleteAnnotation(chosen.page, id), reselect = null)
    }

    /** The text of a note being written, or of one being changed; the screen shows a dialog while it is set. */
    sealed interface NoteRequest {
        val initial: String

        data class New(val page: Int, val at: PagePoint) : NoteRequest {
            override val initial: String get() = ""
        }

        data class Change(val page: Int, val id: PdfAnnotationId, override val initial: String) : NoteRequest
    }

    var noteRequest by mutableStateOf<NoteRequest?>(null)
        private set

    fun editSelectedNoteText() {
        val chosen = selectedAnnotation ?: return
        val id = chosen.annotation.id ?: return
        if (!AnnotationSelectionModel.actionsOf(chosen.annotation).editText) return
        noteRequest = NoteRequest.Change(chosen.page, id, chosen.annotation.contents.orEmpty())
    }

    fun cancelNoteText() { noteRequest = null }

    /** Puts [text] into the note the dialog is about: a new note at the tapped place, or the chosen note's text. */
    fun commitNoteText(text: String) {
        val request = noteRequest ?: return
        noteRequest = null
        if (text.isBlank()) return
        when (request) {
            is NoteRequest.New -> requestEdit(
                PdfOp.AddNote(
                    page = request.page,
                    at = PdfPoint(request.at.x.toDouble(), request.at.y.toDouble()),
                    text = text,
                    colour = noteColour.toEngine(),
                    modified = PdfDate.now(),
                ),
                Reselect(request.page, null),
            )
            is NoteRequest.Change -> requestEdit(
                PdfOp.EditAnnotation(request.page, request.id, PdfDate.now(), contents = text),
                Reselect(request.page, request.id),
            )
        }
    }

    /**
     * A tap at [point] on [page] (whose height over width is [pageAspect]) while on notes: opens the note there to
     * change, or says why it cannot be; where there is no note, asks what a new one says. [slop] is how far, in page
     * widths, a touch may miss the icon.
     */
    fun tapNote(page: Int, point: PagePoint, pageAspect: Float, slop: Float) {
        if (editBusy) return
        viewModelScope.launch {
            val notes = annotationsOf(page).filter { it.kind == PdfAnnotationKind.Note }
            val touched = AnnotationSelectionModel.hit(notes, point, pageAspect, slop)
            val id = touched?.id
            when {
                touched == null -> placeNote(page, point)
                id != null && AnnotationSelectionModel.actionsOf(touched).editText ->
                    noteRequest = NoteRequest.Change(page, id, touched.contents.orEmpty())
                else -> toolMessage = AnnotationSelectionModel.actionsOf(touched).limit ?: uiText(R.string.pdf_note_cannot_change)
            }
        }
    }

    /** A tap at [point] on [page] while adding a note: asks what the note says. */
    fun placeNote(page: Int, point: PagePoint) {
        if (editBusy) return
        val at = PagePoint(point.x.coerceIn(0f, NOTE_PLACEMENT_LIMIT), point.y.coerceIn(0f, NOTE_PLACEMENT_LIMIT))
        noteRequest = NoteRequest.New(page, at)
    }

    /** The edit that just went in is in the document: select what it was about, read again, or nothing. */
    private fun reselectAfter(step: PdfStep) {
        val wanted = reselect
        reselect = null
        if (wanted == null) { deselect(); return }
        // A note that was just added is shown chosen, with its bar: the mode that placed it is left.
        if (wanted.id == null) annotateMode = AnnotateMode.None
        val id = wanted.id ?: step.annotation
        viewModelScope.launch {
            val found = id?.let { annotationsOf(wanted.page).firstOrNull { a -> a.id == it } }
            select(found?.let { SelectedAnnotation(wanted.page, it) })
        }
    }

    // Text editing

    private val blockCache = PageWindow<PdfPageBlocks>(BLOCK_PAGES)

    /**
     * The text blocks of [page] as the document stands, with the revision they were read at; null when
     * the engine cannot read them. A revision is good only until the next edit, so every edit drops
     * what is kept, whichever page it changed.
     */
    suspend fun blocksOf(page: Int): PdfPageBlocks? {
        val revision = textRevision
        blockCache[page]?.let { return it }
        val open = session ?: return null
        val read = try {
            withContext(sessionDispatcher) { open.textBlocks(page) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        if (textRevision == revision) blockCache[page] = read
        return read
    }

    /**
     * A block being changed: what it said when it was read, and the revision of the document it was read at.
     * [left] and [width], fractions of the page, are the box the user dragged it to; null is as the block stands.
     * [blocks] are the page's blocks, whose widths a dragged width snaps to.
     */
    data class TextEdit(
        val page: Int,
        val block: PdfTextBlock,
        val revision: Long,
        val left: Float? = null,
        val width: Float? = null,
        val blocks: List<PdfTextBlock> = emptyList(),
    ) {
        val boxLeft: Float get() = left ?: block.box.left
        val boxWidth: Float get() = width ?: (block.box.right - block.box.left)
    }

    /** The block whose text is being changed, shown as a field over the block; null when none is. */
    var textEdit by mutableStateOf<TextEdit?>(null)
        private set

    /** What the field over the block holds now. */
    var textDraft by mutableStateOf("")
        private set

    fun changeTextDraft(text: String) { textDraft = text }

    /** Spelling of the text being typed on a page and of notes; each field checks its own. */
    val spell = SpellSession(Spelling.of(app), viewModelScope) { null }

    /** Puts [with] where the marked word stands in the page text being typed. */
    fun replaceWord(word: Misspelt, with: String) = changeTextDraft(replaced(textDraft, word, with))

    /**
     * New text being typed on [page] in a box whose top left corner is [at] and which is [width] wide, as
     * fractions of the page. [fonts] are the page's fonts as the engine read them; [font] is the one the text
     * follows (the nearest block's unless the user chose another), null on a page with no text to follow.
     * [size] is the size the user chose, in points, or null to keep the followed font's. [blocks] are the
     * page's blocks, whose widths a dragged box snaps to. [pageWidthPoints] sizes the field's letters.
     */
    data class NewText(
        val page: Int,
        val at: PagePoint,
        val width: Float,
        val fonts: PdfPageFonts,
        val font: PdfPageFont?,
        val size: Double?,
        val blocks: List<PdfTextBlock>,
        val pageWidthPoints: Int?,
    ) {
        /** The size the text will be set in, in points. */
        val effectiveSize: Double get() = size ?: font?.size ?: TextEditModel.EMPTY_PAGE_SIZE
    }

    /** The new text being typed, shown as a field at its place; null when none is. */
    var newText by mutableStateOf<NewText?>(null)
        private set

    /** Whether a field is open over the page, for a block or for new text. */
    val textFieldOpen: Boolean get() = textEdit != null || newText != null

    /**
     * A tap at [point] on [page] while changing text: opens the block there for editing, or says why it cannot
     * be; where there is no text, opens a field for new text there.
     */
    fun tapTextBlock(page: Int, point: PagePoint) {
        if (editBusy) return
        // A tap outside the open field leaves it: what was typed is kept, and no other field opens on the same tap.
        if (textFieldOpen) { commitTextEdit(); return }
        viewModelScope.launch {
            val read = blocksOf(page)
            if (read == null) {
                toolError = uiText(R.string.pdf_page_text_unreadable)
                return@launch
            }
            val block = TextEditModel.blockAt(read.blocks, point)
            when {
                block == null -> openNewText(page, point, read)
                needsRepairedCopy -> repairOffer = true
                !block.editable -> toolMessage = TextEditModel.refusal(block.reason)
                else -> {
                    textDraft = block.text
                    textEdit = TextEdit(page, block, read.revision, blocks = read.blocks)
                }
            }
        }
    }

    private suspend fun openNewText(page: Int, point: PagePoint, read: PdfPageBlocks) {
        val open = session ?: return
        val fonts = try {
            withContext(sessionDispatcher) { open.pageFonts(page, PdfPoint(point.x.toDouble(), point.y.toDouble())) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toolError = uiText(R.string.pdf_fonts_unreadable, e.uiReason(uiText(R.string.pdf_engine_failed)))
            return
        }
        if (editBusy || textFieldOpen) return
        textDraft = ""
        newText = NewText(
            page = page,
            at = point,
            width = TextEditModel.columnWidth(read.blocks, point.x),
            fonts = fonts,
            font = fonts.fonts.firstOrNull { it.nearest },
            size = null,
            blocks = read.blocks,
            pageWidthPoints = pageWidthPoints(page),
        )
    }

    /** Sets the new text's box to [width] (a fraction of the page) as dragged; it snaps to the width of a block it comes near. */
    fun resizeNewText(width: Float) {
        val open = newText ?: return
        newText = open.copy(width = TextEditModel.snapWidth(width, open.at.x, open.blocks))
    }

    /** Moves the new text's box sideways by [by], a fraction of the page; its width stays and it stays on the page. */
    fun moveNewTextBy(by: Float) {
        val open = newText ?: return
        newText = open.copy(at = open.at.copy(x = TextEditModel.clampLeft(open.at.x + by, open.width)))
    }

    /** Sets the open block's box to [width] as dragged; it snaps to the width of a block it comes near, and stays on the page. */
    fun resizeTextEdit(width: Float) {
        val open = textEdit ?: return
        val snapped = TextEditModel.snapWidth(width, open.boxLeft, open.blocks)
        open.block.box.let { textEdit = open.copy(width = TextEditModel.changedOrNull(snapped, it.right - it.left)) }
    }

    /** Moves the open block's box sideways by [by], a fraction of the page; its width stays and it stays on the page. */
    fun moveTextEditBy(by: Float) {
        val open = textEdit ?: return
        val left = TextEditModel.clampLeft(open.boxLeft + by, open.boxWidth)
        textEdit = open.copy(left = TextEditModel.changedOrNull(left, open.block.box.left))
    }

    /** Makes the new text follow [font], one of the page's fonts, with its size unless the user chose one. */
    fun chooseNewTextFont(font: PdfPageFont) {
        val open = newText ?: return
        newText = open.copy(font = font)
    }

    /** Sets the new text in [size] points. */
    fun chooseNewTextSize(size: Double) {
        val open = newText ?: return
        newText = open.copy(size = size)
    }

    fun cancelTextEdit() {
        textEdit = null
        newText = null
    }

    /**
     * Puts the field's text on the page. For a block, nothing is sent when it is as it was, and an empty field
     * takes the block's text out; for new text, an empty field puts nothing on the page.
     */
    fun commitTextEdit() {
        newText?.let { commitNewText(it); return }
        val open = textEdit ?: return
        // A box moved or widened is a change though the words are the same.
        if (textDraft == open.block.text && open.left == null && open.width == null) { textEdit = null; return }
        requestEdit(
            PdfOp.EditText(
                open.page, open.block.id, open.revision, textDraft,
                left = open.left?.toDouble(), width = open.width?.toDouble(),
            ),
        )
    }

    private fun commitNewText(open: NewText) {
        if (textDraft.isBlank()) { newText = null; return }
        val follow = open.font?.let { font ->
            open.fonts.nearest?.takeIf { it in font.blocks } ?: font.blocks.first()
        }
        requestEdit(
            PdfOp.AddText(
                page = open.page,
                at = PdfPoint(open.at.x.toDouble(), open.at.y.toDouble()),
                width = open.width.toDouble(),
                text = textDraft,
                likeBlock = follow,
                likeRevision = follow?.let { open.fonts.revision },
                size = if (open.font == null) open.effectiveSize else open.size,
            ),
        )
    }

    // Links

    /** A web, mail or phone link the user tapped, waiting for them to confirm opening it. */
    var pendingLink by mutableStateOf<String?>(null)
        private set

    /** A page an internal link asked to show; the screen scrolls there and clears it. */
    var linkTargetPage by mutableStateOf<Int?>(null)
        private set

    private val linkCache = PageWindow<List<PdfLink>>(LINK_PAGES)

    /**
     * Handles a tap at [point] on [page] (whose height over width is [pageAspect]): selects the
     * annotation there, if there is one; otherwise drops the selection and follows a link there, if
     * there is one. [slop] is how far, in page widths, a touch may miss a thin annotation.
     * A link out of the document is only offered, never opened, until the user confirms.
     * [onNothing] runs for a tap that found nothing and had nothing chosen to put down.
     */
    fun tapPage(page: Int, point: PagePoint, pageAspect: Float, slop: Float, onNothing: () -> Unit = {}) {
        val layer = textLayer
        if (layer == null) {
            onNothing()
            return
        }
        val revision = textRevision
        viewModelScope.launch {
            val touched = AnnotationSelectionModel.hit(annotationsOf(page), point, pageAspect, slop)
            if (touched != null) {
                select(SelectedAnnotation(page, touched))
                return@launch
            }
            val wasChosen = selectedAnnotation != null
            deselect()
            val links = linkCache[page] ?: try {
                layer.links(page)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }.also { if (textRevision == revision) linkCache[page] = it }
            when (val link = links.at(point)) {
                is PdfLink.External -> if (ExternalLinks.isOpenable(link.uri)) pendingLink = link.uri
                is PdfLink.GoTo -> if (link.page in 0 until pageCount) linkTargetPage = link.page
                // A tap that put a chosen mark down was for the mark.
                null -> if (!wasChosen) onNothing()
            }
        }
    }

    fun dismissLink() { pendingLink = null }

    fun consumeLinkTarget() { linkTargetPage = null }

    init {
        // Searches every page off the main thread, a moment after typing stops; a new
        // query cancels the search still running for the old one.
        viewModelScope.launch {
            snapshotFlow { Triple(searchQuery, textLayer, textRevision) }.collectLatest { (query, layer) ->
                pdfMatches = emptyList()
                if (query.isEmpty() || layer == null) return@collectLatest
                delay(SEARCH_DEBOUNCE_MS)
                find.message = SEARCHING
                var unreadable = 0
                val found = (0 until pageCount).flatMap { page ->
                    ensureActive()
                    try {
                        layer.search(page, query)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        unreadable++
                        emptyList()
                    }
                }
                pdfMatches = found
                if (find.message == SEARCHING) find.message = if (unreadable > 0) unreadPagesMessage(unreadable) else null
                find.reveal()
            }
        }
    }

    // --- Editing -------------------------------------------------------------------
    // The edit session starts at the first edit, after the warning: a PDF that is only read is
    // read from where it is, without a copy.

    /** Whether there are edits not yet saved into the file. */
    var dirty by mutableStateOf(false)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** True while an edit, undo, redo or save is running. */
    var editBusy by mutableStateOf(false)
        private set

    /** Bumped when the page count changes: every page picture is out of date. */
    var documentEpoch by mutableIntStateOf(0)
        private set

    private val pageVersions = mutableStateMapOf<Int, Int>()

    /** What the latest picture of each page left out; a page drawn again replaces its own list. */
    private val leftOutByPage = mutableStateMapOf<Int, List<PdfLeftOut>>()

    /** The text the engine did not draw in the pages drawn so far, or null when it drew all of it. */
    val leftOutNotice: UiText? get() = LeftOutNotice.of(leftOutByPage)

    /** Changes whenever the picture of [index] does, for the page view to draw again. */
    fun pageVersion(index: Int): Int = pageVersions[index] ?: 0

    private val gate = FirstEditGate<PdfOp> {
        OriginalCopy.plan(fileName, uri?.let(DocumentIo::localFile))
    }

    /** The dialog that asks before the first edit, or null. */
    val editWarning: EditWarning? get() = gate.warning

    /** The name the system save picker suggests for the untouched copy, while the screen should show it. */
    var copyPickerRequest by mutableStateOf<String?>(null)
        private set

    @Volatile private var session: PdfEditSession? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    private val sessionDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val sessionDir: File by lazy {
        File(File(getApplication<Application>().cacheDir, "pdf-session"), UUID.randomUUID().toString())
    }

    /** The edit session, opened if it is not yet. Runs on [sessionDispatcher]. */
    private fun sessionOrOpen(): PdfEditSession = session ?: PdfEditSession.create(
        sessionDir,
        ContentDocumentTarget.forUri(getApplication(), uri ?: throw UiTextIOException(uiText(R.string.pdf_no_file))),
        PdfDate::now,
    ).also {
        session = it
        if (!it.editable) needsRepairedCopy = true
        if (it.leftovers.isNotEmpty()) toolMessage = SessionFolders.leftoverMessage(it.leftovers)
    }

    /**
     * Opens the engine session in the background once the PDF is showing, so that find, selection and
     * links are there for the whole life of the document and the first edit finds the session open.
     */
    private fun prepareText() {
        if (!KernkraftPdf.available) {
            textFailure = uiText(R.string.pdf_text_unavailable_bundle)
            return
        }
        viewModelScope.launch {
            withContext(sessionDispatcher) { runCatching { sessionOrOpen() } }
                .onSuccess { publishText() }
                .onFailure {
                    if (it is PdfEngineException && it.needsCompactedCopy) needsRepairedCopy = true
                    textFailure = uiText(
                        R.string.pdf_text_unavailable_reason,
                        it.uiReason(uiText(R.string.pdf_engine_could_not_open)),
                    )
                }
        }
    }

    /** Makes the open session's text the document's text layer, if that has not been done. */
    private fun publishText() {
        val open = session ?: return
        if (textLayer != null) return
        textLayer = open.textLayer(sessionDispatcher)
        textFailure = null
    }

    /**
     * Asks for [op] to be applied. The first edit of an open PDF waits for the warning. Gives whether
     * the request was taken: it is not while another edit runs, while the document is not open, or
     * when there is no engine.
     */
    fun requestEdit(op: PdfOp): Boolean {
        if (editBusy || loading || error != null) return false
        if (!KernkraftPdf.available) {
            toolError = uiText(R.string.pdf_engine_missing_cannot_edit)
            return false
        }
        if (needsRepairedCopy) {
            repairOffer = true
            return false
        }
        handle(gate.request(op))
        return true
    }

    // --- Markup and ink -------------------------------------------------------------

    /** What a touch on a page does: scroll and select as usual, mark text, draw, place a note, or change text. */
    enum class AnnotateMode { None, Markup, Ink, Note, Text }

    var annotateMode by mutableStateOf(AnnotateMode.None)
        private set
    var markupKind by mutableStateOf(MarkupKind.Highlight)
        private set
    var markColour by mutableStateOf(MarkColour.Yellow)
        private set

    /** The pen's colour, kept apart from the marker's: black ink and yellow highlight are the usual pair. */
    var inkColour by mutableStateOf(MarkColour.Black)
        private set

    /** The colour the bar shows as chosen: the pen's while drawing, the marker's otherwise. */
    val activeColour: MarkColour
        get() = when (annotateMode) {
            AnnotateMode.Ink -> inkColour
            AnnotateMode.Note -> noteColour
            else -> markColour
        }

    /** The colour a new note is made in. */
    var noteColour by mutableStateOf(MarkColour.Yellow)
        private set
    var inkWidth by mutableStateOf(InkWidth.Medium)
        private set

    /** The text chosen to be marked, waiting for the user to apply it. */
    var markupSelection by mutableStateOf<MarkupSelection?>(null)
        private set

    fun startMarkup() = enter(AnnotateMode.Markup)

    fun startInk() = enter(AnnotateMode.Ink)

    fun startNote() = enter(AnnotateMode.Note)

    fun startTextEdit() {
        enter(AnnotateMode.Text)
        session?.fontsProblem?.let { toolMessage = TextEditModel.fontsProblemMessage(it) }
    }

    fun finishAnnotating() = enter(AnnotateMode.None)

    private fun enter(mode: AnnotateMode) {
        annotateMode = mode
        markupSelection = null
        textEdit = null
        newText = null
        deselect()
    }

    fun chooseMarkupKind(kind: MarkupKind) { markupKind = kind }

    fun chooseColour(colour: MarkColour) {
        when (annotateMode) {
            AnnotateMode.Ink -> inkColour = colour
            AnnotateMode.Note -> noteColour = colour
            else -> markColour = colour
        }
    }

    fun chooseInkWidth(width: InkWidth) { inkWidth = width }

    fun selectMarkup(selection: MarkupSelection?) { markupSelection = selection }

    /** The glyphs of [page], for choosing text to mark. */
    suspend fun pageGlyphs(page: Int): PageGlyphs = PageGlyphs.of(pageLines(page))

    /** Marks the chosen text with the chosen kind and colour. */
    fun applyMarkup() {
        val selection = markupSelection ?: return
        viewModelScope.launch {
            val quads = selection.quads(pageGlyphs(selection.page))
            if (quads.isEmpty()) return@launch
            val taken = requestEdit(
                PdfOp.AddMarkup(
                    kind = markupKind,
                    page = selection.page,
                    quads = quads.map { PdfBox(it.left, it.top, it.right, it.bottom) },
                    colour = markColour.toEngine(),
                    modified = PdfDate.now(),
                ),
            )
            if (taken) markupSent = HeldMarkup(selection.page, markupKind, markColour, quads, version = 0)
        }
    }

    /** Strokes drawn on [page] that are not in the document yet; they stay on screen until they are. */
    data class PendingInk(val page: Int, val strokes: List<List<PagePoint>>, val pageAspect: Float)

    var pendingInk by mutableStateOf<List<PendingInk>>(emptyList())
        private set

    /** The pending ink the running or waiting edit holds, and the colour and width it is sent in. */
    private var inkSent: PendingInk? = null
    private var inkSentColour = MarkColour.Black
    private var inkSentWidth = InkWidth.Medium

    /**
     * Adds a [stroke] drawn on [page] (whose height over width is [pageAspect]). It is one ink
     * annotation, one undo step. A stroke drawn while an edit runs, or while the first-edit warning
     * waits, stays on screen and goes in right after that edit as an edit of its own; strokes that
     * wait together on one page go in as one.
     */
    fun addInkStroke(page: Int, stroke: List<PagePoint>, pageAspect: Float) {
        if (stroke.isEmpty()) return
        val at = pendingInk.indexOfFirst { it.page == page }
        pendingInk = if (at < 0) {
            pendingInk + PendingInk(page, listOf(stroke), pageAspect)
        } else {
            pendingInk.toMutableList().also { it[at] = it[at].copy(strokes = it[at].strokes + listOf(stroke)) }
        }
        sendInk()
    }

    private fun sendInk() {
        if (editBusy || inkSent != null || loading || error != null) return
        val entry = pendingInk.firstOrNull() ?: return
        val strokes = entry.strokes.map { InkStroke.smooth(it, entry.pageAspect) }.filter { it.isNotEmpty() }
        inkSent = entry
        inkSentColour = inkColour
        inkSentWidth = inkWidth
        requestEdit(
            PdfOp.AddInk(
                page = entry.page,
                strokes = strokes.map { stroke -> stroke.map { PdfPoint(it.x.toDouble(), it.y.toDouble()) } },
                widthPoints = inkWidth.points,
                colour = inkColour.toEngine(),
                modified = PdfDate.now(),
            ),
        )
        // requestEdit has said why when there is no engine; the strokes cannot go anywhere.
        if (!KernkraftPdf.available) dropPendingInk()
    }

    /** The ink of the edit that just went in is in the document: take it off the pending list. */
    private fun inkAdopted() {
        val sent = inkSent ?: return
        inkSent = null
        pendingInk = pendingInk.mapNotNull { entry ->
            if (entry.page != sent.page) entry
            else entry.copy(strokes = entry.strokes.drop(sent.strokes.size)).takeIf { it.strokes.isNotEmpty() }
        }
    }

    /** Ink that went into the document and is drawn over the page until the page's new picture is up, so it never leaves the screen. */
    data class HeldInk(
        val page: Int,
        val strokes: List<List<PagePoint>>,
        val pageAspect: Float,
        val colour: MarkColour,
        val width: InkWidth,
        val version: Int,
    )

    var heldInk by mutableStateOf<List<HeldInk>>(emptyList())
        private set

    /** Marked text that went into the document, drawn the way the selection was until the page's new picture is up. */
    data class HeldMarkup(val page: Int, val kind: MarkupKind, val colour: MarkColour, val quads: List<PageRect>, val version: Int)

    var heldMarkup by mutableStateOf<List<HeldMarkup>>(emptyList())
        private set

    /**
     * The version of each page whose picture is on screen. The engine does one thing at a time, so what the page
     * shows comes first and its text is read after: a page is not read for text until its picture is up.
     */
    private val shownVersions = androidx.compose.runtime.mutableStateMapOf<Int, Int>()

    /** Whether the picture of [page] at [version] (or a later one) is on screen. */
    fun isShown(page: Int, version: Int): Boolean = (shownVersions[page] ?: -1) >= version

    /** The marking the running or waiting edit puts in. */
    private var markupSent: HeldMarkup? = null

    /**
     * Lets what is held for [page] go once its picture at [version] or later is on screen. An edit shows in the
     * page only when the engine has drawn it again, a moment after the edit is in; what the user drew or marked
     * stays on screen until then, so the page does not lose it and show it again.
     */
    fun pictureShown(page: Int, version: Int) {
        shownVersions[page] = version
        if (heldInk.any { it.page == page && it.version <= version }) {
            heldInk = heldInk.filterNot { it.page == page && it.version <= version }
        }
        if (heldMarkup.any { it.page == page && it.version <= version }) {
            heldMarkup = heldMarkup.filterNot { it.page == page && it.version <= version }
        }
    }

    /** Holds what the edit that just went in drew, after the version of the page it changed has moved on. */
    private fun holdAdopted(step: PdfStep, countChanged: Boolean) {
        val inked = inkSent
        inkAdopted()
        if (!countChanged && inked != null && inked.page in step.changedPages) {
            heldInk = heldInk + HeldInk(inked.page, inked.strokes, inked.pageAspect, inkSentColour, inkSentWidth, pageVersion(inked.page))
        }
        val marked = markupSent
        markupSent = null
        if (!countChanged && marked != null && marked.page in step.changedPages) {
            heldMarkup = heldMarkup + marked.copy(version = pageVersion(marked.page))
        }
    }

    private fun dropPendingInk() {
        inkSent = null
        pendingInk = emptyList()
    }

    /** The width of [page] in PDF points, which the width of the pen is measured in; null when it cannot be read. */
    suspend fun pageWidthPoints(page: Int): Int? = withContext(Dispatchers.IO) { document?.let { runCatching { it.pageWidthPoints(page) }.getOrNull() } }

    private fun MarkColour.toEngine() = PdfColour(red, green, blue)

    fun chooseCopyFirst() = handle(gate.chooseCopy())

    fun editWithoutCopy() = handle(gate.chooseWithoutCopy())

    fun cancelEdit() {
        gate.cancel()
        dropPendingInk()
        markupSent = null
        reselect = null
        forgetCarry()
    }

    /** The save picker answered for the untouched copy: [target] is where it goes, or null when it was closed. */
    fun copyPicked(target: Uri?) {
        copyPickerRequest = null
        if (target == null) { gate.pickerCancelled(); return }
        val source = uri ?: return
        val ctx = getApplication<Application>()
        runCopy(
            write = {
                ContentDocumentTarget.forUri(ctx, source).openRead().use { input ->
                    (ctx.contentResolver.openOutputStream(target, "wt") ?: throw UiTextIOException(uiText(R.string.file_open_write_failed, uiVerbatim(target.toString()))))
                        .use { input.copyTo(it) }
                }
            },
            onFailure = { gate.pickerCancelled() },
        )
    }

    fun undo() {
        if (canUndo) launchEdit { s -> s.undo(::releaseDocument) }
    }

    fun redo() {
        if (canRedo) launchEdit { s -> s.redo(::releaseDocument) }
    }

    private fun handle(action: FirstEditGate.Action<PdfOp>) {
        when (action) {
            is FirstEditGate.Action.Run -> launchEdit { s -> s.apply(action.edit, ::releaseDocument) }
            is FirstEditGate.Action.CopyNextToFile -> writeCopyNextToFile(action.destination)
            is FirstEditGate.Action.OpenPicker -> copyPickerRequest = action.suggestedName
            FirstEditGate.Action.Wait -> Unit
        }
    }

    private fun writeCopyNextToFile(destination: CopyDestination.NextToFile) {
        val source = uri ?: return
        val ctx = getApplication<Application>()
        runCopy(
            write = {
                OriginalCopy.write(destination.directory, OriginalCopy.stem(fileName)) {
                    ContentDocumentTarget.forUri(ctx, source).openRead()
                }
            },
            onFailure = { gate.copyFailed(it) },
        )
    }

    /** Runs [write] off the main thread; on success the edit that waits goes ahead, on failure it never does. */
    private fun runCopy(write: () -> Unit, onFailure: (reason: UiText) -> Unit) {
        editBusy = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(write) }
            editBusy = false
            result.onSuccess { handle(gate.copyDone()) }
                .onFailure { onFailure(it.uiReason(uiText(R.string.pdf_copy_could_not_write))) }
        }
    }

    /**
     * Runs [action] on the edit session, which is started if this is the first edit, and shows the
     * document it leaves. Everything touching the session's files happens on [sessionDispatcher].
     */
    private fun launchEdit(action: (PdfEditSession) -> PdfStep) {
        if (editBusy) return
        if (uri == null) return
        editBusy = true
        viewModelScope.launch {
            val result = withContext(sessionDispatcher) {
                runCatching {
                    val s = sessionOrOpen()
                    val step = action(s)
                    step to PdfDocument.open(s.viewFile)
                }
            }
            result.onSuccess { (step, doc) -> adopt(step, doc) }
                .onFailure { editFailed(it) }
            editBusy = false
            sendInk()
        }
    }

    private fun releaseDocument() {
        document?.close()
        document = null
    }

    /** Shows [doc], the document after [step], and drops what was read from the pages it changed. */
    private fun adopt(step: PdfStep, doc: PdfDocument) {
        val countChanged = step.pageCount != pageCount
        document = doc
        pageCount = step.pageCount
        if (countChanged) pageShapes = null
        readPageShapes(doc)
        markupSelection = null
        textRevision++
        annotationCache.keys.retainAll { it !in step.changedPages }
        blockCache.clear()
        textEdit = null
        newText = null
        TextEditModel.noteFor(step.notes)?.let { toolMessage = it }
        if (countChanged) annotationCache.clear()
        publishText()
        dirty = step.modified
        canUndo = step.canUndo
        canRedo = step.canRedo
        if (countChanged) {
            shownVersions.clear()
            lineCache.clear()
            linkCache.clear()
            pageVersions.clear()
            leftOutByPage.clear()
            pageCache.clear()
            documentEpoch++
        } else {
            pageCache.drop(step.changedPages)
            for (page in step.changedPages) {
                lineCache.remove(page)
                linkCache.remove(page)
                pageVersions[page] = pageVersion(page) + 1
            }
        }
        holdAdopted(step, countChanged)
        reselectAfter(step)
    }

    /** An edit failed: say why, and put the last good picture back if the failure took it away. */
    private suspend fun editFailed(failure: Throwable) {
        dropPendingInk()
        markupSent = null
        reselect = null
        deselect()
        if (failure is PdfEngineException && failure.needsCompactedCopy) {
            needsRepairedCopy = true
            repairOffer = true
        } else {
            val missingLetter = if (failure is PdfEngineException) TextEditModel.missingLetter(failure.message) else null
            toolError = when {
                missingLetter != null -> missingLetter
                else -> failure.uiReason(uiText(R.string.pdf_edit_failed))
            }
        }
        val open = session
        if (document == null && open != null) {
            runCatching { withContext(sessionDispatcher) { PdfDocument.open(open.viewFile) } }
                .onSuccess(::reopened)
        }
        open?.let { dirty = it.step.modified; canUndo = it.step.canUndo; canRedo = it.step.canRedo }
    }

    /** Appends the edits to the file. [onResult] gets whether it worked, and why not when it did not. */
    fun save(onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val open = session
        if (open == null || !dirty) { onResult(true, null); return }
        if (editBusy) { onResult(false, uiText(R.string.pdf_save_busy)); return }
        editBusy = true
        viewModelScope.launch {
            val outcome = withContext(sessionDispatcher) {
                runCatching {
                    val saved = open.save(::releaseDocument)
                    val doc = if (document == null) PdfDocument.open(open.viewFile) else null
                    saved to doc
                }
            }
            outcome.onSuccess { (result, doc) ->
                if (doc != null) reopened(doc)
                reportSave(result, onResult)
            }.onFailure {
                runCatching { withContext(sessionDispatcher) { PdfDocument.open(open.viewFile) } }
                    .onSuccess(::reopened)
                onResult(false, it.uiReason(uiText(R.string.pdf_save_failed_generic)))
            }
            editBusy = false
        }
    }

    private fun reportSave(result: PdfEditSession.SaveOutcome, onResult: (Boolean, UiText?) -> Unit) {
        when (result) {
            is PdfEditSession.SaveOutcome.Saved -> {
                dirty = false
                for (page in 0 until pageCount) pageVersions[page] = pageVersion(page) + 1
                onResult(true, null)
            }
            PdfEditSession.SaveOutcome.NothingToSave -> { dirty = false; onResult(true, null) }
            PdfEditSession.SaveOutcome.ChangedOutside -> onResult(false, uiText(R.string.pdf_save_changed_outside))
            is PdfEditSession.SaveOutcome.Failed -> onResult(
                false,
                uiText(R.string.pdf_save_failed_export, result.message),
            )
            is PdfEditSession.SaveOutcome.Damaged -> onResult(
                false,
                uiText(R.string.pdf_save_damaged_export, result.message),
            )
        }
    }

    // Repaired copy

    /**
     * Whether the engine opened this file for reading only, because its cross-reference had to be rebuilt to
     * read it (or a later revision cannot be added to): only a compacted copy of it can be edited.
     */
    var needsRepairedCopy by mutableStateOf(false)
        private set

    /** Whether the screen should offer to save a repaired copy and edit that instead. */
    var repairOffer by mutableStateOf(false)
        private set

    /** A repaired copy that was saved and should now be opened for editing in place of this file; the screen clears it. */
    var openCopy by mutableStateOf<Uri?>(null)
        private set

    fun dismissRepairOffer() { repairOffer = false }

    fun consumeOpenCopy() { openCopy = null }

    /**
     * Writes a repaired, compacted copy of the file as the new file [target] and asks the screen to open it.
     * The file shown here is only read.
     */
    fun saveRepairedCopy(target: Uri) {
        repairOffer = false
        withCompacted(
            failed = uiText(R.string.pdf_repaired_not_saved),
            use = { copy ->
                try {
                    writeTo(target, copy.file)
                } finally {
                    copy.file.delete()
                }
            },
            onDone = { openCopy = target },
        )
    }

    /** A compacted copy waiting in the cache for the reader to look at its size and say where it goes. */
    class CompactedCopy internal constructor(internal val file: File, val originalSize: Long) {
        val size: Long = file.length()
        val isSmaller: Boolean get() = size < originalSize
    }

    /** The compacted copy the screen should show the size of; null when there is none. */
    var compactedCopy by mutableStateOf<CompactedCopy?>(null)
        private set

    /** Makes a compacted copy of the document as it stands and offers it in [compactedCopy]. */
    fun makeCompactedCopy() = withCompacted(
        failed = uiText(R.string.pdf_compacted_not_saved),
        use = { it },
        onDone = { compactedCopy = it },
    )

    /**
     * Writes the offered [compactedCopy] to the new file [target]. The original is not touched. A copy that
     * could not be written stays on offer, so another place can be picked.
     */
    fun saveCompactedTo(target: Uri) {
        if (editBusy) return
        val copy = compactedCopy ?: run {
            // The system ended Kern while the picker was open, and the copy went with it.
            toolError = uiText(R.string.pdf_compacted_not_saved)
            return
        }
        editBusy = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    writeTo(target, copy.file)
                    copy.file.delete()
                }
            }
            result.onSuccess {
                compactedCopy = null
                toolMessage = uiText(R.string.pdf_compacted_saved)
            }.onFailure { toolError = it.uiReason(uiText(R.string.pdf_compacted_not_saved)) }
            editBusy = false
        }
    }

    fun dismissCompactedCopy() {
        val copy = compactedCopy ?: return
        compactedCopy = null
        viewModelScope.launch(Dispatchers.IO) { copy.file.delete() }
    }

    /** Compacts the document, hands the copy to [use] off the main thread, then its answer to [onDone]. */
    private fun <T> withCompacted(failed: UiText, use: (CompactedCopy) -> T, onDone: (T) -> Unit) {
        if (uri == null || editBusy) return
        if (!KernkraftPdf.available) {
            toolError = uiText(R.string.pdf_engine_missing)
            return
        }
        editBusy = true
        viewModelScope.launch {
            val result = withContext(sessionDispatcher) { runCatching { use(compact()) } }
            publishText()
            result.onSuccess(onDone).onFailure { toolError = it.uiReason(failed) }
            editBusy = false
        }
    }

    private fun writeTo(target: Uri, file: File) {
        val ctx = getApplication<Application>()
        (ctx.contentResolver.openOutputStream(target, "wt") ?: throw UiTextIOException(uiText(R.string.file_open_write_failed, uiVerbatim(target.toString()))))
            .use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    /**
     * The document as it stands, compacted, in a new cache file. A file the engine cannot open for editing is
     * compacted from a copy of it as it is on disk. Runs on [sessionDispatcher].
     */
    private fun compact(): CompactedCopy {
        if (!needsRepairedCopy) {
            try {
                val open = sessionOrOpen()
                return CompactedCopy(open.compact(), open.fileLength)
            } catch (e: PdfEngineException) {
                if (!e.needsCompactedCopy) throw e
                needsRepairedCopy = true
            }
        }
        val dir = toolsCacheDir()
        val source = copyToCache(uri ?: throw UiTextIOException(uiText(R.string.pdf_no_file)), dir, uniqueName("repair-source"))
        try {
            val out = File(dir, uniqueName("repaired"))
            return when (val result = KernkraftPdf.compactFile(source.path, out.path)) {
                is KernkraftPdf.Result.Success -> CompactedCopy(out, source.length())
                is KernkraftPdf.Result.Failure -> {
                    out.delete()
                    throw UiTextIOException(result.message)
                }
            }
        } finally {
            source.delete()
        }
    }

    // --- PDF tools (merge / split) state ---------------------------------------
    /** True while a bridge operation runs. */
    var toolBusy by mutableStateOf(false)
        private set
    /** A produced file in cache, waiting for the user to choose where to save it. */
    var pendingOutput by mutableStateOf<PendingOutput?>(null)
        private set
    /** A transient success message shown briefly as a snackbar. */
    var toolMessage by mutableStateOf<UiText?>(null)
        private set
    /** An error or instructional message to display in a dialog. */
    var toolError by mutableStateOf<UiText?>(null)
        private set

    /** A cache file produced by a tool, plus a suggested save-as name. */
    data class PendingOutput(val cachePath: String, val suggestedName: String)

    /** Whether the native PDF engine is bundled in this build. */
    val engineAvailable: Boolean get() = KernkraftPdf.available

    /** Where the reader is in the document. */
    val places = PlaceKeeper(app, viewModelScope)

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
                    val doc = PdfDocument.open(ctx, decoded)
                    name to doc
                }
            }
            result.onSuccess { (name, doc) ->
                fileName = name
                document = doc
                pageCount = doc.pageCount
                readPageShapes(doc)
                loading = false
                prepareText()
            }.onFailure {
                fileName = name
                error = it.uiReason(uiText(R.string.open_failed_pdf))
                loading = false
            }
        }
    }

    /**
     * Renders [index] at [widthPx] off the main thread. The engine draws every page, so a page looks
     * the same before and after it is marked and every annotation in the file is seen; the picture
     * waits for the engine session to open. Only when the engine cannot open the file at all does the
     * framework renderer draw it (the find bar says the engine is unavailable). Null if the doc is closed.
     */
    suspend fun renderPage(index: Int, widthPx: Int): Bitmap? {
        val key = pageKey(index, widthPx)
        pageCache[key]?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            snapshotFlow { textLayer != null || textFailure != null }.first { it }
            val open = session
            if (open != null) {
                val render = runCatching { withContext(sessionDispatcher) { open.render(index, widthPx) } }.getOrNull()
                    ?: return@withContext null
                leftOutByPage[index] = render.leftOut
                return@withContext render.bitmap
            }
            renderWithFramework(index, widthPx)
        }
        bitmap?.let { pageCache.put(key, it) }
        return bitmap
    }

    /** The picture of [index] at [widthPx] as the page stands now, if it is already drawn. */
    fun cachedPage(index: Int, widthPx: Int): Bitmap? = pageCache[pageKey(index, widthPx)]

    /**
     * Draws [pages] at [widthPx] ahead of the reader, one after another, skipping those already drawn
     * and those past the document's ends. Each waits its turn on the engine's thread behind what is on
     * screen, so the screen calls this only once the pages it shows are drawn.
     */
    suspend fun prefetch(pages: List<Int>, widthPx: Int) {
        for (page in pages) {
            currentCoroutineContext().ensureActive()
            if (page in 0 until pageCount && cachedPage(page, widthPx) == null) renderPage(page, widthPx)
        }
    }

    private fun pageKey(index: Int, widthPx: Int) = PageCache.Key(index, widthPx, pageVersion(index), documentEpoch)

    private suspend fun renderWithFramework(index: Int, widthPx: Int): Bitmap? {
        val deadline = System.currentTimeMillis() + RENDER_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            // While an edit swaps the document there is none for a moment: wait for the next one
            // instead of giving the page a picture of nothing.
            val doc = document
            if (doc == null) { delay(RENDER_RETRY_MS); continue }
            val bitmap = runCatching { doc.renderPage(index, widthPx) }.getOrNull()
            if (bitmap != null) return bitmap
            if (document === doc) return null
        }
        return null
    }

    /** Writes a copy of the document as it stands, edits included, to [target]. */
    fun exportTo(target: Uri, onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val ctx = getApplication<Application>()
        val source = uri ?: run { onResult(false, uiText(R.string.pdf_export_nothing)); return }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // The edited state is read where the session's files are only ever touched: on the
                    // session's own thread, so a rebuild of the view cannot be caught half way.
                    val edited = withContext(sessionDispatcher) { session?.viewFile?.readBytes() }
                    DocumentIo.writeBytes(ctx, target, edited ?: DocumentIo.readBytes(ctx, source))
                }
            }
            onResult(result.isSuccess, result.exceptionOrNull()?.uiReasonOrNull())
        }
    }

    /**
     * Merges the open PDF with [extraUris] (appended in order) into one file.
     * Inputs are copied into the app cache and handed to the native bridge by
     * path; the result is staged in [pendingOutput] for the caller to save out.
     */
    fun merge(extraUris: List<Uri>) {
        val source = uri ?: run { toolError = uiText(R.string.pdf_merge_no_pdf); return }
        if (extraUris.isEmpty()) { toolError = uiText(R.string.pdf_merge_pick_more); return }
        runTool {
            val dir = toolsCacheDir()
            val inputs = buildList {
                add(copyToCache(source, dir, "merge_00.pdf"))
                extraUris.forEachIndexed { i, u -> add(copyToCache(u, dir, "merge_%02d.pdf".format(i + 1))) }
            }
            val out = File(dir, uniqueName("merged"))
            KernkraftPdf.merge(inputs.map { it.absolutePath }, out.absolutePath) to "merged.pdf"
        }
    }

    /**
     * Extracts a single 1-based page range (e.g. "3-7") from the open PDF into a
     * new file, staged in [pendingOutput].
     *
     * Only one produced file can be staged and saved, so a comma-separated list is
     * refused by [rangeSpecError] instead of being silently truncated to its first
     * range. Ranges are extracted one at a time.
     */
    fun extractPages(rangeSpec: String) {
        val source = uri ?: run { toolError = uiText(R.string.pdf_extract_no_pdf); return }
        val spec = rangeSpec.filterNot { it.isWhitespace() }
        rangeSpecError(spec)?.let { toolError = it; return }
        val pages = checkNotNull(pageRange(spec))
        if (pages.last > pageCount) {
            toolError = uiQuantity(R.plurals.pdf_extract_pages_in_pdf, pageCount)
            return
        }
        runTool {
            val dir = toolsCacheDir()
            val input = copyToCache(source, dir, "extract_src.pdf")
            val out = File(dir, uniqueName("extract"))
            KernkraftPdf.extract(input.absolutePath, pages.toList(), out.absolutePath) to "extract.pdf"
        }
    }

    companion object {
        /** How long a page waits for the document an edit is swapping in. */
        /** A note's icon is placed no nearer the page's right and bottom edges than this, so it stays on the page. */
        private const val NOTE_PLACEMENT_LIMIT = 0.95f

        private const val RENDER_WAIT_MS = 5_000L

        /**
         * How many pages of each kind of reading are kept. Text lines carry a box for every glyph and are
         * the heaviest; links and annotations are a few boxes a page, so more of them are kept.
         */
        private const val LINE_PAGES = 20
        private const val BLOCK_PAGES = 20
        private const val LINK_PAGES = 100
        private const val ANNOTATION_PAGES = 100
        private const val RENDER_RETRY_MS = 20L

        /** How long typing must pause before a PDF search starts. */
        private const val SEARCH_DEBOUNCE_MS = 250L

        private val SEARCHING = FindMessage(uiText(R.string.pdf_find_searching), isError = false)
        private val PREPARING_TEXT = uiText(R.string.pdf_text_preparing)

        /** What find says when [count] pages could not be read, so the matches shown may be incomplete. */
        internal fun unreadPagesMessage(count: Int) =
            FindMessage(uiQuantity(R.plurals.pdf_find_unread_pages, count), isError = true)

        /** One 1-based page range: "4" or "2-7", after whitespace has been stripped. */
        private val SINGLE_RANGE = Regex("""(\d{1,6})(?:-(\d{1,6}))?""")

        /**
         * Checks [spec] as a single 1-based page range, returning null when it is
         * usable or a message explaining why it is not. Shared with the extract
         * dialog so bad input is refused at the point of entry rather than costing
         * the user a range further down the pipeline.
         */
        fun rangeSpecError(spec: String): UiText? {
            val compact = spec.filterNot { it.isWhitespace() }
            if (compact.isEmpty()) return uiText(R.string.pdf_range_enter)
            if (compact.contains(',')) {
                return uiText(R.string.pdf_range_one_at_a_time)
            }
            val range = pageRange(compact)
                ?: return uiText(R.string.pdf_range_shape)
            if (range.first < 1) return uiText(R.string.pdf_range_from_one)
            if (range.last < range.first) return uiText(R.string.pdf_range_order)
            return null
        }

        /**
         * The pages of [spec], a single range such as "4" or "2-7" without whitespace,
         * or null when it is not shaped like one. A reversed range is empty, so
         * callers check [rangeSpecError] first.
         */
        private fun pageRange(spec: String): IntRange? {
            val match = SINGLE_RANGE.matchEntire(spec) ?: return null
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: start
            return start..end
        }

        /** An output name no earlier output of this process shares: outputs never replace a file. */
        private fun uniqueName(stem: String): String = "${stem}_${System.nanoTime()}.pdf"
    }

    /** Writes the staged [pendingOutput] to [target] (a user-picked SAF location). */
    fun saveOutputTo(target: Uri) {
        val output = pendingOutput ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val written = runCatching {
                    val source = resolveToolFile(output.cachePath)
                        ?: throw UiTextIOException(uiText(R.string.pdf_tool_output_missing))
                    DocumentIo.writeBytes(ctx, target, source.readBytes())
                }
                // Drop the staged copy only once it is safely written. If the save
                // failed there is nowhere else for this data to exist, so keep it
                // (and keep it staged) so the user can pick another destination.
                if (written.isSuccess) deleteToolFile(output.cachePath)
                written
            }
            if (result.isSuccess) {
                pendingOutput = null
                toolMessage = uiText(R.string.pdf_tool_saved)
            } else {
                val reason = result.exceptionOrNull()?.uiReasonOrNull() ?: uiText(R.string.io_no_reason)
                toolError = uiText(R.string.pdf_tool_save_failed, reason)
            }
        }
    }

    fun dismissPendingOutput() {
        val output = pendingOutput ?: return
        pendingOutput = null
        viewModelScope.launch { withContext(Dispatchers.IO) { deleteToolFile(output.cachePath) } }
    }
    fun consumeToolMessage() { toolMessage = null }
    fun consumeToolError() { toolError = null }

    /** Runs [block] off-main, mapping its [KernkraftPdf.Result] into [pendingOutput] / [toolMessage]. */
    private fun runTool(block: suspend () -> Pair<KernkraftPdf.Result, String>) {
        if (toolBusy) return
        toolBusy = true
        val staged = listOfNotNull(pendingOutput?.cachePath)
        viewModelScope.launch {
            val (result, suggestedName) = withContext(Dispatchers.IO) {
                // Anything left over from an earlier operation is dead weight.
                pruneToolsCache(staged)
                val outcome = runCatching { block() }
                    .getOrElse { KernkraftPdf.Result.Failure(it.uiReason(uiText(R.string.pdf_tool_failed))) to "" }
                // The copied inputs are only needed for the duration of the native
                // call, and a failed call leaves nothing worth keeping at all.
                pruneToolsCache(staged + (outcome.first as? KernkraftPdf.Result.Success)?.outputPaths.orEmpty())
                outcome
            }
            when (result) {
                is KernkraftPdf.Result.Success -> {
                    val paths = result.outputPaths
                    // Only one produced file can be staged for saving, so keeping just
                    // the first would discard the rest: say so rather than lose it.
                    when {
                        paths.isEmpty() -> toolError = uiText(R.string.pdf_tool_no_output)
                        paths.size > 1 -> toolError = uiQuantity(R.plurals.pdf_tool_many_files, paths.size)
                        else -> pendingOutput = PendingOutput(paths[0], suggestedName)
                    }
                }
                is KernkraftPdf.Result.Failure -> toolError = result.message
            }
            toolBusy = false
        }
    }

    /**
     * Scratch space for the native bridge. It holds plaintext copies of the user's
     * documents, so it is treated as short-lived: see [pruneToolsCache].
     */
    private val toolsCacheRoot: File
        get() = File(getApplication<Application>().cacheDir, "pdf-tools")

    private fun toolsCacheDir(): File = toolsCacheRoot.apply { mkdirs() }

    /**
     * Deletes everything in the tool cache except [keepPaths]. Call it off the main
     * thread; it never throws, because a failed cleanup must not fail an operation.
     */
    private fun pruneToolsCache(keepPaths: Collection<String> = emptyList()) {
        runCatching {
            // Resolve keep-paths exactly as the listing below resolves candidates, so a
            // path that fails canonicalisation still matches itself and survives.
            val keep = keepPaths.map {
                runCatching { File(it).canonicalPath }.getOrNull() ?: File(it).absolutePath
            }.toSet()
            toolsCacheRoot.listFiles()?.forEach { file ->
                val path = runCatching { file.canonicalPath }.getOrNull() ?: file.absolutePath
                if (path !in keep) file.deleteRecursively()
            }
        }
    }

    /**
     * Resolves [path] to a canonical file inside [toolsCacheRoot], or null if it lands
     * outside that directory, is the directory itself, or cannot be resolved. Tool
     * paths arrive from the native bridge, so every read and delete goes through this
     * to keep the reachable set to the scratch directory.
     */
    private fun resolveToolFile(path: String): File? = runCatching {
        val root = toolsCacheRoot.canonicalFile
        val file = File(path).canonicalFile
        if (file != root && file.startsWith(root)) file else null
    }.getOrNull()

    /** Deletes one staged file. Call it off the main thread; it never throws. */
    private fun deleteToolFile(path: String) {
        runCatching { resolveToolFile(path)?.deleteRecursively() }
    }

    private fun copyToCache(src: Uri, dir: File, name: String): File {
        val ctx = getApplication<Application>()
        val dest = File(dir, name)
        ctx.contentResolver.openInputStream(src)?.use { input ->
            dest.outputStream().use { input.copyTo(it) }
        } ?: throw UiTextIOException(uiText(R.string.file_open_read_failed, uiVerbatim(src.toString())))
        return dest
    }

    override fun onCleared() {
        places.close()
        shapesJob?.cancel()
        pageCache.clear()
        document?.close()
        document = null
        // The session is closed on its own thread, behind any save or edit still running there: closing
        // it earlier would delete the files such a save may need to put the document back.
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch(sessionDispatcher) {
            session?.let { runCatching { it.close() } }
            session = null
        }
        // Backstop: leaving the editor must not leave copies of the user's
        // documents behind. viewModelScope is cancelled by now, so this runs on a
        // plain background thread rather than blocking the main one.
        val root = toolsCacheRoot
        Thread({ runCatching { root.deleteRecursively() } }, "pdf-tools-cleanup").start()
    }
}
