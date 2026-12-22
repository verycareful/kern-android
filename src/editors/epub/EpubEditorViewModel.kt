package dev.kern.editors.epub

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kern.shared.find.FindMessages
import dev.kern.shared.find.FindState
import dev.kern.shared.find.FindTarget
import dev.kern.shared.find.SegmentMatch
import dev.kern.shared.find.FindSearch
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
 * EPUB editor state. Chapters are loaded once; the user pages through them (TOC +
 * prev/next) and edits block text. Edits are tracked by (chapter index, block
 * index) so saving applies only them onto the EPUB as it was opened (see [EpubDocument]).
 * They are kept after a save: every save writes all edits since the book was opened.
 */
class EpubEditorViewModel(app: Application) : AndroidViewModel(app), FindTarget {

    var fileName by mutableStateOf("")
        private set
    var bookTitle by mutableStateOf("")
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    var currentChapter by mutableIntStateOf(0)
        private set

    private var chapters by mutableStateOf<List<EpubDocument.Chapter>>(emptyList())

    /** Whether the next chapter is to the left, or null when the book does not say. */
    var pagesRightToLeft by mutableStateOf<Boolean?>(null)
        private set
    private val edits = mutableStateMapOf<Pair<Int, Int>, String>()

    /** The [edits] the file has. */
    private var savedEdits by mutableStateOf<Map<Pair<Int, Int>, String>>(emptyMap())

    private var uri: Uri? = null
    private var originalBytes: ByteArray? = null
    private var started = false

    val chapterCount: Int get() = chapters.size
    val dirty: Boolean get() = edits.toMap() != savedEdits
    val currentBlocks: List<EpubDocument.Block> get() = chapters.getOrNull(currentChapter)?.blocks ?: emptyList()

    fun chapterTitles(): List<String> = chapters.map { it.title }

    /** Current (possibly edited) text for a block in the current chapter. */
    fun blockText(block: EpubDocument.Block): String = blockText(currentChapter, block)

    private fun blockText(chapter: Int, block: EpubDocument.Block): String = edits[chapter to block.index] ?: block.text

    fun editBlock(block: EpubDocument.Block, text: String) = setBlockText(currentChapter, block, text)

    private fun setBlockText(chapter: Int, block: EpubDocument.Block, text: String) {
        val key = chapter to block.index
        if (text == block.text) edits.remove(key) else edits[key] = text
    }

    // Find and replace

    override val find = FindState()

    /** A block: [position] in the [chapter]'s block list (not the block's own index). */
    data class BlockSpot(val chapter: Int, val position: Int)

    /** The matches, searched off the main thread and grouped by block for the reader. */
    internal val search = FindSearch(viewModelScope, find, groupOf = { spot: BlockSpot -> spot }) {
        chapters.asSequence().flatMapIndexed { c, chapter ->
            chapter.blocks.asSequence().mapIndexed { i, block -> BlockSpot(c, i) to blockText(c, block) }
        }
    }

    val matches: List<SegmentMatch<BlockSpot>> get() = search.matches

    override val matchCount: Int get() = matches.size
    override val matchesCapped: Boolean get() = search.capped
    override val canReplace: Boolean get() = true

    val currentMatch: SegmentMatch<BlockSpot>? get() = matches.getOrNull(find.currentIn(matches.size))

    override fun replaceCurrent() {
        val finder = find.finder ?: return
        val match = currentMatch ?: return
        val block = chapters.getOrNull(match.key.chapter)?.blocks?.getOrNull(match.key.position) ?: return
        finder.replaceAt(blockText(match.key.chapter, block), match.match, find.replacement)
            .onSuccess {
                setBlockText(match.key.chapter, block, it)
                find.message = null
                find.reveal()
            }
            .onFailure { find.message = FindMessages.failed(it) }
    }

    /** Replaces every match in every chapter; nothing changes if any replacement fails. */
    override fun replaceAll() {
        val finder = find.finder ?: return
        val outcome = runCatching {
            chapters.flatMapIndexed { c, chapter ->
                chapter.blocks.mapNotNull { block ->
                    val text = blockText(c, block)
                    if (finder.count(text) == 0) null else Triple(c, block, finder.replaceAll(text, find.replacement).getOrThrow())
                }
            }
        }
        val changes = outcome.getOrElse { find.message = FindMessages.failed(it); return }
        for ((c, block, result) in changes) setBlockText(c, block, result.value)
        find.message = FindMessages.replaced(changes.sumOf { it.third.count }, find.deletes)
    }

    fun goToChapter(index: Int) {
        if (index !in chapters.indices || index == currentChapter) return
        currentChapter = index
        // Every chapter opens at its beginning, however it was reached.
        places.note(PlaceKeeper.CHAPTER to index, PlaceKeeper.ITEM to 0, PlaceKeeper.PART to 0)
    }

    fun nextChapter() = goToChapter(currentChapter + 1)
    fun previousChapter() = goToChapter(currentChapter - 1)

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
                    Triple(name, bytes, EpubDocument.read(bytes))
                }
            }
            result.onSuccess { (name, bytes, parsed) ->
                fileName = name
                bookTitle = parsed.title
                originalBytes = bytes
                chapters = parsed.chapters
                pagesRightToLeft = parsed.pagesRightToLeft
                currentChapter = places.index(PlaceKeeper.CHAPTER, chapters.size)
                loading = false
            }.onFailure {
                fileName = name
                error = it.uiReason(uiText(R.string.open_failed_epub))
                loading = false
            }
        }
    }

    fun save(onResult: (ok: Boolean, message: UiText?) -> Unit) {
        val target = uri ?: run { onResult(false, uiText(R.string.save_nothing)); return }
        val snapshot = edits.toMap()
        write(target, snapshot) { ok, msg ->
            if (ok) savedEdits = snapshot
            onResult(ok, msg)
        }
    }

    fun exportTo(target: Uri, onResult: (ok: Boolean, message: UiText?) -> Unit) =
        write(target, edits.toMap(), onResult)

    private fun write(
        target: Uri,
        snapshot: Map<Pair<Int, Int>, String>,
        onResult: (ok: Boolean, message: UiText?) -> Unit,
    ) {
        val ctx = getApplication<Application>()
        val bytes = originalBytes ?: run { onResult(false, uiText(R.string.save_nothing)); return }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { DocumentIo.writeBytes(ctx, target, EpubDocument.applyEditsAndSerialize(bytes, snapshot)) }
            }
            onResult(result.isSuccess, result.exceptionOrNull()?.uiReasonOrNull())
        }
    }
}
