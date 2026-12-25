package dev.kern.editors.pptx

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiReasonOrNull

/**
 * PowerPoint editor state.
 * Supports slide management, preset layouts, text box placement, rich-text formatting, and Undo/Redo.
 */
/** Keystrokes closer together than this are one undo step. */
private const val TypingBurstMillis = 1500L

/** A shape can be no smaller than this on either axis, in points. */
private const val MinShapeSize = 20f

/** At least this much of a moved shape stays on the slide, so it can be grabbed again. */
private const val MinShapeVisible = 24f

/** Where a decoration goes when the file declares no geometry for it, in slide points. */
private val FallbackDecorationBounds = PptDocument.ShapeBounds(80f, 80f, 400f, 240f)

private fun decorationStates(slide: PptDocument.SlideModel): List<PptEditorViewModel.DecorationState> =
    slide.decorations.map { PptEditorViewModel.DecorationState(it, it.bounds ?: FallbackDecorationBounds) }

/**
 * Where a text shape goes when the file declares no geometry for it: staggered by
 * index so several of them stay separately reachable instead of covering one another.
 */
private fun fallbackBounds(index: Int) = PptDocument.ShapeBounds(
    x = 50f,
    y = 50f + index * 60f,
    width = 300f,
    height = 50f,
)

class PptEditorViewModel(app: Application) : AndroidViewModel(app), FindTarget {

    /**
     * One text shape on a slide.
     *
     * Every field is Compose state, and that is load-bearing rather than tidiness:
     * the canvas renders each shape through a `BasicTextField`, which is a controlled
     * component. A write that Compose is never told about leaves the field rendering
     * its previous value, so the keystroke is discarded and the shape cannot be typed
     * into at all.
     */
    class ShapeState(
        textValue: TextFieldValue,
        /** Where the shape is drawn, in slide points. Never null: see [fallbackBounds]. */
        bounds: PptDocument.ShapeBounds,
        /**
         * The text as it was read from the file, or null for a shape the file does not
         * have yet. A shape whose text still equals this is left untouched on save, so
         * the parts of its markup the editor does not model (paragraph spacing,
         * bullets, language tags, effects) survive a save that never meant to change
         * them.
         */
        val savedText: AnnotatedString? = null,
        /** The geometry the file declares, or null when it declares none and [bounds] is a fallback. */
        val savedBounds: PptDocument.ShapeBounds? = null,
        /** The inherited colour for runs that name none; display only, see [PptDocument.TextShapeModel.defaultColorHex]. */
        val defaultColorHex: String? = null,
        /** Where the text sits in the box: t, ctr or b. Null means the file's default, top. */
        anchor: String? = null,
        val savedAnchor: String? = anchor,
        /** How text typed into the shape looks while the shape is empty. */
        opening: PptRichText.Opening = PptRichText.Opening(),
    ) {
        var textValue by mutableStateOf(textValue)
        var bounds by mutableStateOf(bounds)
        var anchor by mutableStateOf(anchor)
        var opening by mutableStateOf(opening)

        /** Replaces the text. What empties the shape leaves its first character's look to the next text. */
        fun replaceText(value: TextFieldValue) {
            val before = textValue.annotatedString
            if (value.text.isEmpty() && before.isNotEmpty()) {
                opening = PptRichText.Opening(
                    PptRichText.toRuns(before).first().style,
                    PptRichText.paragraphAlignments(before).first(),
                    PptRichText.paragraphDirections(before).first() ?: false,
                )
            }
            textValue = value
        }

        val textChanged: Boolean get() = textValue.annotatedString != savedText
        val boundsChanged: Boolean get() = bounds != savedBounds
        val anchorChanged: Boolean get() = anchor != savedAnchor

        fun copy(
            textValue: TextFieldValue = this.textValue,
            bounds: PptDocument.ShapeBounds = this.bounds,
        ) = ShapeState(textValue, bounds, savedText, savedBounds, defaultColorHex, anchor, savedAnchor, opening)
    }

    /**
     * A picture, drawn shape, table or placeholder on a slide. Its content is read-only;
     * its position is not, so that is the one field held as state.
     */
    class DecorationState(
        val decoration: PptDocument.SlideDecoration,
        bounds: PptDocument.ShapeBounds,
        /**
         * Where the decoration stood on load: the file's geometry, or the fallback
         * the editor drew it at when the file declares none. A decoration is written
         * back only once it moves from here, so one the user never touched keeps
         * its markup, fallback or not.
         */
        val savedBounds: PptDocument.ShapeBounds = bounds,
    ) {
        var bounds by mutableStateOf(bounds)
        val boundsChanged: Boolean get() = bounds != savedBounds
        fun copy() = DecorationState(decoration, bounds, savedBounds)
    }

    class SlideState(
        shapes: List<ShapeState> = emptyList(),
        width: Float = 960f,
        height: Float = 540f,
        /** The resolved background; null is PowerPoint's plain white. Read-only. */
        val background: PptDocument.Fill? = null,
        /** Pictures, tables, drawn shapes and placeholders, in file order. */
        val decorations: List<DecorationState> = emptyList(),
        /** The theme's text colour, for text boxes added on this slide. */
        val textColorHex: String? = null,
    ) {
        /** A snapshot list, so adding or deleting a text box recomposes the canvas. */
        val shapes: SnapshotStateList<ShapeState> =
            mutableStateListOf<ShapeState>().apply { addAll(shapes) }
        var width by mutableStateOf(width)
        var height by mutableStateOf(height)

        fun copy(
            shapes: List<ShapeState> = this.shapes,
            width: Float = this.width,
            height: Float = this.height,
            background: PptDocument.Fill? = this.background,
            decorations: List<DecorationState> = this.decorations.map { it.copy() },
            textColorHex: String? = this.textColorHex,
        ) = SlideState(shapes, width, height, background, decorations, textColorHex)
    }

    data class HistorySnapshot(
        val slides: List<SlideState>,
        val currentSlide: Int,
        val selectedShape: Int?,
        /** The slide changes made so far; a save replays them on the file, so undo takes them back too. */
        val slideOps: List<PptDocument.SlideOp>,
    )

    var fileName by mutableStateOf("")
        private set
    var loading by mutableStateOf(true)
        private set
    var dirty by mutableStateOf(false)
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    private var shownSlide by mutableIntStateOf(0)
    var currentSlide: Int
        get() = shownSlide
        private set(value) {
            shownSlide = value
            places.note(PlaceKeeper.SLIDE to value)
        }
    var selectedShapeIndex by mutableStateOf<Int?>(null)
        private set
    /** The selected decoration, exclusive with [selectedShapeIndex]. */
    var selectedDecorationIndex by mutableStateOf<Int?>(null)
        private set

    var showLayoutPicker by mutableStateOf(false)
    var showSlideActions by mutableStateOf(false)
    var actionSlideIndex by mutableIntStateOf(0)
    var showFontSizeSheet by mutableStateOf(false)
    var showColorSheet by mutableStateOf(false)
    var showAlignSheet by mutableStateOf(false)

    val slideStates = mutableStateListOf<SlideState>()
    val slideOps = mutableListOf<PptDocument.SlideOp>()

    private val undoStack = ArrayDeque<HistorySnapshot>()
    private val redoStack = ArrayDeque<HistorySnapshot>()
    private val maxHistory = 30

    /** The typing burst that the most recent undo step is absorbing, if one is open. */
    private class TypingBurst(val slide: Int, val shape: Int, val lastEditMillis: Long)
    private var typingBurst: TypingBurst? = null

    /** A formatting command issued at a caret, waiting for the text typed there. */
    private class PendingStyle(
        val slide: Int,
        val shape: Int,
        val offset: Int,
        val transform: (PptDocument.RunStyle) -> PptDocument.RunStyle,
    )
    private var pendingStyle by mutableStateOf<PendingStyle?>(null)

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    private var uri: Uri? = null
    private var originalBytes: ByteArray? = null
    private var started = false

    val slideCount: Int get() = slideStates.size

    val currentSlideState: SlideState?
        get() = slideStates.getOrNull(currentSlide)

    val currentShapes: List<ShapeState>
        get() = currentSlideState?.shapes ?: emptyList()

    val currentDecorations: List<DecorationState>
        get() = currentSlideState?.decorations ?: emptyList()

    /** The style the toolbar shows: what is at the caret, plus any command waiting there. */
    val caretStyle: PptDocument.RunStyle
        get() {
            val shapeIdx = selectedShapeIndex ?: return PptDocument.RunStyle()
            val shapeState = slideStates.getOrNull(currentSlide)?.shapes?.getOrNull(shapeIdx) ?: return PptDocument.RunStyle()
            val atCaret = if (shapeState.textValue.text.isEmpty()) shapeState.opening.style else PptRichText.styleAt(shapeState.textValue)
            val pending = pendingStyle?.takeIf {
                it.slide == currentSlide && it.shape == shapeIdx && it.offset == shapeState.textValue.selection.start
            }
            return pending?.transform?.invoke(atCaret) ?: atCaret
        }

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
                    Triple(name, bytes, PptDocument.read(bytes))
                }
            }
            result.onSuccess { (name, bytes, parsed) ->
                fileName = name
                originalBytes = bytes
                slideStates.clear()
                for (slide in parsed.slideModels) {
                    val shapes = slide.shapes.mapIndexed { index, shape ->
                        val text = PptRichText.toAnnotated(shape.runs, shape.alignments.map { PptRichText.fromOoxmlAlign(it) }, shape.rightToLeft)
                        ShapeState(
                            textValue = TextFieldValue(annotatedString = text),
                            bounds = shape.bounds ?: fallbackBounds(index),
                            savedText = text,
                            savedBounds = shape.bounds,
                            defaultColorHex = shape.defaultColorHex,
                            anchor = shape.anchor,
                            opening = PptRichText.Opening(
                                shape.runs.first().style,
                                PptRichText.fromOoxmlAlign(shape.alignments.firstOrNull()),
                                shape.rightToLeft.firstOrNull() ?: false,
                            ),
                        )
                    }
                    slideStates.add(SlideState(shapes = shapes, width = slide.width, height = slide.height, background = slide.background, decorations = decorationStates(slide), textColorHex = slide.textColorHex))
                }
                // A deck with no slides is shown as one blank slide, which a save has to create.
                if (parsed.slides.isEmpty()) slideOps.add(PptDocument.InsertSlide(0, PptDocument.PresetLayout.BLANK))
                currentSlide = places.index(PlaceKeeper.SLIDE, slideStates.size)
                selectedShapeIndex = null
                loading = false
            }.onFailure {
                fileName = name
                error = it.uiReason(uiText(R.string.open_failed_presentation))
                loading = false
            }
        }
    }

    // Find and replace

    override val find = FindState()

    /** A text shape: [shape] on slide [slide]. */
    data class ShapeSpot(val slide: Int, val shape: Int)

    /** The matches, searched off the main thread and grouped by shape for the slide. */
    internal val search = FindSearch(viewModelScope, find, groupOf = { spot: ShapeSpot -> spot }) {
        slideStates.asSequence().flatMapIndexed { s, slide ->
            slide.shapes.asSequence().mapIndexed { i, shape -> ShapeSpot(s, i) to shape.textValue.text }
        }
    }

    val matches: List<SegmentMatch<ShapeSpot>> get() = search.matches

    override val matchCount: Int get() = matches.size
    override val matchesCapped: Boolean get() = search.capped
    override val canReplace: Boolean get() = true

    val currentMatch: SegmentMatch<ShapeSpot>? get() = matches.getOrNull(find.currentIn(matches.size))

    /** Shows the slide holding the current match and selects its shape. */
    fun revealCurrentMatch() {
        val spot = currentMatch?.key ?: return
        if (spot.slide != currentSlide) goToSlide(spot.slide)
        selectShape(spot.shape)
    }

    /** Replaces the current match as one undo step, keeping the formatting of what it replaces. */
    override fun replaceCurrent() {
        val finder = find.finder ?: return
        val match = currentMatch ?: return
        val shape = slideStates.getOrNull(match.key.slide)?.shapes?.getOrNull(match.key.shape) ?: return
        finder.replaceAt(shape.textValue.annotatedString, match.match, find.replacement)
            .onSuccess {
                pushHistory()
                setShapeText(shape, it)
                find.message = null
                find.reveal()
            }
            .onFailure { find.message = FindMessages.failed(it) }
    }

    /** Replaces every match on every slide as one undo step; nothing changes if any replacement fails. */
    override fun replaceAll() {
        val finder = find.finder ?: return
        val outcome = runCatching {
            slideStates.flatMap { it.shapes }
                .filter { finder.count(it.textValue.text) > 0 }
                .map { it to finder.replaceAll(it.textValue.annotatedString, find.replacement).getOrThrow() }
        }
        val changes = outcome.getOrElse { find.message = FindMessages.failed(it); return }
        if (changes.isNotEmpty()) {
            pushHistory()
            for ((shape, result) in changes) setShapeText(shape, result.value)
        }
        find.message = FindMessages.replaced(changes.sumOf { it.second.count }, find.deletes)
    }

    private fun setShapeText(shape: ShapeState, text: AnnotatedString) {
        val caret = shape.textValue.selection.start.coerceAtMost(text.length)
        shape.replaceText(shape.textValue.copy(annotatedString = text, selection = TextRange(caret)))
        dirty = true
    }

    fun goToSlide(index: Int) {
        if (index in slideStates.indices) {
            currentSlide = index
            selectedShapeIndex = null
            selectedDecorationIndex = null
        }
    }

    fun nextSlide() = goToSlide(currentSlide + 1)
    fun previousSlide() = goToSlide(currentSlide - 1)

    fun selectShape(index: Int?) {
        selectedShapeIndex = index
        if (index != null) selectedDecorationIndex = null
    }

    fun selectDecoration(index: Int?) {
        selectedDecorationIndex = index
        if (index != null) selectedShapeIndex = null
    }

    /**
     * Applies a text field change. A change to the text itself is undoable; consecutive
     * changes to the same shape within [TypingBurstMillis] of each other share one undo
     * step, so undo takes back a burst of typing rather than one character, and a
     * caret move or selection change on its own records nothing.
     */
    fun updateShapeValue(shapeIndex: Int, value: TextFieldValue) {
        val slide = slideStates.getOrNull(currentSlide) ?: return
        val shape = slide.shapes.getOrNull(shapeIndex) ?: return
        val before = shape.textValue.annotatedString
        if (before.text != value.text) {
            val now = System.nanoTime() / 1_000_000
            val burst = typingBurst
            val continues = burst != null && burst.slide == currentSlide &&
                burst.shape == shapeIndex && now - burst.lastEditMillis <= TypingBurstMillis
            if (!continues) pushHistory()
            typingBurst = TypingBurst(currentSlide, shapeIndex, now)
            // The field reports plain text; the formatting is put back around the edit.
            // A pending command applies to what was just typed, then it is spent.
            val pending = pendingStyle?.takeIf {
                it.slide == currentSlide && it.shape == shapeIndex && it.offset == shape.textValue.selection.start
            }
            val merged = PptRichText.mergeEdit(before, value.text, shape.opening, pending?.transform)
            pendingStyle = null
            shape.replaceText(value.copy(annotatedString = merged))
            dirty = true
        } else {
            // A caret move or selection change. Moving away from where a command was
            // issued abandons it, as in any word processor.
            if (value.selection != shape.textValue.selection) pendingStyle = null
            shape.textValue = value.copy(annotatedString = before)
        }
    }

    fun addSlide(layout: PptDocument.PresetLayout) {
        pushHistory()
        // A deck has one slide size and one theme. Taking both from the neighbour keeps
        // a new slide the same shape as the rest, rather than the 16:9 default in a 4:3
        // presentation, and gives its text the deck's colour rather than the app's.
        val existing = currentSlideState
        val look = newTextLook()
        fun shape(index: Int, text: String) = newShape(text, look, index, existing?.textColorHex)
        val newShapes = layout.placeholderTexts.mapIndexed(::shape).toMutableList()
        val insertAt = currentSlide + 1
        slideStates.add(
            insertAt,
            if (existing == null) SlideState(newShapes)
            else SlideState(newShapes, existing.width, existing.height, textColorHex = existing.textColorHex),
        )
        slideOps.add(PptDocument.InsertSlide(insertAt, layout, look))
        currentSlide = insertAt
        selectedShapeIndex = if (newShapes.isNotEmpty()) 0 else null
        dirty = true
        showLayoutPicker = false
    }

    fun duplicateSlide(index: Int) {
        val slide = slideStates.getOrNull(index) ?: return
        pushHistory()
        val cloneShapes = slide.shapes.map { it.copy(textValue = it.textValue.copy()) }.toMutableList()
        val insertAt = index + 1
        slideStates.add(insertAt, SlideState(shapes = cloneShapes, width = slide.width, height = slide.height, background = slide.background, decorations = slide.decorations.map { it.copy() }, textColorHex = slide.textColorHex))
        slideOps.add(PptDocument.DuplicateSlide(index, insertAt))
        currentSlide = insertAt
        selectedShapeIndex = null
        dirty = true
        showSlideActions = false
    }

    fun deleteSlide(index: Int) {
        if (slideStates.size <= 1) return
        if (index !in slideStates.indices) return
        pushHistory()
        slideStates.removeAt(index)
        slideOps.add(PptDocument.DeleteSlide(index))
        currentSlide = currentSlide.coerceIn(0, slideStates.lastIndex)
        selectedShapeIndex = null
        dirty = true
        showSlideActions = false
    }

    fun moveSlide(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in slideStates.indices || toIndex !in slideStates.indices || fromIndex == toIndex) return
        pushHistory()
        val item = slideStates.removeAt(fromIndex)
        slideStates.add(toIndex, item)
        slideOps.add(PptDocument.MoveSlide(fromIndex, toIndex))
        currentSlide = toIndex
        selectedShapeIndex = null
        dirty = true
        showSlideActions = false
    }

    /**
     * How text in a new box sits: in a right to left deck it reads and is aligned like the last text
     * on this slide, or on the nearest slide that has some. The same look is shown and saved.
     */
    private fun newTextLook(): PptDocument.ParagraphLook {
        val nearest = slideStates.indices.sortedBy { kotlin.math.abs(it - currentSlide) }
        val text = nearest.firstNotNullOfOrNull { index ->
            slideStates[index].shapes.lastOrNull { it.textValue.text.isNotBlank() }?.textValue?.annotatedString
        } ?: return PptDocument.ParagraphLook()
        // Only an empty last paragraph states no direction.
        val last = PptRichText.paragraphDirections(text).indexOfLast { it != null }
        if (PptRichText.paragraphDirections(text).getOrNull(last) != true) return PptDocument.ParagraphLook()
        val side = PptRichText.toOoxmlAlign(PptRichText.paragraphAlignments(text)[last])?.takeIf { it == "l" || it == "r" }
        return PptDocument.ParagraphLook(side ?: "r", rightToLeft = true)
    }

    private fun newShape(text: String, look: PptDocument.ParagraphLook, index: Int, colorHex: String?): ShapeState {
        val align = PptRichText.fromOoxmlAlign(look.alignment)
        return ShapeState(
            TextFieldValue(PptRichText.toAnnotated(listOf(PptDocument.ShapeRun(text)), listOf(align), listOf(look.rightToLeft))),
            bounds = fallbackBounds(index),
            defaultColorHex = colorHex,
            opening = PptRichText.Opening(align = align, rightToLeft = look.rightToLeft),
        )
    }

    fun addTextBox() {
        val slide = slideStates.getOrNull(currentSlide) ?: return
        pushHistory()
        val look = newTextLook()
        slide.shapes.add(newShape("Text box", look, slide.shapes.size, slide.textColorHex))
        val newIdx = slide.shapes.lastIndex
        selectedShapeIndex = newIdx
        slideOps.add(PptDocument.AddTextBox(currentSlide, "Text box", look))
        dirty = true
    }

    /**
     * Records one undo step for a drag that is about to begin, so the whole gesture,
     * however many move events it delivers, comes back in a single undo.
     */
    fun beginShapeDrag(index: Int) {
        val slide = slideStates.getOrNull(currentSlide) ?: return
        if (index !in slide.shapes.indices) return
        pushHistory()
        selectShape(index)
    }

    fun beginDecorationDrag(index: Int) {
        val slide = slideStates.getOrNull(currentSlide) ?: return
        if (index !in slide.decorations.indices) return
        pushHistory()
        selectDecoration(index)
    }

    /** Moves a text shape by a delta in slide points, kept at least partly on the slide. */
    fun moveShape(index: Int, dx: Float, dy: Float) {
        val slide = slideStates.getOrNull(currentSlide) ?: return
        val shape = slide.shapes.getOrNull(index) ?: return
        shape.bounds = moved(shape.bounds, dx, dy, slide)
        dirty = true
    }

    fun moveDecoration(index: Int, dx: Float, dy: Float) {
        val slide = slideStates.getOrNull(currentSlide) ?: return
        val decoration = slide.decorations.getOrNull(index) ?: return
        decoration.bounds = moved(decoration.bounds, dx, dy, slide)
        dirty = true
    }

    /**
     * Resizes a text shape by dragging one corner; the opposite corner stays put.
     * [left] and [top] say which corner: the delta is applied to the edge on that side.
     */
    fun resizeShape(index: Int, left: Boolean, top: Boolean, dx: Float, dy: Float) {
        val slide = slideStates.getOrNull(currentSlide) ?: return
        val shape = slide.shapes.getOrNull(index) ?: return
        shape.bounds = resized(shape.bounds, left, top, dx, dy)
        dirty = true
    }

    fun resizeDecoration(index: Int, left: Boolean, top: Boolean, dx: Float, dy: Float) {
        val slide = slideStates.getOrNull(currentSlide) ?: return
        val decoration = slide.decorations.getOrNull(index) ?: return
        decoration.bounds = resized(decoration.bounds, left, top, dx, dy)
        dirty = true
    }

    private fun moved(b: PptDocument.ShapeBounds, dx: Float, dy: Float, slide: SlideState) = b.copy(
        x = (b.x + dx).coerceIn(MinShapeVisible - b.width, slide.width - MinShapeVisible),
        y = (b.y + dy).coerceIn(MinShapeVisible - b.height, slide.height - MinShapeVisible),
    )

    private fun resized(b: PptDocument.ShapeBounds, left: Boolean, top: Boolean, dx: Float, dy: Float): PptDocument.ShapeBounds {
        var x1 = b.x
        var y1 = b.y
        var x2 = b.x + b.width
        var y2 = b.y + b.height
        if (left) x1 = (x1 + dx).coerceAtMost(x2 - MinShapeSize) else x2 = (x2 + dx).coerceAtLeast(x1 + MinShapeSize)
        if (top) y1 = (y1 + dy).coerceAtMost(y2 - MinShapeSize) else y2 = (y2 + dy).coerceAtLeast(y1 + MinShapeSize)
        return PptDocument.ShapeBounds(x1, y1, x2 - x1, y2 - y1)
    }

    /** The alignment of the paragraph at the caret, for the toolbar. */
    val caretAlignment: TextAlign?
        get() {
            val shapeIdx = selectedShapeIndex ?: return null
            val shape = slideStates.getOrNull(currentSlide)?.shapes?.getOrNull(shapeIdx) ?: return null
            return if (shape.textValue.text.isEmpty()) shape.opening.align else PptRichText.alignmentAtCaret(shape.textValue)
        }

    /** The selected shape's vertical anchor (t, ctr, b), for the toolbar. */
    val caretAnchor: String?
        get() = selectedShapeIndex?.let { slideStates.getOrNull(currentSlide)?.shapes?.getOrNull(it)?.anchor }

    /** Sets where the selected shape's text sits in its box. */
    fun setAnchor(anchor: String) {
        val shapeIdx = selectedShapeIndex ?: return
        val shape = slideStates.getOrNull(currentSlide)?.shapes?.getOrNull(shapeIdx) ?: return
        if (shape.anchor == anchor) return
        pushHistory()
        shape.anchor = anchor
        dirty = true
    }

    /** Aligns the paragraphs the selection touches, or the one the caret is in. */
    fun setAlignment(align: TextAlign) {
        val shapeIdx = selectedShapeIndex ?: return
        val slide = slideStates.getOrNull(currentSlide) ?: return
        val shape = slide.shapes.getOrNull(shapeIdx) ?: return
        pushHistory()
        shape.textValue = PptRichText.alignParagraphs(shape.textValue, align)
        if (shape.textValue.text.isEmpty()) shape.opening = shape.opening.copy(align = align)
        dirty = true
    }

    fun toggleBold() = applyRunTransform { it.copy(bold = !it.bold) }
    fun toggleItalic() = applyRunTransform { it.copy(italic = !it.italic) }
    fun toggleUnderline() = applyRunTransform { it.copy(underline = !it.underline) }
    fun setFontSize(sizePt: Float) = applyRunTransform { it.copy(sizePt = sizePt) }
    fun setColor(colorHex: String) = applyRunTransform { it.copy(colorHex = colorHex) }

    /**
     * Applies a formatting command the way PowerPoint does: to the highlighted text if
     * there is any, else to the word around the caret, else (caret at a boundary or in
     * an empty shape) to whatever is typed next.
     */
    private fun applyRunTransform(transform: (PptDocument.RunStyle) -> PptDocument.RunStyle) {
        val shapeIdx = selectedShapeIndex ?: return
        val slide = slideStates.getOrNull(currentSlide) ?: return
        val shape = slide.shapes.getOrNull(shapeIdx) ?: return
        val value = shape.textValue
        val selection = value.selection
        val range = when {
            !selection.collapsed -> selection.min until selection.max
            else -> PptRichText.wordAt(value.text, selection.start)
        }
        if (range == null) {
            val previous = pendingStyle?.takeIf { it.slide == currentSlide && it.shape == shapeIdx && it.offset == selection.start }
            val combined: (PptDocument.RunStyle) -> PptDocument.RunStyle =
                if (previous != null) { style -> transform(previous.transform(style)) } else transform
            pendingStyle = PendingStyle(currentSlide, shapeIdx, selection.start, combined)
            return
        }
        pushHistory()
        shape.textValue = PptRichText.restyleRange(value, range.first, range.last + 1, transform)
        dirty = true
    }

    /**
     * Records the current state as an undo step. Every edit that is not typing goes
     * through here, and so does the first keystroke of a burst; either way an open burst
     * is over, so the next keystroke starts a fresh step.
     */
    private fun pushHistory() {
        typingBurst = null
        val snapshot = currentSnapshot()
        if (undoStack.size >= maxHistory) undoStack.removeFirst()
        undoStack.addLast(snapshot)
        redoStack.clear()
        updateHistoryFlags()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(currentSnapshot())
        val snap = undoStack.removeLast()
        restoreSnapshot(snap)
        updateHistoryFlags()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(currentSnapshot())
        val snap = redoStack.removeLast()
        restoreSnapshot(snap)
        updateHistoryFlags()
    }

    private fun currentSnapshot() = HistorySnapshot(
        slides = slideStates.map { s -> s.copy(shapes = s.shapes.map { it.copy(textValue = it.textValue.copy()) }.toMutableList()) },
        currentSlide = currentSlide,
        selectedShape = selectedShapeIndex,
        slideOps = slideOps.toList(),
    )

    private fun restoreSnapshot(snap: HistorySnapshot) {
        typingBurst = null
        slideOps.clear()
        slideOps.addAll(snap.slideOps)
        slideStates.clear()
        for (slideSnap in snap.slides) {
            slideStates.add(slideSnap.copy(shapes = slideSnap.shapes.map { it.copy(textValue = it.textValue.copy()) }.toMutableList()))
        }
        currentSlide = snap.currentSlide.coerceIn(0, slideStates.lastIndex)
        selectedShapeIndex = snap.selectedShape
        selectedDecorationIndex = null
        dirty = true
    }

    private fun updateHistoryFlags() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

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

        // Only what changed is written. Rewriting every shape would replace markup the
        // editor does not model with its own defaults, on shapes the user never touched.
        val richEdits = mutableMapOf<Pair<Int, Int>, List<PptDocument.ShapeRun>>()
        val alignEdits = mutableMapOf<Pair<Int, Int>, List<String?>>()
        val directionEdits = mutableMapOf<Pair<Int, Int>, List<Boolean?>>()
        val boundsEdits = mutableMapOf<Pair<Int, Int>, PptDocument.ShapeBounds>()
        val decorationBoundsEdits = mutableMapOf<Pair<Int, Int>, PptDocument.ShapeBounds>()
        val anchorEdits = mutableMapOf<Pair<Int, Int>, String>()
        val ops = slideOps.toList()
        for ((sIdx, slide) in slideStates.withIndex()) {
            for ((shapeIdx, shapeState) in slide.shapes.withIndex()) {
                if (shapeState.textChanged) {
                    val text = shapeState.textValue.annotatedString
                    richEdits[sIdx to shapeIdx] = PptRichText.toRuns(text)
                    alignEdits[sIdx to shapeIdx] = PptRichText.paragraphAlignments(text).map { PptRichText.toOoxmlAlign(it) }
                    directionEdits[sIdx to shapeIdx] = PptRichText.paragraphDirections(text)
                }
                if (shapeState.boundsChanged) boundsEdits[sIdx to shapeIdx] = shapeState.bounds
                if (shapeState.anchorChanged) shapeState.anchor?.let { anchorEdits[sIdx to shapeIdx] = it }
            }
            for ((decorationIdx, decoration) in slide.decorations.withIndex()) {
                if (decoration.boundsChanged) decorationBoundsEdits[sIdx to decorationIdx] = decoration.bounds
            }
        }

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val serialized = PptDocument.applyEditsAndSerialize(
                        originalBytes = bytes,
                        slideOps = ops,
                        richEdits = richEdits,
                        boundsEdits = boundsEdits,
                        alignEdits = alignEdits,
                        directionEdits = directionEdits,
                        decorationBoundsEdits = decorationBoundsEdits,
                        anchorEdits = anchorEdits,
                    )
                    DocumentIo.writeBytes(ctx, target, serialized)
                }
            }
            onResult(result.isSuccess, result.exceptionOrNull()?.uiReasonOrNull())
        }
    }
}
