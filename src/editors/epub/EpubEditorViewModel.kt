// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.epub

import dev.kern.shared.spell.Misspelt
import dev.kern.shared.spell.SpellSession
import dev.kern.shared.spell.Spelling
import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kern.R
import dev.kern.epubbridge.Block
import dev.kern.epubbridge.Book
import dev.kern.epubbridge.BookCaret
import dev.kern.epubbridge.BookChange
import dev.kern.epubbridge.BookEdit
import dev.kern.epubbridge.BookException
import dev.kern.epubbridge.BookSpan
import dev.kern.epubbridge.Chapter
import dev.kern.epubbridge.ContentsEntry
import dev.kern.epubbridge.RunStyle
import dev.kern.epubbridge.SaveOutcome
import dev.kern.i18n.UiText
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiReasonOrNull
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import dev.kern.shared.find.FindMessages
import dev.kern.shared.find.FindSearch
import dev.kern.shared.find.FindState
import dev.kern.shared.find.FindTarget
import dev.kern.shared.find.SegmentMatch
import dev.kern.shared.find.TextMatch
import dev.kern.shared.io.ContentDocumentTarget
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.io.WorkingCopy
import dev.kern.shared.place.PlaceKeeper
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * EPUB editor state. kernkraft holds the book: its text, its undo history and its saving. This keeps the blocks of
 * each chapter as they were last read, and sends changes back.
 */
class EpubEditorViewModel @JvmOverloads constructor(
    app: Application,
    private val opener: BookOpener = KernkraftBookOpener(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : AndroidViewModel(app), FindTarget {

    var fileName by mutableStateOf("")
        private set
    var bookTitle by mutableStateOf("")
        private set
    /** False while the book is read; a book opens for reading. */
    var editing by mutableStateOf(false)

    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    var currentChapter by mutableIntStateOf(0)
        private set
    var chapters by mutableStateOf<List<Chapter>>(emptyList())
        private set
    private val blocks = mutableStateMapOf<String, List<Block>>()

    /** The book's own contents, nested. */
    var contents by mutableStateOf<List<ContentsEntry>>(emptyList())
        private set

    /** A block a link or a line of the contents asked for, until the page has brought it into view. */
    var wanted by mutableStateOf<BlockSpot?>(null)

    /** Whether the next chapter is to the left, or null when the book does not say. */
    var pagesRightToLeft by mutableStateOf<Boolean?>(null)
        private set

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** Whether the book has changes its document does not. */
    var dirty by mutableStateOf(false)
        private set

    /** A change the engine refused, until it has been read. */
    var problem by mutableStateOf<UiText?>(null)

    /** The text picked in the block being typed in: empty where only the caret stands. */
    var selection by mutableStateOf<BookSpan?>(null)

    /** Where the caret is to be put after a change, until the block has taken it. */
    var caret by mutableStateOf<BookCaret?>(null)

    /** Set while a save waits for leave to remove the book's signature. */
    var signatureAsked by mutableStateOf<((Boolean) -> Unit)?>(null)
        private set

    private var uri: Uri? = null
    private var book: Book? = null
    private var copy: WorkingCopy? = null
    private var started = false
    private var saving = 0
    private var cleared = false

    val chapterCount: Int get() = chapters.size
    val currentBlocks: List<Block> get() = blocksOf(currentChapter)

    private fun blocksOf(chapter: Int): List<Block> = chapters.getOrNull(chapter)?.let { blocks[it.id] }.orEmpty()

    fun chapterTitles(): List<String> = chapters.map { it.title }

    fun picture(entry: String): ByteArray? = attempt { book?.picture(entry) }

    // Changes

    /** Runs [work] on the book, keeping the message of a refusal to show. */
    private fun <T> attempt(work: () -> T?): T? = try {
        work()
    } catch (e: BookException) {
        problem = e.words()
        null
    }

    private fun change(work: Book.() -> BookChange): Boolean {
        val open = book ?: return false
        val made = attempt { open.work() } ?: return false
        take(open, made)
        return true
    }

    private fun take(open: Book, made: BookChange) {
        val shown = chapters.getOrNull(currentChapter)?.id
        made.chapterList?.let { list ->
            chapters = list
            blocks.keys.retainAll(list.map { it.id }.toSet())
        }
        val stale = made.chapters.toSet() + chapters.map { it.id }.filter { it !in blocks }
        for (id in stale) {
            if (chapters.any { it.id == id }) attempt { open.blocks(id) }?.let { blocks[id] = it }
        }
        made.contents?.let { contents = it }
        canUndo = made.canUndo
        canRedo = made.canRedo
        dirty = made.modified || copy?.unwritten == true
        // The change is shown where it was made; a chapter list that moved keeps the chapter that was open.
        val at = made.chapters.firstNotNullOfOrNull { id -> chapters.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
            ?: chapters.indexOfFirst { it.id == shown }.takeIf { it >= 0 }
            ?: currentChapter.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        currentChapter = at
        caret = made.caret
    }

    private fun chapterId(): String? = chapters.getOrNull(currentChapter)?.id

    /** What has been typed into the block at [position] of the shown chapter. */
    fun setText(position: Int, text: String) {
        val id = chapterId() ?: return
        if (currentBlocks.getOrNull(position)?.text == text) return
        change { edit(BookEdit.SetText(id, position, text)) }
    }

    /** Enter at [at] in the block at [position], whose text is [text] without the new line. */
    fun split(position: Int, text: String, at: Int) {
        val id = chapterId() ?: return
        setText(position, text)
        change { edit(BookEdit.Split(id, position, at)) }
    }

    /** Backspace at the start of the block at [position]. */
    fun join(position: Int) {
        val id = chapterId() ?: return
        if (position <= 0) return
        change { edit(BookEdit.Join(id, position)) }
    }

    fun undo() {
        change { undo() }
    }

    fun redo() {
        change { redo() }
    }

    /** The text picked in the block at [position] of the shown chapter. */
    fun select(position: Int, from: Int, to: Int) {
        selection = chapterId()?.let { BookSpan(it, position, from, to) }
    }

    /** The block being typed in, when there is one. */
    val focused: Block? get() = selection?.let { picked -> currentBlocks.getOrNull(picked.block) }

    /** Whether all the picked text has [style]. */
    fun has(style: RunStyle): Boolean {
        val picked = selection ?: return false
        val block = focused ?: return false
        var start = 0
        var seen = false
        for (run in block.runs) {
            val end = start + run.text.length
            if (start < picked.to && end > picked.from) {
                if (!run.has(style)) return false
                seen = true
            }
            start = end
        }
        return seen
    }

    fun toggle(style: RunStyle) {
        val picked = selection?.takeIf { it.from < it.to } ?: return
        change { edit(BookEdit.Format(picked, style, !has(style))) }
    }

    /** Makes the block being typed in a heading of [level], or a paragraph without one. */
    fun setKind(level: Int?) {
        val picked = selection ?: return
        change { edit(BookEdit.SetKind(picked.chapter, picked.block, level)) }
    }

    // Changes to the chapters themselves

    /** A new chapter after the shown one, which is then shown. */
    fun addChapter(title: String) {
        val at = (currentChapter + 1).coerceAtMost(chapters.size)
        if (change { edit(BookEdit.AddChapter(at, title)) }) goToChapter(at)
    }

    fun renameChapter(title: String) {
        val id = chapterId() ?: return
        change { edit(BookEdit.RenameChapter(id, title)) }
    }

    /** Moves the shown chapter [by] places, and stays on it. */
    fun moveChapter(by: Int) {
        val id = chapterId() ?: return
        val to = currentChapter + by
        if (to !in chapters.indices) return
        if (change { edit(BookEdit.MoveChapter(id, to)) }) goToChapter(chapters.indexOfFirst { it.id == id })
    }

    fun deleteChapter() {
        val id = chapterId() ?: return
        change { edit(BookEdit.DeleteChapter(id)) }
    }

    // Spelling

    /** The language the book names, or empty. */
    var language by mutableStateOf("")
        private set

    /** Each block is checked by itself; this keeps what was ignored and which word is picked. */
    val spell = SpellSession(Spelling.of(app), viewModelScope) { null }

    /** Puts [with] where the marked word stands in the block being typed in. */
    fun replaceWord(word: Misspelt, with: String) {
        val at = selection?.block ?: return
        val text = currentBlocks.getOrNull(at)?.text ?: return
        if (word.standsIn(text)) setText(at, text.replaceRange(word.from, word.to, with))
    }

    // Find and replace

    override val find = FindState()

    /** A block: [position] in the list of the chapter at [chapter]. */
    data class BlockSpot(val chapter: Int, val position: Int)

    /** The matches, searched off the main thread and grouped by block for the reader. */
    internal val search = FindSearch(viewModelScope, find, groupOf = { spot: BlockSpot -> spot }) {
        chapters.indices.asSequence().flatMap { c ->
            blocksOf(c).asSequence().mapIndexedNotNull { i, block -> if (block.typed) BlockSpot(c, i) to block.text else null }
        }
    }

    val matches: List<SegmentMatch<BlockSpot>> get() = search.matches

    override val matchCount: Int get() = matches.size
    override val matchesCapped: Boolean get() = search.capped
    override val canReplace: Boolean get() = true

    val currentMatch: SegmentMatch<BlockSpot>? get() = matches.getOrNull(find.currentIn(matches.size))

    private fun span(spot: BlockSpot, match: TextMatch) =
        chapters.getOrNull(spot.chapter)?.let { BookSpan(it.id, spot.position, match.start, match.end) }

    override fun replaceCurrent() {
        val finder = find.finder ?: return
        val match = currentMatch ?: return
        val text = blocksOf(match.key.chapter).getOrNull(match.key.position)?.text ?: return
        finder.expand(text, match.match, find.replacement)
            .onSuccess { with ->
                val span = span(match.key, match.match) ?: return
                if (change { replace(listOf(span), with) }) {
                    find.message = null
                    find.reveal()
                }
            }
            .onFailure { find.message = FindMessages.failed(it) }
    }

    /**
     * Replaces every match in every chapter; nothing changes if any replacement fails. Matches that all take the same
     * words are one step of undo; a regex replacement that differs from match to match is one step for each block.
     */
    override fun replaceAll() {
        val finder = find.finder ?: return
        val spans = ArrayList<Pair<BookSpan, String>>()
        val rewritten = ArrayList<BookEdit.SetText>()
        chapters.forEachIndexed { c, chapter ->
            blocksOf(c).forEachIndexed { i, block ->
                if (!block.typed) return@forEachIndexed
                val found = finder.findAll(block.text)
                if (found.isEmpty()) return@forEachIndexed
                for (match in found) {
                    val with = finder.expand(block.text, match, find.replacement)
                        .getOrElse { find.message = FindMessages.failed(it); return }
                    spans += BookSpan(chapter.id, i, match.start, match.end) to with
                }
                val whole = finder.replaceAll(block.text, find.replacement)
                    .getOrElse { find.message = FindMessages.failed(it); return }
                rewritten += BookEdit.SetText(chapter.id, i, whole.value)
            }
        }
        val words = spans.map { it.second }.distinct()
        val done = when (words.size) {
            0 -> true
            1 -> change { replace(spans.map { it.first }, words.single()) }
            else -> rewritten.all { edit -> change { edit(edit) } }
        }
        if (done) find.message = FindMessages.replaced(spans.size, find.deletes)
    }

    // Chapters

    fun goToChapter(index: Int) {
        if (index !in chapters.indices || index == currentChapter) return
        currentChapter = index
        selection = null
        // Every chapter opens at its beginning, however it was reached.
        places.note(PlaceKeeper.CHAPTER to index, PlaceKeeper.ITEM to 0, PlaceKeeper.PART to 0)
    }

    /** Shows the chapter [id], at the block that holds [anchor] where one is named. */
    fun goToPlace(id: String, anchor: String?) {
        val at = chapters.indexOfFirst { it.id == id }
        if (at < 0) return
        val block = if (anchor == null) 0 else blocksOf(at).indexOfFirst { anchor in it.anchors }
        val moved = at != currentChapter
        goToChapter(at)
        // A chapter just opened is at its top already.
        if (block > 0 || (block == 0 && !moved)) wanted = BlockSpot(at, block)
    }

    /** Follows a link that leads into the book, and says so where it leads nowhere. */
    fun follow(link: String) {
        val from = chapters.getOrNull(currentChapter)?.path
        val place = from?.let { BookLinks.place(it, link) }
        val chapter = place?.let { found -> chapters.firstOrNull { it.path == found.path } }
        if (chapter == null) problem = uiText(R.string.epub_link_nowhere) else goToPlace(chapter.id, place.anchor)
    }

    /** Where the reader is in the document. */
    val places = PlaceKeeper(app, viewModelScope)

    // Opening, saving and closing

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
        // Not cancelled part way, so a book opened as the screen is left is still closed.
        viewModelScope.launch(NonCancellable) {
            // Read apart from the content, so a file that fails to open still shows its name.
            var name = ""
            val result = withContext(io) {
                runCatching {
                    DocumentIo.tryPersist(ctx, decoded)
                    places.open(decoded)
                    name = DocumentIo.displayName(ctx, decoded)
                    val target = ContentDocumentTarget.forUri(ctx, decoded)
                    val working = WorkingCopy.open(File(ctx.cacheDir, "books"), target, BOOK_FILE, BOOK_WORDS)
                    try {
                        val opened = opener.open(working.file)
                        val read = opened.opened.chapters.associate { it.id to opened.blocks(it.id) }
                        Triple(working, opened, read)
                    } catch (e: Throwable) {
                        working.close()
                        throw e
                    }
                }
            }
            fileName = name
            result.onSuccess { (working, opened, read) ->
                copy = working
                book = opened
                bookTitle = opened.opened.title
                chapters = opened.opened.chapters
                contents = opened.opened.contents
                blocks.putAll(read)
                pagesRightToLeft = opened.opened.rightToLeft
                language = opened.opened.language
                canUndo = opened.opened.canUndo
                canRedo = opened.opened.canRedo
                currentChapter = places.index(PlaceKeeper.CHAPTER, chapters.size)
                if (cleared) release()
            }.onFailure {
                error = if (it is BookException) it.words() else it.uiReason(uiText(R.string.open_failed_epub))
            }
            loading = false
        }
    }

    /** Saves over the document; a signed book asks first. */
    fun save(onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val working = copy ?: return onResult(false, uiText(R.string.save_nothing))
        write(onResult, { book, accept -> book.save(acceptUnsigned = accept) }) {
            working.writeBack()
        }
    }

    /** Writes a copy of the book to [target], leaving the document as it was. */
    fun exportTo(target: Uri, onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val working = copy ?: return onResult(false, uiText(R.string.save_nothing))
        val out = working.copyFile()
        write(onResult, { book, accept -> book.save(out.path, accept) }) {
            working.writeCopy(out, ContentDocumentTarget.forUri(getApplication(), target))
        }
    }

    private fun write(
        onResult: (Boolean, UiText?) -> Unit,
        save: (Book, Boolean) -> SaveOutcome,
        accept: Boolean = false,
        deliver: () -> Unit,
    ) {
        val open = book ?: return onResult(false, uiText(R.string.save_nothing))
        saving++
        viewModelScope.launch(NonCancellable) {
            val result = withContext(io) {
                runCatching { save(open, accept).also { if (it == SaveOutcome.SAVED) deliver() } }
            }
            saving--
            result.onSuccess { outcome ->
                if (outcome == SaveOutcome.SAVED) {
                    if (!cleared) dirty = copy?.unwritten == true
                    onResult(true, null)
                } else {
                    signatureAsked = { yes ->
                        signatureAsked = null
                        if (yes) write(onResult, save, accept = true, deliver) else onResult(false, uiText(R.string.epub_not_saved_signature))
                    }
                }
            }.onFailure {
                // The engine may have saved the copy while the document stays behind.
                if (!cleared && copy?.unwritten == true) dirty = true
                onResult(false, if (it is BookException) it.words() else it.uiReasonOrNull())
            }
            if (cleared && saving == 0) release()
        }
    }

    override fun onCleared() {
        cleared = true
        places.close()
        if (saving == 0) release()
    }

    private fun release() {
        try {
            book?.close()
        } catch (e: BookException) {
            // The screen is gone, and a handle that will not close is freed with the process.
        }
        book = null
        copy?.close()
        copy = null
    }

    /** What to say of the engine's refusal. */
    private fun BookException.words(): UiText = when (kind) {
        "Drm" -> uiText(R.string.epub_drm)
        "NotABook", "Archive" -> uiText(R.string.epub_not_valid)
        else -> message?.let(::uiVerbatim) ?: uiText(R.string.open_failed_epub)
    }
}
