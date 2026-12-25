package dev.kern.browser

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kern.R
import dev.kern.editors.epub.BookChoice
import dev.kern.editors.epub.BookMaker
import dev.kern.editors.epub.KernkraftBookMaker
import dev.kern.editors.pdf.KernkraftPdfMaker
import dev.kern.editors.pdf.PageSizeChoice
import dev.kern.editors.pdf.PdfMaker
import dev.kern.editors.pptx.DeckChoice
import dev.kern.editors.pptx.DeckMaker
import dev.kern.editors.pptx.KernkraftDeckMaker
import dev.kern.shared.DocumentFormat
import dev.kern.shared.place.PlaceStore
import dev.kern.slidesbridge.DeckTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BrowserView { RECENT, ALL }
enum class BrowserLayout { LIST, GRID }
enum class SortKey(@StringRes val labelRes: Int) {
    RECENT(R.string.sort_key_recent),
    NAME(R.string.sort_key_name),
    SIZE(R.string.sort_key_size),
    TYPE(R.string.sort_key_type),
}

/**
 * File browser state: storage access, the scan results, persisted pins/recents,
 * and the view controls (tab, search, format filter, layout, sort). Exposes the
 * derived lists the screen renders plus the pin/open/delete actions.
 */
class FileBrowserViewModel(app: Application) : AndroidViewModel(app) {

    private val store = BrowserStore(app)

    var hasAccess by mutableStateOf(false)
        private set

    /** True while a scan runs whose folders the current list does not show yet. */
    var loading by mutableStateOf(false)
        private set

    /** True while any scan runs, including one behind a list already on screen. */
    var scanning by mutableStateOf(false)
        private set

    private var docs by mutableStateOf<List<ScannedDoc>>(emptyList())
    var pins by mutableStateOf<Set<String>>(emptySet())
        private set
    private var recents by mutableStateOf<List<String>>(emptyList())

    var view by mutableStateOf(BrowserView.RECENT)
        private set
    var query by mutableStateOf("")
        private set
    var filter by mutableStateOf<DocumentFormat?>(null)
        private set
    var layout by mutableStateOf(BrowserLayout.LIST)
        private set
    var sort by mutableStateOf(SortKey.RECENT)
        private set
    var sortAscending by mutableStateOf(false)
        private set

    // The folder choice (Documents, Downloads) that `docs` shows; null before the
    // first scan and while storage access is missing.
    private var shownFolders: Pair<Boolean, Boolean>? = null

    // The folder choice asked for last; null while storage access is missing.
    private var wantedFolders: Pair<Boolean, Boolean>? = null

    // Set when files or the folder choice may have changed since the running scan
    // began, so its result is dropped and the folders are read again.
    private var outdated = false

    /**
     * Re-checks permission and scans the enabled folders. The current list stays on
     * screen until the scan is done. One scan runs at a time: a call during a scan
     * makes that scan start over, so an older result never replaces a newer one.
     */
    fun refresh(scanDocuments: Boolean, scanDownloads: Boolean) {
        hasAccess = FileScanner.hasAccess(getApplication())
        pins = store.pins()
        recents = store.recents()
        outdated = true
        if (!hasAccess) {
            docs = emptyList()
            shownFolders = null
            wantedFolders = null
            loading = false
            return
        }
        val folders = scanDocuments to scanDownloads
        wantedFolders = folders
        loading = folders != shownFolders
        if (!scanning) {
            scanning = true
            viewModelScope.launch { scanUntilCurrent() }
        }
    }

    private suspend fun scanUntilCurrent() {
        while (outdated) {
            outdated = false
            val folders = wantedFolders ?: break
            val scanned = withContext(Dispatchers.IO) { FileScanner.scan(folders.first, folders.second) }
            if (outdated) continue
            docs = scanned
            shownFolders = folders
            loading = false
        }
        scanning = false
    }

    fun selectView(v: BrowserView) { view = v }
    fun updateQuery(q: String) { query = q }
    fun selectFilter(f: DocumentFormat?) { filter = f }
    fun toggleLayout() { layout = if (layout == BrowserLayout.LIST) BrowserLayout.GRID else BrowserLayout.LIST }

    /** Picks a sort field; tapping the active field again reverses direction. */
    fun pickSort(key: SortKey) {
        if (key == sort) sortAscending = !sortAscending
        else {
            sort = key
            sortAscending = key == SortKey.NAME || key == SortKey.TYPE
        }
    }

    // --- derived lists ---------------------------------------------------------

    private fun matchesQuery(d: ScannedDoc) = query.isBlank() || d.name.contains(query, ignoreCase = true)

    val pinnedDocs: List<ScannedDoc> get() = docs.filter { it.path in pins }

    val recentDocs: List<ScannedDoc>
        get() {
            val byPath = docs.associateBy { it.path }
            return recents.mapNotNull { byPath[it] }.filter { matchesQuery(it) }
        }

    val allDocs: List<ScannedDoc>
        get() {
            val filtered = docs.filter { matchesQuery(it) && (filter == null || it.format == filter) }
            val ascending = filtered.sortedWith(comparatorFor(sort))
            return if (sortAscending) ascending else ascending.reversed()
        }

    private fun comparatorFor(key: SortKey): Comparator<ScannedDoc> = when (key) {
        SortKey.RECENT -> compareBy { it.modified }
        SortKey.NAME -> compareBy { it.name.lowercase() }
        SortKey.SIZE -> compareBy { it.size }
        SortKey.TYPE -> compareBy({ it.format.ordinal }, { it.name.lowercase() })
    }

    // --- actions ---------------------------------------------------------------

    fun isPinned(d: ScannedDoc) = d.path in pins

    fun togglePin(d: ScannedDoc) {
        store.togglePin(d.path)
        pins = store.pins()
    }

    fun recordOpen(d: ScannedDoc) = recordOpen(d.path)

    private fun recordOpen(path: String) {
        store.recordOpen(path)
        recents = store.recents()
    }

    /** The folders Create offers, read off the main thread. */
    suspend fun createFolders(scanDocuments: Boolean, scanDownloads: Boolean): List<CreateFolder> =
        withContext(Dispatchers.IO) { FileScanner.folders(scanDocuments, scanDownloads) }

    /** Makes the file Create was asked for and, once made, counts it as opened. */
    private val decks: DeckMaker = KernkraftDeckMaker(app)
    private val pdfs: PdfMaker = KernkraftPdfMaker(app)
    private val books: BookMaker = KernkraftBookMaker(app)

    /** The themes a new presentation can have; none where none can be made. */
    suspend fun deckThemes(): List<DeckTheme> = withContext(Dispatchers.IO) { decks.themes() }

    /** Whether a new PDF can be made. */
    val canMakePdf: Boolean get() = pdfs.available

    /** Whether a new book can be made. */
    val canMakeBook: Boolean get() = books.available

    suspend fun create(kind: NewFileKind, folder: File, typed: String, choice: NewFileChoice? = null): NewFileResult {
        val assets = getApplication<Application>().assets
        val result = withContext(Dispatchers.IO) {
            NewFile.create(
                kind,
                folder,
                typed,
                { asset -> assets.open(asset).use { it.readBytes() } },
                maker(choice),
            )
        }
        if (result is NewFileResult.Created) recordOpen(result.file.absolutePath)
        return result
    }

    /** What writes a new file of a kind the app makes itself, as [choice] says; none for the other kinds. */
    private fun maker(choice: NewFileChoice?): (() -> ByteArray)? = when (choice) {
        is DeckChoice -> ({ decks.make(choice) })
        is PageSizeChoice -> ({ pdfs.make(choice) })
        is BookChoice -> ({ books.make(choice) })
        else -> null
    }

    /** Deletes the file from disk and prunes it from pins/recents. Returns success. */
    fun delete(d: ScannedDoc): Boolean {
        val ok = runCatching { File(d.path).delete() }.getOrDefault(false)
        if (ok) {
            outdated = true
            store.forget(d.path)
            PlaceStore.of(getApplication()).forget(Uri.fromFile(File(d.path)))
            docs = docs.filter { it.path != d.path }
            pins = store.pins()
            recents = store.recents()
        }
        return ok
    }
}
