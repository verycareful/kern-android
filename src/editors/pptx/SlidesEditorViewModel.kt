// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiReasonOrNull
import dev.kern.i18n.uiText
import dev.kern.shared.io.ContentDocumentTarget
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.io.DocumentTarget
import dev.kern.shared.io.FileStamp
import dev.kern.shared.io.WorkingCopy
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.spell.Misspelt
import dev.kern.shared.spell.SpellSession
import dev.kern.shared.spell.Spelling
import dev.kern.slidesbridge.Align
import dev.kern.slidesbridge.Backend
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Caret
import dev.kern.slidesbridge.Changes
import dev.kern.slidesbridge.ControlKind
import dev.kern.slidesbridge.CustomShowOp
import dev.kern.slidesbridge.DeckMacros
import dev.kern.slidesbridge.DeckOpened
import dev.kern.slidesbridge.DesignOp
import dev.kern.slidesbridge.EngineNames
import dev.kern.slidesbridge.FailureKind
import dev.kern.slidesbridge.Hit
import dev.kern.slidesbridge.InkPoint
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.Layout
import dev.kern.slidesbridge.MacroFailure
import dev.kern.slidesbridge.ModelLook
import dev.kern.slidesbridge.Movement
import dev.kern.slidesbridge.NewFill
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.PdfOptions
import dev.kern.slidesbridge.Picture
import dev.kern.slidesbridge.Position
import dev.kern.slidesbridge.Problem
import dev.kern.slidesbridge.Quad
import dev.kern.slidesbridge.RunChange
import dev.kern.slidesbridge.ShowClip
import dev.kern.slidesbridge.ShowStanding
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.SlideEffect
import dev.kern.slidesbridge.SlideLayers
import dev.kern.slidesbridge.SlideOp
import dev.kern.slidesbridge.SectionRef
import dev.kern.slidesbridge.SlideRef
import dev.kern.slidesbridge.SlideTransition
import dev.kern.slidesbridge.SlideWord
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import dev.kern.slidesbridge.Target
import dev.kern.slidesbridge.TextStyle
import dev.kern.slidesbridge.TimingOp
import dev.kern.slidesbridge.Toggle
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The layers a point can be typed into: a text box or shape, a table, or a group that holds them. */
private val TYPING_KINDS = setOf("shape", "table", "group")

/** How much closer than the fit a slide must be zoomed for the visible part to be painted again. */
private const val DETAIL_FROM = 1.05

private const val THUMBNAIL_WIDTH = 320

/** The question the engine asks before writing a deck with macros to a kind that cannot hold them. */
private const val DROPS_MACROS = "dropsMacros"

/** How much of the slide, each way, the box a new model is fitted into takes. */
private const val MODEL_SHARE = 0.6f

/** How long after a change the recovery copy is written, so that typing does not write at every letter. */
private const val KEEP_AFTER_MS = 2000L

/** Points around an object's box in which a finger still touches it, so lines can be picked. */
private const val TOUCH_SLACK = 6f
private const val SPELL_TAG = "SlideSpelling"

/** Points an arrow key moves a selected object. */
private const val NUDGE = 5f

/** What the screen draws over the text being typed: the caret, the selection and the toolbar's marks. */
data class TextOverlay(
    val caret: Caret? = null,
    /** The carets at the two ends of a selection, where the handles go. */
    val from: Caret? = null,
    val to: Caret? = null,
    val quads: List<Quad> = emptyList(),
    val style: TextStyle = TextStyle(),
)

/** What the screen shows of the slide: its scale in pixels to the point when fitted and now, and the part on screen. */
data class Looking(val fit: Float, val scale: Float, val visible: Box)

/** A find match on [slide]: its boxes on [layer], before the object is turned. */
data class FoundText(val slide: Int, val layer: Long, val quads: List<Quad>)

/** A protected deck waiting for its password; [wrong] says the last one given was not it. Answering null gives up. */
class PasswordQuestion(val wrong: Boolean, val answer: (String?) -> Unit)

/** A save waiting for the user to agree to what it would remove. */
class SaveQuestion(val asks: List<String>, val answer: (Boolean) -> Unit)

/**
 * A presentation open in the slides engine: the slide on screen as pictures of its objects, typing into their text, and
 * saving. Every change is made in the engine; this holds no model of the deck of its own.
 */
class SlidesEditorViewModel(
    app: Application,
    private val opener: DeckOpener,
    private val io: CoroutineDispatcher,
    private val painting: CoroutineDispatcher,
    spelling: Spelling = Spelling.of(app),
) : AndroidViewModel(app), SlideInput {

    constructor(app: Application) : this(app, KernkraftDeckOpener(app), Dispatchers.IO, Dispatchers.Default.limitedParallelism(1))

    var fileName by mutableStateOf("")
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    var dirty by mutableStateOf(false)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var opened by mutableStateOf<DeckOpened?>(null)
        private set
    var slides by mutableStateOf<List<SlideRef>>(emptyList())
        private set

    /** The deck's sections; a slide before the first belongs to none. */
    var sections by mutableStateOf<List<SectionRef>>(emptyList())
        private set
    private var shownSlide by mutableIntStateOf(0)
    var currentSlide: Int
        get() = shownSlide
        private set(value) {
            shownSlide = value
            places.note(PlaceKeeper.SLIDE to value)
        }

    /** The shown slide's objects; null until they are read. */
    var content by mutableStateOf<SlideLayers?>(null)
        private set
    private var contentSlide: Int? = null
    private var contentStale = true

    var backend by mutableStateOf<Backend?>(null)
        private set

    /** What the engine or the file last refused to do, said under the top bar. */
    var message by mutableStateOf<UiText?>(null)

    var saveQuestion by mutableStateOf<SaveQuestion?>(null)
        private set

    var passwordQuestion by mutableStateOf<PasswordQuestion?>(null)
        private set

    /** The deck was read from an old `.ppt`, `.pps` or `.pot` file, and has not been saved as a new one. */
    var converted by mutableStateOf(false)
        private set

    /** What the old presentation held that the deck does not. */
    var notCarried by mutableStateOf<List<Problem>>(emptyList())
        private set

    /** The file the deck is saved to; null before it is opened. */
    var fileUri by mutableStateOf<Uri?>(null)
        private set

    /** The name offered for Save As; an old presentation is offered under a new extension. */
    val saveName: String
        get() = if (converted) "${fileName.substringBeforeLast('.')}.$newExtension" else fileName

    /** The extension a converted deck is saved with: `pptm` where it holds macros, which `pptx` cannot. */
    private var newExtension = PPTX_EXTENSION

    /** Whether the deck is saved protected with a password. */
    var protected by mutableStateOf(false)
        private set

    /** What was chosen to export, waiting for the place to put it. */
    var pendingExport: ExportChoice? = null

    var replaceQuestion by mutableStateOf<ReplaceQuestion?>(null)
        private set

    /** Whether an export is being written, which [cancelExport] stops. */
    var exporting by mutableStateOf(false)
        private set
    private var exportJob = 0L

    /** Set by [cancelExport], which may come between two pictures, when the engine has no job to stop. */
    @Volatile
    private var exportCancelled = false

    /** Writes the pending PDF, or the pending single picture, to [target]. */
    fun export(target: Uri) {
        val choice = pendingExport ?: return
        pendingExport = null
        if (target == uri) {
            message = uiText(R.string.slides_export_over_deck)
            return
        }
        val app = getApplication<Application>()
        runExport { open, copy, job ->
            val to = ContentDocumentTarget.forUri(app, target)
            when (choice) {
                is ExportChoice.Pdf -> deliver(copy, "pdf", to) { open.exportPdf(it.path, choice.options, job) }
                is ExportChoice.Pictures -> deliver(copy, choice.kind.extension, to) {
                    open.exportPicture(choice.slides.single(), it.path, choice.width, job)
                }
            }
        }
    }

    /** Writes the pending pictures into [folder], asking first where that would write over files. */
    fun exportInto(folder: ExportFolder) {
        val choice = pendingExport as? ExportChoice.Pictures ?: return
        pendingExport = null
        if (choice.slides.isEmpty()) {
            message = uiText(R.string.slides_export_nothing)
            return
        }
        val digits = slides.size.toString().length
        val base = fileName.substringBeforeLast('.')
        val names = choice.slides.map { id ->
            val number = (slides.indexOfFirst { it.id == id } + 1).toString().padStart(digits, '0')
            id to "$base-$number.${choice.kind.extension}"
        }
        viewModelScope.launch {
            val there = withContext(io) { runCatching { folder.existing() } }.getOrElse {
                message = it.uiReason(uiText(R.string.slides_export_failed))
                return@launch
            }
            val write = {
                runExport { open, copy, job ->
                    names.forEach { (slide, name) ->
                        if (exportCancelled) throw SlidesException(EngineNames.CANCELLED, "")
                        val to = there[name.lowercase()] ?: folder.create(name, choice.kind.mimeType)
                        deliver(copy, choice.kind.extension, to) { open.exportPicture(slide, it.path, choice.width, job) }
                    }
                }
            }
            val over = names.count { it.second.lowercase() in there }
            if (over == 0) {
                write()
            } else {
                replaceQuestion = ReplaceQuestion(over) { replace ->
                    replaceQuestion = null
                    if (replace) write()
                }
            }
        }
    }

    /** Has [write] make a file of the engine's in the working copy, and copies it to [to]. */
    private fun deliver(copy: WorkingCopy, extension: String, to: DocumentTarget, write: (File) -> Unit) {
        val file = File(copy.folder, "export.$extension")
        try {
            write(file)
            copy.writeCopy(file, to)
        } finally {
            file.delete()
        }
    }

    /** Runs [work] on the open deck as one export, keeping the deck open until it ends. */
    private fun runExport(work: (SlidesDeck, WorkingCopy, job: Long) -> Unit) {
        val open = deck ?: return
        val copy = session ?: return
        if (exporting || macros.running != null) return
        endControlTyping()
        if (!perform { finishComposing() } && editor != null) return
        val job = nextJob++
        exportJob = job
        exportCancelled = false
        exporting = true
        message = null
        saving++
        viewModelScope.launch {
            val result = try {
                withContext(NonCancellable + io) { runCatching { work(open, copy, job) } }
            } finally {
                saving--
                if (cleared && saving == 0) close(open, session)
            }
            exporting = false
            result.onSuccess { message = uiText(R.string.slides_exported) }.onFailure {
                message = when ((it as? SlidesException)?.kind) {
                    EngineNames.CANCELLED -> null
                    EngineNames.NOTHING_TO_EXPORT -> uiText(R.string.slides_export_nothing)
                    else -> it.uiReason(uiText(R.string.slides_export_failed))
                }
            }
        }
    }

    fun cancelExport() {
        exportCancelled = true
        deck?.cancel(exportJob)
    }

    /** A copy of the deck for one print job laid out as [options] say, or null when no deck is open. */
    fun printCopy(options: PdfOptions): PrintCopy? {
        val open = deck ?: return null
        val copy = session ?: return null
        if (macros.running != null) return null
        endControlTyping()
        perform { finishComposing() }
        val job = nextJob++
        return PrintCopy(copy.folder, job) { open.exportPdf(it.path, options, job) }
    }

    /** The deck as the print dialog asks for it, laid out as [options] say on the paper picked there. */
    fun printAdapter(name: String, options: PdfOptions): SlidePrintAdapter = SlidePrintAdapter(
        name,
        { paper -> printCopy(options.copy(paper = paper)) },
        { job -> deck?.cancel(job) },
        viewModelScope,
        io,
    )

    /** Sets the password the deck is saved with from the next save on, or removes it. */
    fun setPassword(password: String?) {
        val open = deck ?: return
        if (readOnly || macros.running != null) return
        try {
            val now = open.setPassword(password)
            protected = now.protected
            dirty = now.modified || restored || session?.unwritten == true
            if (dirty) keepSoon() else keepNow()
        } catch (e: SlidesException) {
            report(e)
        }
    }

    override var editor by mutableStateOf<SlideTextEditor?>(null)
        private set

    /** The text box control being typed into, over the slide. */
    var controlTyping by mutableStateOf<ControlTyping?>(null)
        private set
    var overlay by mutableStateOf(TextOverlay())
        private set

    /** The objects selected on the shown slide. */
    val objects = SlideObjects(object : ObjectHost {
        override val openDeck: SlidesDeck? get() = deck
        override val shownSlide: Int? get() = slideId
        override val shownLayers: List<LayerInfo> get() = content?.takeIf { contentSlide == slideId }?.layers.orEmpty()
        override val slideWidth: Float get() = opened?.width ?: 0f
        override val slideHeight: Float get() = opened?.height ?: 0f
        override fun change(edits: List<SlideEdit>, name: String?) = this@SlidesEditorViewModel.change(edits, name)
        override fun report(e: SlidesException) = this@SlidesEditorViewModel.report(e)
    })

    /** The comments of the shown slide and the one being written. */
    val review = SlideReview(
        KernSettings.create(app),
        { deck },
        { slideId },
        { edits -> change(edits) != null },
        ::report,
    )

    /** The SmartArt selected on the shown slide, and the gallery. */
    val diagrams = SlideDiagrams(
        { deck },
        { slideId },
        { objects.selected.singleOrNull() },
        { edits -> change(edits)?.also { objects.refresh() } != null },
        ::report,
    )

    /** The chart selected on the shown slide and its data. */
    val charts = SlideCharts(
        { deck },
        { slideId },
        { objects.selected.singleOrNull() },
        { edits -> change(edits)?.also { objects.refresh() } != null },
        ::report,
    )

    /** The 3-D models of the slide, turned by dragging or to a view. */
    val models = SlideModels(
        object : ModelHost {
            override val openDeck: SlidesDeck? get() = deck
            override val shownSlide: Int? get() = slideId
            override fun layer(shape: Int) = objects.layer(shape)
            override suspend fun paint(slide: Int, layer: LayerInfo, look: ModelLook): LayerPicture? {
                val paint = painter ?: return null
                val job = nextJob++
                return withContext(painting) { paint.model(slide, layer, look, job) }
            }
            override fun apply(op: ObjectOp) = objects.apply(op) != null
            override fun report(e: SlidesException) = this@SlidesEditorViewModel.report(e)
        },
        viewModelScope,
    )

    /** The equation being written in the text. */
    val equations = SlideEquations(
        object : EquationHost {
            override fun typingTarget() = editor?.target
            override fun caret() = editor?.state?.let { it.position(it.start) }
            override fun startTextBox() = addTextBox()
            override fun endTextBox() = endEditing()
            override fun equationsIn(target: Target) = try {
                deck?.equations(target).orEmpty()
            } catch (e: SlidesException) {
                report(e)
                emptyList()
            }
            override fun put(edit: SlideEdit) = refusal(listOf(edit))
            override fun takeBack() = undo()
        },
    )

    /** Drawing on the slide with a pen, a finger or a mouse. */
    val ink = SlideInk { op -> objects.apply(op) }

    fun startDrawing() {
        endEditing()
        objects.clear()
        ink.start()
    }

    /** Find and replace over every slide. */
    val finder = SlideFind(
        viewModelScope,
        io,
        { deck },
        { slides.map { it.id } },
        { readOnly },
        { edits, name -> change(edits, name) },
        ::report,
    )

    /** Spelling of the shown slide: what was ignored and which word is picked. */
    val spell = SpellSession(spelling, viewModelScope) { null }

    /** The marked words of the shown slide, each with the boxes it is drawn in. */
    var misspelt by mutableStateOf<List<Pair<SlideWord, List<Quad>>>>(emptyList())
        private set

    /** Checks the shown slide after each change to it, and picks the word the caret stands in. */
    private fun watchSpelling() {
        viewModelScope.launch {
            snapshotFlow { Triple(content, spell.spelling.revision, spell.ignored) }.collectLatest { (_, _, ignored) ->
                delay(SpellSession.PAUSE_MS)
                val open = deck
                val slide = slideId
                misspelt = if (open == null || slide == null) {
                    emptyList()
                } else {
                    withContext(io) {
                        try {
                            if (!spell.spelling.prepare()) {
                                emptyList()
                            } else {
                                open.spelling(slide, spell.spelling.language)
                                    .filter { it.word !in ignored }
                                    .map { it to open.selection(it.target, it.from, it.to) }
                            }
                        } catch (e: SlidesException) {
                            // Nothing is underlined rather than the slide failing; the log names why.
                            Log.w(SPELL_TAG, "not checked: ${e.message}")
                            emptyList()
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            snapshotFlow { editor?.let { it to it.state } to misspelt }.collect { (typing, marked) ->
                if (typing == null) {
                    spell.dismiss()
                    return@collect
                }
                val (open, state) = typing
                val words = marked.filter { it.first.target == open.target }.map { (word, _) ->
                    Misspelt(state.offset(word.from), state.offset(word.to), word.word)
                }
                spell.caretIn(words.filter { it.standsIn(state.text) }, state.start, state.end)
            }
        }
    }

    /** Puts [with] where the marked word stands in the text being typed. */
    fun replaceWord(word: Misspelt, with: String) {
        val typing = editor ?: return
        if (!word.standsIn(typing.state.text)) return
        perform {
            setSelection(word.from, word.to)
            commitText(with, 1)
        }
    }

    /** The match find is on, drawn on the shown slide. */
    var found by mutableStateOf<FoundText?>(null)
        private set

    /** The slide show of this deck. */
    val show = SlideShow(viewModelScope, { deck }, painting, SystemClock::uptimeMillis, report = ::report)

    /** The deck's macros, and the one running. */
    val macros = SlideMacros(viewModelScope, Dispatchers.IO, object : MacroHost {
        override val openDeck: SlidesDeck? get() = deck
        override val shownSlide: Int? get() = slideId
        override fun runStarting() {
            endEditing()
            ink.stop()
            keeping?.cancel()
            saving++
        }

        override fun keepBeforeRun() = keep()

        override fun changed(changes: Changes) {
            models.forget()
            onChanges(changes)
            readContent()
            objects.refresh()
            updateOverlay()
            show.redraw((changes.redrawn + changes.layers.map { it.slide }).toSet())
        }

        override fun showMoved(standing: ShowStanding) = show.follow(standing)

        override fun runEnded() {
            saving--
            if (!cleared) keepSoon() else if (saving == 0) deck?.let { close(it, session) }
        }
    }).also { macros ->
        show.macroAsked = macros::ask
        show.held = { macros.busy }
        show.typable = { !readOnly }
        show.typed = { typing ->
            putControlText(typing)?.let { show.redraw((it.redrawn + it.layers.map { layer -> layer.slide }).toSet()) }
        }
    }

    /** Starts the show at the slide [from], or at the first, or plays the custom show [custom]. */
    fun startShow(from: Int?, custom: Int? = null, presenter: Boolean = false, rehearse: Boolean = false) {
        if (masterPage != null) closeMaster()
        ink.stop()
        endEditing()
        objects.clear()
        show.start(from, custom, presenter, rehearse)
    }

    /** Puts a rehearsal's times on its slides, so each moves on after its own. */
    fun keepTimings(timings: List<Pair<Int, Double>>) {
        if (timings.isNotEmpty()) change(listOf(SlideEdit.Rehearsed(timings)))
    }

    fun customShow(op: CustomShowOp) {
        change(listOf(SlideEdit.CustomShows(op)))
    }

    fun effects(slide: Int): List<SlideEffect> = asked(emptyList()) { it.effects(slide) }

    fun transition(slide: Int): SlideTransition? = asked(null) { it.transition(slide) }

    fun shapeNames(slide: Int): Map<Int, String> = asked(emptyMap()) { open -> open.objects(slide).associate { it.shape to it.name } }

    /** Changes the animations or transition of [slide], as one step of undo. */
    fun changeTiming(slide: Int, op: TimingOp) {
        change(listOf(SlideEdit.Timing(slide, op)))
    }

    /** What the engine answers, or [otherwise] with the reason said when it cannot. */
    private fun <T> asked(otherwise: T, ask: (SlidesDeck) -> T): T = try {
        deck?.let(ask) ?: otherwise
    } catch (e: SlidesException) {
        report(e)
        otherwise
    }

    /** Puts the pen marks of a show on their slides as ink, in one step of undo. */
    fun keepShowInk(strokes: List<ShowStroke>) {
        val edits = strokes.filter { it.points.size > 1 }.map { stroke ->
            val points = stroke.points.map { (x, y) -> InkPoint(x, y) }
            SlideEdit.Objects(stroke.slide, ObjectOp.AddStroke(points, SHOW_INK_COLOUR, SHOW_PEN_WIDTH, highlighter = false))
        }
        if (edits.isNotEmpty()) change(edits)
    }

    private val memory = SlideMemory.of(app)
    val pictures = SlidePictures(memory.pictures)

    private var uri: Uri? = null
    private var session: WorkingCopy? = null
    private var deck: SlidesDeck? = null
    private var waitingForPassword: WorkingCopy? = null
    private var painter: SlidePainter? = null
    private var started = false

    private var looking: Looking? = null
    private var paintingWanted = false
    private var paintingJob: Job? = null
    private var nextJob = 1L

    /** The job of the object being painted, to be cancelled when another slide is shown. */
    private var painted: Long? = null

    private var saving = 0
    private var cleared = false

    private val recovery = SlideRecovery(app)

    /** Keeps the copy of unsaved changes and its removal in the order they are asked for. */
    private val keepLock = Mutex()
    private var keeping: Job? = null

    /** The changes on screen came from a recovery copy, so they are unsaved until written. */
    private var restored = false

    /** What a save of restored changes has to ask about, which the engine no longer knows. */
    private var restoredAsks = emptyList<String>()

    private var discarded = false

    /** Set while the document has changes kept from before, until the user says what to do with them. */
    var recoveryOffer by mutableStateOf<((restore: Boolean) -> Unit)?>(null)
        private set

    /** Where the reader is in the document. */
    val places = PlaceKeeper(app, viewModelScope)

    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onLowMemory() = trimMemory(everything = true)

        @Suppress("DEPRECATION")
        override fun onTrimMemory(level: Int) =
            trimMemory(everything = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    }

    init {
        watchSpelling()
        app.registerComponentCallbacks(memoryCallbacks)
    }

    /** The master or layout shown in place of the slide, in master view. */
    var masterPage by mutableStateOf<Int?>(null)
        private set

    val slideId: Int? get() = masterPage ?: slides.getOrNull(currentSlide)?.id

    /** Masters, layouts, themes, and the header and footer. */
    val design = SlideDesign(
        { deck },
        { edits -> change(edits) != null },
        ::report,
    )

    fun openPage(page: Int) = turnTo { masterPage = page }

    fun closeMaster() {
        if (masterPage != null) turnTo { masterPage = null }
    }

    private fun turnTo(choose: () -> Unit) {
        endEditing()
        objects.clear()
        models.forget()
        cancelPainting()
        choose()
        pictures.detail.clear()
        content = null
        contentStale = true
        readContent()
    }

    /** Applies a theme picked as a file, from a copy the engine can read. */
    fun applyThemeFile(source: Uri, master: Int) {
        val folder = session?.folder ?: return
        viewModelScope.launch {
            val copy = withContext(io) { runCatching { design.themeCopy(getApplication(), source, folder) } }.getOrElse {
                message = it.uiReason(uiText(R.string.slides_theme_failed))
                return@launch
            }
            try {
                if (!cleared) change(listOf(SlideEdit.Design(DesignOp.ApplyThemeFile(master, copy.path))))
            } finally {
                copy.delete()
            }
        }
    }

    val readOnly: Boolean get() = opened?.readOnly == true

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
        fileUri = decoded
        viewModelScope.launch {
            val (name, kept) = withContext(io) {
                runCatching { DocumentIo.displayName(ctx, decoded) }.getOrDefault("") to recovery.find(decoded)
            }
            fileName = name
            if (kept == null) {
                load(decoded, null)
            } else {
                recoveryOffer = { restore ->
                    recoveryOffer = null
                    if (!restore) recovery.drop(decoded)
                    load(decoded, kept.takeIf { restore })
                }
            }
        }
    }

    private fun load(decoded: Uri, kept: RecoveredDeck?) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            // Read apart from the content, so a file that fails to open still shows its name.
            var name = fileName
            // Not cancelled part way, so a working copy made as the screen is left is still closed.
            val result = withContext(NonCancellable + io) {
                runCatching {
                    DocumentIo.tryPersist(ctx, decoded)
                    places.open(decoded)
                    name = DocumentIo.displayName(ctx, decoded)
                    val target = ContentDocumentTarget.forUri(ctx, decoded)
                    val folder = File(ctx.cacheDir, "slides")
                    if (kept == null) {
                        WorkingCopy.open(folder, target, deckFileName(name), DECK_WORDS)
                    } else {
                        WorkingCopy.restore(folder, target, kept.file, deckFileName(kept.file.name), kept.stamp, DECK_WORDS)
                    }
                }
            }
            fileName = name
            result.onSuccess { openCopy(it, kept, null) }.onFailure(::openFailed)
        }
    }

    /** Opens the deck in [copy] with the engine, asking for its password where it has one. */
    private fun openCopy(copy: WorkingCopy, kept: RecoveredDeck?, password: String?) {
        if (cleared) {
            copy.close()
            return
        }
        viewModelScope.launch {
            // Not cancelled part way, so a deck opened as the screen is left is still closed.
            val result = withContext(NonCancellable + io) {
                runCatching {
                    val open = opener.open(copy.file, password)
                    val extension = runCatching { if (open.opened.converted) extensionFor(open, copy) else PPTX_EXTENSION }
                    Triple(open, extension, runCatching { open.macros() })
                }
            }
            if (cleared) {
                result.onSuccess { close(it.first, copy) }.onFailure { copy.close() }
                return@launch
            }
            result.onSuccess { (open, extension, deckMacros) ->
                show(copy, open, kept)
                macros.found(deckMacros.getOrElse { unreadMacros(it) })
                extension.onSuccess { newExtension = it }.onFailure { message = it.uiReason(uiText(R.string.slides_failed)) }
            }.onFailure { failure ->
                val kind = (failure as? SlidesException)?.kind
                if (kind == EngineNames.PASSWORD_NEEDED || kind == EngineNames.WRONG_PASSWORD) {
                    askPassword(copy, kept, wrong = kind == EngineNames.WRONG_PASSWORD)
                } else {
                    copy.close()
                    openFailed(failure)
                }
            }
        }
    }

    /** Macros the engine could not read: said when one is asked for, and none runs. */
    private fun unreadMacros(failure: Throwable) = DeckMacros(
        emptyList(),
        emptyList(),
        emptyList(),
        MacroFailure(FailureKind.PROJECT, null, null, null, failure.message.orEmpty()),
    )

    /** Asks the engine, by writing a `pptx` it then removes, whether the deck read from an old file holds macros. */
    private fun extensionFor(open: SlidesDeck, copy: WorkingCopy): String {
        val probe = copy.copyFile(PPTX_EXTENSION)
        return try {
            val outcome = open.save(probe.path, copy = true, replace = true, accepted = emptyList())
            if (DROPS_MACROS in outcome.asks) PPTM_EXTENSION else PPTX_EXTENSION
        } finally {
            probe.delete()
        }
    }

    private fun askPassword(copy: WorkingCopy, kept: RecoveredDeck?, wrong: Boolean) {
        waitingForPassword = copy
        passwordQuestion = PasswordQuestion(wrong) { password ->
            passwordQuestion = null
            waitingForPassword = null
            if (password == null) {
                copy.close()
                error = uiText(R.string.slides_password_needed)
                loading = false
            } else {
                openCopy(copy, kept, password)
            }
        }
    }

    private fun openFailed(failure: Throwable) {
        error = when ((failure as? SlidesException)?.kind) {
            EngineNames.UNSUPPORTED_ENCRYPTION -> uiText(R.string.slides_encryption_unsupported)
            EngineNames.ALTERED -> uiText(R.string.slides_file_altered)
            else -> failure.uiReason(uiText(R.string.open_failed_presentation))
        }
        loading = false
    }

    private fun show(copy: WorkingCopy, open: SlidesDeck, kept: RecoveredDeck?) {
        session = copy
        deck = open
        painter = SlidePainter(open)
        opened = open.opened
        protected = open.opened.protected
        converted = open.opened.converted || kept?.converted == true
        notCarried = kept?.notCarried?.ifEmpty { null } ?: open.opened.notCarried
        if (kept?.converted == true) newExtension = kept.file.extension
        backend = open.opened.backend
        slides = open.opened.slides
        sections = open.opened.sections
        currentSlide = places.index(PlaceKeeper.SLIDE, slides.size)
        if (kept != null) {
            restored = true
            restoredAsks = kept.asks
            dirty = true
        }
        loading = false
        repaint()
    }

    // What is shown

    /** The screen says what it now shows; pictures are painted to match. */
    fun look(looking: Looking) {
        if (this.looking == looking) return
        this.looking = looking
        repaint()
    }

    fun goToSlide(index: Int) {
        if (index !in slides.indices) return
        if (masterPage != null) closeMaster()
        if (index == currentSlide) return
        endEditing()
        objects.clear()
        models.forget()
        cancelPainting()
        currentSlide = index
        pictures.detail.clear()
        content = null
        contentStale = true
        repaint()
    }

    private fun cancelPainting() {
        val open = deck ?: return
        val job = painted ?: return
        try {
            open.cancel(job)
        } catch (e: SlidesException) {
            report(e)
        }
    }

    /** Paints what is missing or out of date, one object at a time, until nothing is wanted. */
    private fun repaint() {
        paintingWanted = true
        if (paintingJob?.isActive == true) return
        paintingJob = viewModelScope.launch {
            while (paintingWanted) {
                paintingWanted = false
                try {
                    paintOnce()
                } catch (e: SlidesException) {
                    when (e.kind) {
                        // The slide changed while it was being painted: read it again.
                        EngineNames.OUTDATED -> {
                            contentStale = true
                            paintingWanted = true
                        }
                        EngineNames.CANCELLED -> Unit
                        else -> report(e)
                    }
                }
            }
        }
    }

    private suspend fun paintOnce() {
        val open = deck ?: return
        val paint = painter ?: return
        val slide = slideId ?: return
        if (contentStale || contentSlide != slide) {
            contentStale = false
            val read = withContext(painting) { open.slide(slide) }
            if (slide != slideId) return
            content = read
            contentSlide = slide
            objects.refresh()
            updateOverlay()
        }
        val look = looking ?: return
        val layers = content?.let { listOfNotNull(it.background) + it.layers } ?: return
        val kept = layers.map { PictureKey(slide, it.id) }.toSet()
        pictures.whole.keys.filter { it.slide == slide && it !in kept }.forEach(pictures.whole::remove)
        for (layer in layers) {
            if (slide != slideId || contentStale) return
            val key = PictureKey(slide, layer.id)
            val scale = paintingScale(look.fit.toDouble(), layer.bounds)
            val have = pictures.whole[key]
            if (have == null || have.revision != layer.revision || have.scale != scale) {
                val (picture, drawn) = paintedLayer(paint, slide, layer, scale, null)
                backend = drawn.backend
                pictures.put(key, picture, slide)
                models.painted(slide, layer.id, picture.revision)
            }
        }
        paintDetail(paint, slide, layers, look)
    }

    /** While zoomed in, the part of each object on screen is painted again, sharp. */
    private suspend fun paintDetail(paint: SlidePainter, slide: Int, layers: List<LayerInfo>, look: Looking) {
        if (look.scale <= look.fit * DETAIL_FROM) {
            pictures.detail.clear()
            return
        }
        for (layer in layers) {
            if (slide != slideId || contentStale || looking != look) return
            val key = PictureKey(slide, layer.id)
            val area = layer.visiblePart(look.visible)
            val whole = pictures.whole[key]
            if (area == null || (whole != null && whole.scale >= look.scale)) {
                pictures.detail.remove(key)
                continue
            }
            val have = pictures.detail[key]
            val scale = paintingScale(look.scale.toDouble(), area)
            if (have == null || have.revision != layer.revision || have.scale != scale || have.area != area) {
                val (picture, drawn) = paintedLayer(paint, slide, layer, scale, area)
                backend = drawn.backend
                pictures.detail[key] = picture
            }
        }
    }

    private suspend fun paintedLayer(
        paint: SlidePainter,
        slide: Int,
        layer: LayerInfo,
        scale: Double,
        area: Box?,
    ): Pair<LayerPicture, Picture> {
        val job = nextJob++
        painted = job
        return withContext(painting) { paint.layer(slide, layer, scale, area, job) }
    }

    /** Paints [slide]'s thumbnail, once, for the list of slides. */
    fun thumbnail(slide: Int) {
        val paint = painter ?: return
        val size = opened ?: return
        if (slide in pictures.thumbnails) return
        viewModelScope.launch {
            try {
                val job = nextJob++
                val picture = withContext(painting) {
                    paint.thumbnail(slide, THUMBNAIL_WIDTH, size.height / size.width, job)
                }
                picture?.let { pictures.thumbnails[slide] = it }
            } catch (e: SlidesException) {
                if (e.kind != EngineNames.CANCELLED) report(e)
            }
        }
    }

    fun trimMemory(everything: Boolean) {
        pictures.drop(slideId ?: -1, everything)
        if (everything) repaint()
    }

    fun tryGpuAgain() {
        val open = deck ?: return
        viewModelScope.launch {
            try {
                backend = withContext(painting) { open.tryGpuAgain() }
                pictures.clear()
                repaint()
            } catch (e: SlidesException) {
                report(e)
            }
        }
    }

    /** The shown slide's objects as a screen reader hears them, read away from the screen's thread. */
    internal suspend fun spoken(shown: SlideLayers): List<SpokenObject> {
        val open = deck ?: return emptyList()
        val slide = slideId ?: return emptyList()
        return try {
            withContext(painting) { open.spokenObjects(slide, shown) }
        } catch (e: SlidesException) {
            report(e)
            emptyList()
        }
    }

    /** Reads the shown slide now, so what follows a change sees it. */
    private fun readContent() {
        val open = deck ?: return
        val slide = slideId ?: return
        content = try {
            open.slide(slide)
        } catch (e: SlidesException) {
            report(e)
            return
        }
        contentSlide = slide
        contentStale = false
        repaint()
    }

    /** Makes [edits] as one step of undo, and shows what they did; null when they were refused. */
    fun change(edits: List<SlideEdit>, name: String? = null): Changes? = change(edits, name, ::report)

    /** As [change], answering why the engine would not take [edits] instead of saying it under the top bar; null when it did. */
    private fun refusal(edits: List<SlideEdit>): String? {
        var refused: String? = null
        change(edits, null) { e -> if (e.kind == EngineNames.BAD_VALUE) refused = e.message else report(e) }
        return refused
    }

    private fun change(edits: List<SlideEdit>, name: String?, refused: (SlidesException) -> Unit): Changes? {
        val open = deck ?: return null
        if (readOnly) return null
        // What is typed into a control goes in first, as its own step.
        endControlTyping()
        val changes = try {
            editor?.finishComposing()
            open.edit(edits, name)
        } catch (e: SlidesException) {
            refused(e)
            return null
        }
        onChanges(changes)
        reloadTyping(changes)
        readContent()
        updateOverlay()
        return changes
    }

    /** The text being typed is read again after a change from outside the keyboard, or left where it is gone. */
    private fun reloadTyping(changes: Changes) {
        val typing = editor ?: return
        try {
            typing.reload(changes.caret.takeIf { changes.caretTarget == typing.target })
        } catch (e: SlidesException) {
            editor = null
        }
    }

    // Unsaved changes, kept in case the app is stopped

    private fun keepSoon() {
        keeping?.cancel()
        // A running macro's half made changes are not what to restore; the deck before it is kept already.
        if (macros.running != null) return
        keeping = viewModelScope.launch {
            delay(KEEP_AFTER_MS)
            keepNow()
        }
    }

    /** Writes the unsaved changes to their recovery copy, or removes it when there are none, without waiting. */
    fun keepNow() {
        keeping?.cancel()
        if (macros.running != null) return
        viewModelScope.launch(NonCancellable) {
            try {
                keepLock.withLock { withContext(io) { keep() } }
            } catch (e: IOException) {
                report(e)
            }
        }
    }

    @Synchronized
    private fun keep() {
        val open = deck ?: return
        val copy = session ?: return
        val from = uri ?: return
        if (readOnly || discarded) return
        if (!dirty) {
            recovery.drop(from)
            return
        }
        // An old presentation is kept as what the engine writes, and marked, so that restoring it never writes the old file.
        val extension = if (converted) newExtension else deckExtension(copy.file.extension)
        recovery.keep(from, copy.stamp, extension, converted, notCarried) { file ->
            var asks = emptyList<String>()
            var outcome = open.save(file.path, copy = true, replace = true, accepted = asks)
            if (!outcome.saved) {
                // The recovery copy is Kern's own, so it takes what a save would ask; the real save still asks.
                asks = outcome.asks
                outcome = open.save(file.path, copy = true, replace = true, accepted = asks)
            }
            if (!outcome.saved) throw UiTextIOException(uiText(R.string.slides_failed))
            (restoredAsks + asks).distinct()
        }
    }

    /** Removes the changes kept for [document] after any copy of them being written has ended. */
    private fun dropRecovery(document: Uri) {
        keeping?.cancel()
        viewModelScope.launch(NonCancellable) { keepLock.withLock { withContext(io) { recovery.drop(document) } } }
    }

    /** The user left and gave the changes up. */
    fun discardChanges() {
        discarded = true
        controlTyping = null
        keeping?.cancel()
        uri?.let(recovery::drop)
    }

    private fun report(e: IOException) {
        message = e.uiReason(uiText(R.string.slides_failed))
    }

    // Tapping and typing

    /** A tap at the slide point [x], [y]: puts the caret there, and says whether there is text to type into. */
    fun tap(x: Float, y: Float): Boolean {
        val open = deck ?: return false
        val slide = slideId ?: return false
        if (readOnly) return false
        endControlTyping()
        val layer = content?.layers?.lastOrNull { it.origin == LayerOrigin.SLIDE && it.near(x, y, TOUCH_SLACK) }
        if (layer == null) {
            endEditing()
            if (!objects.picking) objects.clear()
            return false
        }
        if (layer.kind == CONTROL_KIND) {
            // A control is not an object to select: only a text box answers a tap, by being typed into.
            endEditing()
            if (!objects.picking) typeInControl(layer.shape)
            return false
        }
        if (objects.picking || layer.kind !in TYPING_KINDS) {
            endEditing()
            objects.tap(layer.shape)
            return false
        }
        val (lx, ly) = layer.unturned(x, y)
        val hit = try {
            open.hitLayer(slide, layer.id, lx, ly)
        } catch (e: SlidesException) {
            // A shape with no text yet has no body to hit; typing gives it one.
            if (layer.kind == "shape" && e.kind == EngineNames.BAD_POSITION) {
                Hit(Target(slide, layer.shape), Position(0, 0), false)
            } else {
                endEditing()
                report(e)
                return false
            }
        }
        val typing = type(open, hit)
        objects.select(listOf(layer.shape))
        return typing
    }

    /** Types into the text of [target] from its start, such as a text box just made. */
    private fun typeInto(target: Target) {
        val open = deck ?: return
        type(open, Hit(target, Position(0, 0), false))
    }

    /** Types into the text box control [shape] of the shown slide; nothing for any other control. */
    fun typeInControl(shape: Int) {
        if (readOnly) return
        endEditing()
        val control = content?.controls?.firstOrNull { it.shape == shape && it.kind == ControlKind.TEXT_BOX } ?: return
        val slide = slideId ?: return
        objects.clear()
        controlTyping = ControlTyping(slide, control)
    }

    /** Ends typing into a control, putting what was typed into the deck as one step of undo. */
    fun endControlTyping() {
        val typing = controlTyping ?: return
        controlTyping = null
        putControlText(typing)
    }

    private fun putControlText(typing: ControlTyping): Changes? {
        if (!typing.changed) return null
        return change(listOf(SlideEdit.Objects(typing.slide, ObjectOp.SetControl(typing.control.shape, typing.stored))))
    }

    /** A new text box in the middle of the slide, ready to type into. */
    fun addTextBox() {
        val slide = slideId ?: return
        endEditing()
        val changes = objects.apply(ObjectOp.InsertTextBox(objects.newBox())) ?: return
        changes.shapes.singleOrNull()?.let { typeInto(Target(slide, it)) }
    }

    /** Puts a picture from [source] on the slide, sized to fit half of it. */
    fun insertPicture(source: Uri) {
        val open = deck ?: return
        val slide = slideId ?: return
        val folder = session?.folder ?: return
        val size = opened ?: return
        endEditing()
        viewModelScope.launch {
            val picture = withContext(io) {
                runCatching { PicturePick.prepare(getApplication(), source, folder, vectors = true) }
            }.getOrElse {
                message = it.uiReason(uiText(R.string.slides_picture_failed))
                return@launch
            }
            try {
                if (slideId != slide || cleared) return@launch
                val changes = open.insertPicture(slide, picture.file.path, picture.box(size.width, size.height))
                onChanges(changes)
                readContent()
                objects.select(changes.shapes)
            } catch (e: SlidesException) {
                report(e)
            } finally {
                picture.file.delete()
            }
        }
    }

    /** Puts the binary glTF model picked at [source] on the slide, over its middle. */
    /** Embeds the audio or video picked at [source] on the shown slide, a video with its first frame as its picture. */
    fun insertMedia(source: Uri) {
        val open = deck ?: return
        val slide = slideId ?: return
        val folder = session?.folder ?: return
        val size = opened ?: return
        endEditing()
        viewModelScope.launch {
            val (clip, poster) = withContext(io) {
                runCatching {
                    val clip = copyClip(getApplication(), source, folder)
                    clip to firstFrame(clip, folder)
                }
            }.getOrElse {
                message = it.uiReason(uiText(R.string.slides_media_failed))
                return@launch
            }
            try {
                if (slideId != slide || cleared) return@launch
                val box = objects.newBox(size.width * MODEL_SHARE, size.height * MODEL_SHARE)
                val changes = open.insertMedia(slide, clip.path, poster?.path, box)
                onChanges(changes)
                readContent()
                objects.select(changes.shapes)
            } catch (e: SlidesException) {
                report(e)
            } finally {
                clip.delete()
                poster?.delete()
            }
        }
    }

    /** The name to offer for the file [shape] embeds, or null where it cannot be read. */
    fun embeddedName(shape: Int): String? {
        val slide = slideId ?: return null
        return asked(null) { it.embeddedName(slide, shape) }
    }

    /** Copies the file [shape] embeds into the picked [target]. */
    fun saveEmbedded(shape: Int, target: Uri) {
        val open = deck ?: return
        val slide = slideId ?: return
        val folder = session?.folder ?: return
        viewModelScope.launch {
            val copy = File(folder, "embedded-${UUID.randomUUID()}")
            try {
                open.saveEmbedded(slide, shape, copy.path)
                withContext(io) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(target, "wt")
                        ?: throw IOException(DocumentIo.displayName(getApplication(), target))
                    out.use { copy.inputStream().use { input -> input.copyTo(it) } }
                }
            } catch (e: SlidesException) {
                report(e)
            } catch (e: IOException) {
                message = e.uiReason(uiText(R.string.slides_export_failed))
            } finally {
                copy.delete()
            }
        }
    }

    /** Fills [shapes], or with none the shown slide's background, with the picture picked at [source]. */
    fun pictureFill(shapes: List<Int>, source: Uri, tile: Boolean) {
        withPicture(source) { open, slide, path -> open.pictureFill(slide, shapes, path, tile) }
    }

    /** Gives the typed paragraphs a bullet drawn from the picture picked at [source]. */
    fun pictureBullet(source: Uri) {
        val (target, from, to) = typedRange() ?: return
        withPicture(source) { open, _, path -> open.pictureBullet(target, from, to, path) }
    }

    /** Copies the picture at [source] and hands its path to [use] on the shown slide. */
    private fun withPicture(source: Uri, use: (SlidesDeck, Int, String) -> Changes) {
        val open = deck ?: return
        val slide = slideId ?: return
        val folder = session?.folder ?: return
        viewModelScope.launch {
            val picture = withContext(io) {
                runCatching { PicturePick.prepare(getApplication(), source, folder).file }
            }.getOrElse {
                message = it.uiReason(uiText(R.string.slides_picture_failed))
                return@launch
            }
            try {
                if (slideId != slide || cleared) return@launch
                editor?.finishComposing()
                val changes = use(open, slide, picture.path)
                onChanges(changes)
                reloadTyping(changes)
                readContent()
            } catch (e: SlidesException) {
                report(e)
            } finally {
                picture.delete()
            }
        }
    }

    /** Shows the picture at [source] for the clip of [shape] while it does not play. */
    fun setPoster(shape: Int, source: Uri) {
        val open = deck ?: return
        val slide = slideId ?: return
        val folder = session?.folder ?: return
        viewModelScope.launch {
            val picture = withContext(io) {
                runCatching { PicturePick.prepare(getApplication(), source, folder).file }
            }.getOrElse {
                message = it.uiReason(uiText(R.string.slides_media_failed))
                return@launch
            }
            try {
                if (slideId != slide || cleared) return@launch
                onChanges(open.setPoster(slide, shape, picture.path))
                readContent()
            } catch (e: SlidesException) {
                report(e)
            } finally {
                picture.delete()
            }
        }
    }

    fun insertModel(source: Uri) {
        val open = deck ?: return
        val slide = slideId ?: return
        val folder = session?.folder ?: return
        val size = opened ?: return
        endEditing()
        viewModelScope.launch {
            val model = withContext(io) {
                runCatching { copyModel(getApplication(), source, folder) }
            }.getOrElse {
                message = it.uiReason(uiText(R.string.slides_model_failed))
                return@launch
            }
            try {
                if (slideId != slide || cleared) return@launch
                val box = objects.newBox(size.width * MODEL_SHARE, size.height * MODEL_SHARE)
                val changes = open.insertModel(slide, model.path, box)
                onChanges(changes)
                readContent()
                objects.select(changes.shapes)
            } catch (e: SlidesException) {
                report(e)
            } finally {
                model.delete()
            }
        }
    }

    /** The sound or video that is the one selected object, or null. */
    fun selectedClip(): ShowClip? {
        val shape = objects.selected.singleOrNull() ?: return null
        val slide = slideId ?: return null
        return asked(emptyList()) { it.clips(slide) }.firstOrNull { it.shape == shape }
    }

    /** Adds the file [source] to the clip of [shape] as a caption track named after the file. */
    fun addCaption(shape: Int, source: Uri) {
        val open = deck ?: return
        val slide = slideId ?: return
        val folder = session?.folder ?: return
        endEditing()
        viewModelScope.launch {
            val (file, label) = withContext(io) {
                runCatching {
                    val app = getApplication<Application>()
                    val file = File(folder, "captions.vtt")
                    val from = app.contentResolver.openInputStream(source)
                        ?: throw UiTextIOException(uiText(R.string.slides_captions_failed))
                    from.use { input -> file.outputStream().use { input.copyTo(it) } }
                    file to DocumentIo.displayName(app, source).substringBeforeLast('.')
                }
            }.getOrElse {
                message = it.uiReason(uiText(R.string.slides_captions_failed))
                return@launch
            }
            try {
                if (slideId != slide || cleared) return@launch
                onChanges(open.addCaption(slide, shape, file.path, label))
                readContent()
            } catch (e: SlidesException) {
                report(e)
            } finally {
                file.delete()
            }
        }
    }

    private fun type(open: SlidesDeck, hit: Hit): Boolean {
        val current = editor
        try {
            if (current != null && current.target == hit.target) {
                current.finishComposing()
                val offset = current.state.offset(hit.at)
                current.setSelection(offset, offset, hit.upstream)
            } else {
                current?.finishComposing()
                editor = SlideTextEditor(open, hit.target, hit.at, hit.upstream, ::onChanges)
            }
        } catch (e: SlidesException) {
            editor = null
            updateOverlay()
            // Kinds with no text of their own, such as a connector, are simply not typed into.
            if (e.kind != EngineNames.NO_TEXT) report(e)
            return false
        }
        updateOverlay()
        return true
    }

    /** A long press selects the word under it. */
    fun longPress(x: Float, y: Float): Boolean {
        if (!tap(x, y)) return false
        return perform { selectWord(state.focus) }
    }

    /** Drags one end of the selection to the slide point [x], [y]; [start] is its first end. */
    fun dragSelection(start: Boolean, x: Float, y: Float) {
        val open = deck ?: return
        val typing = editor ?: return
        val layer = editedLayer() ?: return
        val (lx, ly) = layer.unturned(x, y)
        perform {
            val hit = open.hit(typing.target, lx, ly)
            val other = if (start) state.end else state.start
            val moved = state.offset(hit.at)
            // The ends never meet while dragged, so a handle cannot vanish under the finger.
            if (moved != other) setSelection(other, moved, hit.upstream)
        }
    }

    /** The layer the text being typed stands in. */
    fun editedLayer(): LayerInfo? {
        val typing = editor ?: return null
        val layers = content?.layers ?: return null
        val id = overlay.caret?.layer ?: overlay.to?.layer
        return layers.firstOrNull { it.id == id }
            ?: layers.firstOrNull { it.origin == LayerOrigin.SLIDE && it.shape == typing.target.shape }
    }

    fun endEditing() {
        endControlTyping()
        val typing = editor ?: return
        try {
            typing.finishComposing()
        } catch (e: SlidesException) {
            report(e)
        }
        editor = null
        overlay = TextOverlay()
    }

    override fun perform(change: SlideTextEditor.() -> Unit): Boolean {
        val typing = editor ?: return false
        val done = try {
            typing.change()
            true
        } catch (e: SlidesException) {
            report(e)
            false
        }
        updateOverlay()
        return done
    }

    private fun onChanges(changes: Changes) {
        val before = slides.map { it.id }
        dirty = changes.modified || restored || session?.unwritten == true
        if (changes.comments.isNotEmpty()) review.changed()
        diagrams.changed()
        if (changes.design) {
            design.changed()
            // A master or layout that was taken away, by hand or by undo, can no longer be shown.
            val shown = masterPage
            if (shown != null && design.masters().none { m -> m.page == shown || m.layouts.any { it.page == shown } }) closeMaster()
        }
        charts.changed()
        keepSoon()
        canUndo = changes.canUndo
        canRedo = changes.canRedo
        changes.sections?.let { sections = it }
        changes.slides?.let {
            val shown = slideId
            slides = it
            // A new slide is shown, as PowerPoint shows one added or pasted.
            val added = it.indexOfFirst { slide -> slide.id !in before }
            val kept = it.indexOfFirst { slide -> slide.id == shown }
            currentSlide = when {
                added >= 0 -> added
                kept >= 0 -> kept
                else -> currentSlide.coerceIn(0, maxOf(0, it.lastIndex))
            }
            if (slideId != shown) {
                editor = null
                objects.clear()
                content = null
                contentStale = true
                pictures.detail.clear()
            }
        }
        changes.size?.let { (width, height) ->
            opened?.takeIf { it.width != width || it.height != height }?.let {
                opened = it.copy(width = width, height = height)
                pictures.clear()
            }
        }
        val touched = changes.redrawn + changes.layers.map { it.slide }
        pictures.changed(touched.toSet())
        if (slideId in touched || changes.slides != null) {
            contentStale = true
            repaint()
        }
        found = null
        finder.read()
    }

    /** Goes to the find bar's current match and marks it. */
    fun revealMatch() {
        val open = deck ?: return
        val match = finder.currentMatch
        if (match == null || !finder.find.isOpen) {
            found = null
            return
        }
        val spot = match.key
        val index = slides.indexOfFirst { it.id == spot.target.slide }
        if (index < 0) return
        endEditing()
        goToSlide(index)
        found = try {
            val from = Position(spot.paragraph, match.match.start)
            val layer = open.caret(spot.target, from, false).layer
            FoundText(spot.target.slide, layer, open.selection(spot.target, from, Position(spot.paragraph, match.match.end)))
        } catch (e: SlidesException) {
            report(e)
            null
        }
    }

    // Slides

    /** The layouts a slide of this deck can have. */
    fun layouts(): List<Layout> {
        val open = deck ?: return emptyList()
        return try {
            open.layouts()
        } catch (e: SlidesException) {
            report(e)
            emptyList()
        }
    }

    private fun slidesChange(op: SlideOp) = change(listOf(SlideEdit.Slides(op)))

    private fun idAt(index: Int) = slides.getOrNull(index)?.id

    /** A new slide with [layout] after the shown one. */
    fun addSlide(layout: String) {
        endEditing()
        slidesChange(SlideOp.Add(if (slides.isEmpty()) 0 else currentSlide + 1, layout))
    }

    fun duplicateSlide(index: Int) {
        idAt(index)?.let { slidesChange(SlideOp.Duplicate(listOf(it))) }
    }

    /** Deletes a slide; a deck keeps at least one. */
    fun deleteSlide(index: Int) {
        if (slides.size <= 1) return
        idAt(index)?.let { slidesChange(SlideOp.Delete(listOf(it))) }
    }

    fun moveSlide(from: Int, to: Int) {
        if (to !in slides.indices) return
        val id = idAt(from) ?: return
        slidesChange(SlideOp.Move(listOf(id), to))
        goToSlide(slides.indexOfFirst { it.id == id })
    }

    fun hideSlide(index: Int, hidden: Boolean) {
        idAt(index)?.let { slidesChange(SlideOp.Hide(listOf(it), hidden)) }
    }

    /** The section that starts at the slide at [index], or null. */
    fun sectionStarting(index: Int): SectionRef? = idAt(index)?.let { id -> sections.firstOrNull { it.slides.firstOrNull() == id } }

    /** Starts or renames a section at the slide at [index]; a null [name] takes the one there away. */
    fun setSection(index: Int, name: String?) {
        idAt(index)?.let { slidesChange(SlideOp.SetSection(it, name)) }
    }

    fun changeLayout(index: Int, layout: String) {
        idAt(index)?.let { slidesChange(SlideOp.ChangeLayout(listOf(it), layout)) }
    }

    fun resetSlide(index: Int) {
        idAt(index)?.let { slidesChange(SlideOp.Reset(listOf(it))) }
    }

    /** A null [fill] follows the slide's layout again. */
    fun setBackground(index: Int, fill: NewFill?) {
        idAt(index)?.let { slidesChange(SlideOp.SetBackground(listOf(it), fill)) }
    }

    fun setSlideSize(width: Float, height: Float) {
        if (opened?.width != width || opened?.height != height) slidesChange(SlideOp.SetSize(width, height, scale = true))
    }

    /** Keeps [text] as the notes of the slide [slide], where it differs. */
    fun setNotes(slide: Int, text: String) {
        if (slide == slideId && content?.notes == text) return
        slidesChange(SlideOp.SetNotes(slide, text))
    }

    fun copySlide(index: Int) {
        val open = deck ?: return
        val id = idAt(index) ?: return
        try {
            open.copySlides(listOf(id))
        } catch (e: SlidesException) {
            report(e)
        }
    }

    /** Puts the slides last copied at place [at], taking this deck's look. */
    fun pasteSlide(at: Int) {
        change(listOf(SlideEdit.PasteSlides(at, keepLook = false)))
    }

    private fun updateOverlay() {
        val open = deck
        val typing = editor
        if (open == null || typing == null) {
            overlay = TextOverlay()
            return
        }
        val state = typing.state
        fun at(offset: Int): Caret? = try {
            open.caret(typing.target, state.position(offset), state.upstream)
        } catch (e: SlidesException) {
            // A shape with no text yet has no caret until a letter is typed.
            if (e.kind != EngineNames.NO_TEXT) report(e)
            null
        }
        val from = state.position(state.start)
        val to = state.position(state.end)
        val style = try {
            open.style(typing.target, from, to)
        } catch (e: SlidesException) {
            if (e.kind != EngineNames.NO_TEXT) report(e)
            TextStyle()
        }
        val quads = if (state.collapsed) {
            emptyList()
        } else {
            try {
                open.selection(typing.target, from, to)
            } catch (e: SlidesException) {
                report(e)
                emptyList()
            }
        }
        overlay = TextOverlay(
            caret = at(state.focus),
            from = if (state.collapsed) null else at(state.start),
            to = if (state.collapsed) null else at(state.end),
            quads = quads,
            style = style.asAsked(typing.pending),
        )
    }

    private fun TextStyle.asAsked(pending: RunChange?): TextStyle {
        if (pending == null) return this
        fun toggle(asked: Boolean?, now: Toggle) = asked?.let { if (it) Toggle.ON else Toggle.OFF } ?: now
        return copy(
            bold = toggle(pending.bold, bold),
            italic = toggle(pending.italic, italic),
            underline = toggle(pending.underline, underline),
            size = pending.size ?: size,
        )
    }

    // Toolbar

    fun toggleBold() = style(RunChange(bold = overlay.style.bold != Toggle.ON))

    fun toggleItalic() = style(RunChange(italic = overlay.style.italic != Toggle.ON))

    fun toggleUnderline() = style(RunChange(underline = overlay.style.underline != Toggle.ON))

    fun style(change: RunChange) {
        perform { style(change) }
    }

    fun align(align: Align) {
        perform { align(align) }
    }

    fun undo() = history { undo() }

    fun redo() = history { redo() }

    private fun history(step: SlidesDeck.() -> Changes) {
        endControlTyping()
        models.forget()
        val open = deck ?: return
        try {
            editor?.finishComposing()
            val changes = open.step()
            onChanges(changes)
            follow(open, changes)
            readContent()
            objects.refresh()
        } catch (e: SlidesException) {
            editor = null
            report(e)
        }
        updateOverlay()
    }

    /** Goes to the text an undo or redo changed, as PowerPoint does. */
    private fun follow(open: SlidesDeck, changes: Changes) {
        val target = changes.caretTarget
        val typing = editor
        if (typing != null && (target == null || target == typing.target)) {
            typing.reload(changes.caret)
            return
        }
        if (target == null || typing == null) return
        val index = slides.indexOfFirst { it.id == target.slide }
        if (index < 0) return
        goToSlide(index)
        editor = SlideTextEditor(open, target, changes.caret ?: Position(0, 0), false, ::onChanges)
    }

    /** Keeps the look of the selected text, to give to other text. */
    fun copyStyle() {
        val open = deck ?: return
        val typing = editor ?: return
        val state = typing.state
        try {
            open.copyStyle(typing.target, state.position(state.start), state.position(state.end))
        } catch (e: SlidesException) {
            report(e)
        }
    }

    // Keys and the clipboard

    /** A dead key waiting for the letter it goes on. */
    private var accent = 0

    override fun key(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (macros.running != null) return true
        if (editor == null) {
            if (event.isCtrlPressed && event.keyCode in setOf(KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_Y)) return shortcut(event)
            if (objectKey(event)) return true
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && masterPage != null) {
                closeMaster()
                return true
            }
            return when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_PAGE_UP -> {
                    goToSlide(currentSlide - 1)
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_DOWN -> {
                    goToSlide(currentSlide + 1)
                    true
                }
                else -> false
            }
        }
        return if (event.isCtrlPressed) shortcut(event) else typingKey(event)
    }

    /** Keys on selected objects, as PowerPoint takes them: nudge, delete, copy, paste, duplicate. */
    private fun objectKey(event: KeyEvent): Boolean {
        val selected = objects.selected
        if (event.isCtrlPressed) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_C -> return objects.copy()
                KeyEvent.KEYCODE_X -> {
                    if (!objects.copy()) return false
                    objects.delete()
                }
                KeyEvent.KEYCODE_V -> objects.paste()
                KeyEvent.KEYCODE_D -> objects.duplicate()
                else -> return false
            }
            return true
        }
        if (selected.isEmpty()) return false
        fun nudge(dx: Float, dy: Float) = objects.apply(ObjectOp.Move(selected, dx, dy))
        when (event.keyCode) {
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> objects.delete()
            KeyEvent.KEYCODE_DPAD_LEFT -> nudge(-NUDGE, 0f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> nudge(NUDGE, 0f)
            KeyEvent.KEYCODE_DPAD_UP -> nudge(0f, -NUDGE)
            KeyEvent.KEYCODE_DPAD_DOWN -> nudge(0f, NUDGE)
            KeyEvent.KEYCODE_ESCAPE -> objects.clear()
            else -> return false
        }
        return true
    }

    private fun shortcut(event: KeyEvent): Boolean {
        val shift = event.isShiftPressed
        when (event.keyCode) {
            KeyEvent.KEYCODE_A -> perform { selectAll() }
            KeyEvent.KEYCODE_C -> copy()
            KeyEvent.KEYCODE_X -> cut()
            KeyEvent.KEYCODE_V -> paste()
            KeyEvent.KEYCODE_Z -> if (shift) redo() else undo()
            KeyEvent.KEYCODE_Y -> redo()
            KeyEvent.KEYCODE_B -> toggleBold()
            KeyEvent.KEYCODE_I -> toggleItalic()
            KeyEvent.KEYCODE_U -> toggleUnderline()
            KeyEvent.KEYCODE_DPAD_LEFT -> perform { move(if (rightToLeft()) Movement.WordForward else Movement.WordBack, shift) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> perform { move(if (rightToLeft()) Movement.WordBack else Movement.WordForward, shift) }
            KeyEvent.KEYCODE_DEL -> perform { backspace(word = true) }
            KeyEvent.KEYCODE_FORWARD_DEL -> perform { backspace(word = true, forward = true) }
            KeyEvent.KEYCODE_MOVE_HOME -> perform { setSelection(if (shift) state.anchor else 0, 0) }
            KeyEvent.KEYCODE_MOVE_END -> perform {
                setSelection(if (shift) state.anchor else state.text.length, state.text.length)
            }
            else -> return false
        }
        return true
    }

    private fun typingKey(event: KeyEvent): Boolean {
        val shift = event.isShiftPressed
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> perform { move(if (rightToLeft()) Movement.ClusterForward else Movement.ClusterBack, shift) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> perform { move(if (rightToLeft()) Movement.ClusterBack else Movement.ClusterForward, shift) }
            KeyEvent.KEYCODE_DPAD_UP -> perform { move(Movement.LineUp(0.0), shift) }
            KeyEvent.KEYCODE_DPAD_DOWN -> perform { move(Movement.LineDown(0.0), shift) }
            KeyEvent.KEYCODE_MOVE_HOME -> perform { move(Movement.LineStart, shift) }
            KeyEvent.KEYCODE_MOVE_END -> perform { move(Movement.LineEnd, shift) }
            KeyEvent.KEYCODE_DEL -> perform { backspace(word = false) }
            KeyEvent.KEYCODE_FORWARD_DEL -> perform { backspace(word = false, forward = true) }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                perform { commitText(if (shift) LINE_BREAK.toString() else "\n", 1) }
            KeyEvent.KEYCODE_TAB -> perform { commitText("\t", 1) }
            KeyEvent.KEYCODE_ESCAPE -> endEditing()
            else -> return character(event)
        }
        return true
    }

    private fun character(event: KeyEvent): Boolean {
        var code = event.unicodeChar
        if (code == 0) return false
        if (code and KeyCharacterMap.COMBINING_ACCENT != 0) {
            accent = code and KeyCharacterMap.COMBINING_ACCENT_MASK
            return true
        }
        val kept = accent
        accent = 0
        var typed = ""
        if (kept != 0) {
            val joined = KeyCharacterMap.getDeadChar(kept, code)
            if (joined == 0) typed = String(Character.toChars(kept)) else code = joined
        }
        typed += String(Character.toChars(code))
        perform { commitText(typed, 1) }
        return true
    }

    /** Whether the paragraph at the caret reads right to left, by its first letter that says. */
    private fun SlideTextEditor.rightToLeft(): Boolean {
        val paragraph = state.paragraphs[state.position(state.focus).paragraph]
        for (letter in paragraph) {
            when (Character.getDirectionality(letter)) {
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            }
        }
        return false
    }

    private fun clipboard() = getApplication<Application>().getSystemService(ClipboardManager::class.java)

    override fun copy() {
        val selected = editor?.state?.takeUnless { it.collapsed }?.selected ?: return
        val text = selected.replace(LINE_BREAK, '\n')
        clipboard().setPrimaryClip(ClipData.newPlainText(fileName, text))
    }

    override fun cut() {
        if (editor?.state?.collapsed != false) return
        copy()
        perform { deleteSelection() }
    }

    override fun paste() {
        val clip = clipboard().primaryClip?.takeIf { it.itemCount > 0 } ?: return
        val text = clip.getItemAt(0).coerceToText(getApplication())?.toString().orEmpty()
        if (text.isEmpty()) return
        perform { commitText(text, 1) }
    }

    // Saving

    fun save(onResult: (Boolean, UiText?) -> Unit) {
        val open = deck
        val copy = session
        if (open == null || copy == null) {
            onResult(false, uiText(R.string.save_nothing))
            return
        }
        if (macros.running != null) {
            onResult(false, uiText(R.string.slides_macro_busy))
            return
        }
        if (converted) {
            // The old file is never written: the screen offers Save As for it.
            onResult(false, uiText(R.string.slides_old_kept))
            return
        }
        endControlTyping()
        if (!perform { finishComposing() } && editor != null) {
            onResult(false, message)
            return
        }
        if (restoredAsks.isNotEmpty()) {
            saveQuestion = SaveQuestion(restoredAsks) { agreed ->
                saveQuestion = null
                if (agreed) {
                    restoredAsks = emptyList()
                    save(onResult)
                } else {
                    onResult(false, null)
                }
            }
            return
        }
        write(open, null, emptyList(), onResult) {
            copy.writeBack()
        }
    }

    /** Save As: a copy at [target], or, for an old presentation, the new file it is saved to from now on. */
    fun exportTo(target: Uri, onResult: (Boolean, UiText?) -> Unit) {
        // Saving as the file that is open is saving, with its check for changes by others.
        if (target == uri) {
            save(onResult)
            return
        }
        val open = deck
        val copy = session
        if (open == null || copy == null) {
            onResult(false, uiText(R.string.save_nothing))
            return
        }
        if (macros.running != null) {
            onResult(false, uiText(R.string.slides_macro_busy))
            return
        }
        perform { finishComposing() }
        if (converted) {
            saveAsNew(open, copy, target, onResult)
            return
        }
        val file = copy.copyFile(deckExtension(copy.file.extension))
        write(open, file, emptyList(), onResult) {
            copy.writeCopy(file, ContentDocumentTarget.forUri(getApplication(), target))
        }
    }

    /**
     * Writes a converted deck to [target] and stays with it: from then on it is an ordinary deck saved there. A target
     * that holds what the old file held is that file under another name, and is refused.
     */
    private fun saveAsNew(open: SlidesDeck, copy: WorkingCopy, target: Uri, onResult: (Boolean, UiText?) -> Unit) {
        val app = getApplication<Application>()
        val from = uri ?: return
        val file = copy.copyFile(newExtension)
        // Never the working copy of the old file, which the engine refuses to write whatever it is called.
        val own = File(copy.folder, "new.$newExtension")
        var name = fileName
        val adopted = { ok: Boolean, reason: UiText? ->
            if (ok) {
                dropRecovery(from)
                uri = target
                fileUri = target
                fileName = name
                converted = false
                dirty = false
                restored = false
                restoredAsks = emptyList()
                places.note(PlaceKeeper.SLIDE to currentSlide)
            }
            onResult(ok, reason)
        }
        write(open, file, emptyList(), adopted) { accepted ->
            val document = ContentDocumentTarget.forUri(app, target)
            if (FileStamp.of(document.openRead()) == copy.stamp) throw UiTextIOException(uiText(R.string.slides_old_kept))
            copy.writeCopy(file, document)
            if (!open.save(own.path, copy = false, replace = true, accepted = accepted).saved) {
                throw UiTextIOException(uiText(R.string.slides_failed))
            }
            copy.adopt(own, document)
            DocumentIo.tryPersist(app, target)
            places.open(target)
            name = DocumentIo.displayName(app, target)
        }
    }

    /**
     * Has the engine write the deck, to its working copy or to [to], and [deliver]s it. What the engine asks first
     * becomes a question for the user.
     */
    private fun write(
        open: SlidesDeck,
        to: File?,
        accepted: List<String>,
        onResult: (Boolean, UiText?) -> Unit,
        deliver: (accepted: List<String>) -> Unit,
    ) {
        viewModelScope.launch {
            saving++
            val result = try {
                // A save begun is finished, even when the screen is left while it runs.
                withContext(NonCancellable + io) {
                    runCatching {
                        val outcome = open.save(to?.path, copy = to != null, replace = to != null, accepted = accepted)
                        if (outcome.saved) deliver(accepted)
                        outcome
                    }
                }
            } finally {
                saving--
                if (cleared && saving == 0) close(open, session)
            }
            result.onSuccess { outcome ->
                if (!outcome.saved) {
                    saveQuestion = SaveQuestion(outcome.asks) { agreed ->
                        saveQuestion = null
                        if (agreed) write(open, to, outcome.asks, onResult, deliver) else onResult(false, null)
                    }
                    return@launch
                }
                if (to == null) {
                    dirty = false
                    restored = false
                    keepNow()
                }
                message = null
                onResult(true, null)
            }.onFailure {
                if (session?.unwritten == true) dirty = true
                onResult(false, it.uiReasonOrNull())
            }
        }
    }

    override fun onCleared() {
        getApplication<Application>().unregisterComponentCallbacks(memoryCallbacks)
        cancelPainting()
        keeping?.cancel()
        val running = macros.running != null
        macros.release()
        // The screen can also go because the system destroyed it, so what is unsaved is kept unless given up. While a
        // macro ran, what was unsaved before it is kept already.
        if (dirty && !discarded && !running) {
            try {
                keep()
            } catch (e: IOException) {
                report(e)
            }
        }
        show.release()
        cleared = true
        waitingForPassword?.close()
        val open = deck
        // A save still running closes the deck when it is done.
        if (saving == 0 && open != null) close(open, session)
        places.close()
        pictures.clear()
    }

    private fun close(open: SlidesDeck, copy: WorkingCopy?) {
        try {
            open.close()
        } catch (e: SlidesException) {
            report(e)
        }
        copy?.close()
    }
}
