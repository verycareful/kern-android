// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.TextPaint
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.OverScroller
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.fillMaxSize
import dev.kern.shared.spell.Misspelt
import dev.kern.R
import kotlin.math.abs
import dev.kern.shared.theme.CodeHue
import dev.kern.shared.theme.KernColorScheme
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.ui.FastScrollBox
import dev.kern.shared.ui.FastScrollMath
import dev.kern.shared.ui.FastScrollTarget
import dev.kern.shared.ui.FindHighlight
import dev.kern.shared.ui.cutoutSide
import androidx.compose.ui.platform.LocalDensity

/**
 * The source editor: Android's own text box, which lays out again only the paragraph
 * that changed, where a Compose text field lays out the whole file after every
 * keystroke. The text and its history stay in [TextEditorViewModel]; the box mirrors
 * them. Colours, error marks and find matches are put only on the part of the text on
 * screen and a screen either side, and moved as it scrolls.
 */
@Composable
internal fun SourceTextBox(vm: TextEditorViewModel, hue: Color) {
    val colors = KernTheme.colors
    val styles = remember(colors) { SourceStyles(colors) }
    var box by remember { mutableStateOf<SourceEditText?>(null) }
    val target = remember { EditTextScrollTarget() }
    val code = vm.codeLanguage != null
    val textScale = LocalKernSettings.current.textScale
    val cutoutPx = with(LocalDensity.current) { cutoutSide().roundToPx() }

    FastScrollBox(target, hue, Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                SourceEditText(context, vm).also {
                    box = it
                    target.view = it
                    it.onPlace = { top -> vm.places.note(PlaceKeeper.TOP to top, PlaceKeeper.CARET to vm.state.selection.end) }
                    it.onScrolled = { y -> target.scrollY = y }
                }
            },
            update = {
                it.setCode(code)
                it.setTextScale(textScale)
                it.setCutout(cutoutPx)
                it.setColours(colors, styles)
            },
            onRelease = {
                it.release()
                if (target.view === it) target.view = null
                if (box === it) box = null
            },
        )
    }

    val view = box ?: return
    // The text and the caret as the view model holds them: typing here reaches it at once,
    // and its own changes (undo, redo, the toolbar, a replacement, a new file) come back.
    LaunchedEffect(view) {
        view.mirror(vm.state.text, vm.state.selection)
        view.showTop(vm.places[PlaceKeeper.TOP])
        // Read again when it runs: by then more typing may have reached the view model.
        snapshotFlow { vm.state.text to vm.state.selection }.collect {
            view.mirror(vm.state.text, vm.state.selection)
            view.reportPlace()
        }
    }
    LaunchedEffect(view) {
        snapshotFlow { Triple(vm.sourceSpans, vm.syntaxErrors, vm.sourceMatches to vm.find.currentIn(vm.sourceMatches.size)) }
            .collect { view.restyle(force = true) }
    }
    // The marked words are drawn over the text, and the phone's own checker stays off while Kern checks.
    LaunchedEffect(view) {
        snapshotFlow { vm.spell.marks to vm.spell.spelling.working }.collect { (marks, working) ->
            view.showMisspelt(marks, ownSpelling = working, colour = colors.danger.toArgb())
        }
    }
    LaunchedEffect(view, vm.find.revision) {
        val matches = vm.sourceMatches
        val match = matches.getOrNull(vm.find.currentIn(matches.size)) ?: return@LaunchedEffect
        view.reveal(match.start)
    }
    LaunchedEffect(view, vm.jumpRevision) {
        if (vm.jumpRevision == vm.jumpShown) return@LaunchedEffect
        vm.jumpShown = vm.jumpRevision
        view.reveal(vm.jumpOffset)
    }
}

/** The editor's styles for Markdown syntax, syntax errors and find matches, from the app's colours. */
internal class SourceStyles(colors: KernColorScheme) {
    val syntax = SourceColours(colors)
    val error = SpanStyle(textDecoration = TextDecoration.Underline, background = colors.danger.copy(alpha = ERROR_MARK_ALPHA))
    val match = FindHighlight.matchStyle(colors)
    val current = FindHighlight.currentStyle(colors)
}

/**
 * The editor's colour for each kind of Markdown syntax and each class of code kernkraft finds;
 * none for a kind this version does not know, and none for the classes left plain.
 */
internal class SourceColours(colors: KernColorScheme) {
    private val code = SpanStyle(color = colors.textMid, background = colors.sunken)
    private val marker = SpanStyle(color = colors.accent, fontWeight = FontWeight.SemiBold)
    private val link = SpanStyle(color = colors.accent, textDecoration = TextDecoration.Underline)
    private val dark = colors.dark
    private fun hue(hue: CodeHue) = SpanStyle(color = hue.resolve(dark))
    private val byKind = mapOf(
        "heading" to SpanStyle(color = colors.accent, fontWeight = FontWeight.Bold),
        "strong" to SpanStyle(fontWeight = FontWeight.Bold),
        "emphasis" to SpanStyle(fontStyle = FontStyle.Italic),
        "strikethrough" to SpanStyle(textDecoration = TextDecoration.LineThrough),
        "code" to code,
        "code_block" to code,
        "front_matter" to code,
        "quote" to SpanStyle(color = colors.textMid, fontStyle = FontStyle.Italic),
        "list_marker" to marker,
        "rule" to marker,
        "link" to link,
        "image" to link,
        "url" to link,
        "math" to SpanStyle(color = colors.textMid),
        "html" to SpanStyle(color = colors.textDim),
        // Code (heading, strong, emphasis and link above serve code too).
        // Variables and punctuation keep the text colour, as most editors leave them.
        "keyword" to hue(CodeHue.KEYWORD),
        "tag" to hue(CodeHue.TAG),
        "string" to hue(CodeHue.STRING),
        "regex" to hue(CodeHue.STRING),
        "escape" to hue(CodeHue.NUMBER),
        "number" to hue(CodeHue.NUMBER),
        "constant" to hue(CodeHue.NUMBER),
        "type" to hue(CodeHue.TYPE),
        "function" to hue(CodeHue.FUNCTION),
        "property" to hue(CodeHue.PROPERTY),
        "attribute" to hue(CodeHue.PROPERTY),
        "operator" to hue(CodeHue.OPERATOR),
        // Colour only: a font style would make every repaint lay the text out again.
        "comment" to hue(CodeHue.COMMENT),
        "invalid" to SpanStyle(color = colors.danger, textDecoration = TextDecoration.Underline),
    )

    fun of(kind: String): SpanStyle? = byKind[kind]
}

/** The thickness of the line under a marked word. */
private const val MARK_WIDTH_DP = 1.5f

/** How strongly a syntax error is tinted in the editor. */
private const val ERROR_MARK_ALPHA = 0.25f

/** Where a revealed match sits in the viewport, as a fraction of its height from the top. */
private const val REVEAL_VIEWPORT_FRACTION = 0.3f

/**
 * The text a span covers, the style it takes, and its [layer]: syntax 0, error marks 1,
 * find matches 2. Where two overlap, the higher layer's colours show.
 */
internal data class StyledRange(val start: Int, val end: Int, val style: SpanStyle, val layer: Int = 0)

internal object SourceText {

    /**
     * The part that differs between [old] and [new]: it starts at `first`, and ends at
     * `second` in [old] and `third` in [new]. Null when they are the same.
     */
    fun changed(old: CharSequence, new: CharSequence): Triple<Int, Int, Int>? {
        val shorter = minOf(old.length, new.length)
        var start = 0
        while (start < shorter && old[start] == new[start]) start++
        if (start == old.length && start == new.length) return null
        var oldEnd = old.length
        var newEnd = new.length
        while (oldEnd > start && newEnd > start && old[oldEnd - 1] == new[newEnd - 1]) {
            oldEnd--
            newEnd--
        }
        return Triple(start, oldEnd, newEnd)
    }

    /**
     * The styles of [from] to [to]: Markdown syntax first, then error marks and find
     * matches over it, each cut to that part and to [length].
     */
    fun stylesIn(
        from: Int,
        to: Int,
        text: CharSequence,
        spans: List<dev.kern.markdownbridge.KernkraftMarkdown.SourceSpan>,
        errors: List<dev.kern.markdownbridge.KernkraftMarkdown.SyntaxError>,
        matches: List<dev.kern.shared.find.TextMatch>,
        current: Int,
        styles: SourceStyles,
    ): List<StyledRange> {
        val length = text.length
        val out = ArrayList<StyledRange>()
        fun add(start: Int, end: Int, style: SpanStyle?, layer: Int = 0) {
            if (style == null) return
            val s = maxOf(start, from, 0)
            val e = minOf(end, to, length)
            if (s < e) out += StyledRange(s, e, style, layer)
        }
        // Spans come in order of their start; one that ends before [from] has nothing to paint.
        for (span in spans) {
            if (span.start >= to) break
            if (span.end > from) add(span.start, span.end, styles.syntax.of(span.kind))
        }
        for (error in errors) {
            val (start, end) = errorRange(text, error.from, error.to)
            add(start, end, styles.error, layer = 1)
        }
        matches.forEachIndexed { i, match ->
            if (match.end > from && match.start < to) add(match.start, match.end, if (i == current) styles.current else styles.match, layer = 2)
        }
        return out
    }

    /**
     * The part of [text] to mark for an error at [from] to [to]. An error at the end of its line or
     * of the text (a missing closing brace, most often), or one the latest typing moved past, marks
     * the last character of its line, else the newline it stands on, else the last character.
     */
    fun errorRange(text: CharSequence, from: Int, to: Int): Pair<Int, Int> {
        val length = text.length
        val start = from.coerceIn(0, length)
        if (start < length && text[start] != '\n') return start to maxOf(to, start + 1).coerceAtMost(length)
        if (start > 0 && text[start - 1] != '\n') return start - 1 to start
        if (start < length) return start to start + 1
        return maxOf(length - 1, 0) to length
    }

    /**
     * For each layout line starting at [starts], the number of the text line of [text] it
     * belongs to, counted from 1, or 0 for the wrapped part of a longer line.
     */
    fun lineNumbers(text: CharSequence, starts: IntArray): IntArray {
        val out = IntArray(starts.size)
        var line = 0
        for (i in starts.indices) {
            val start = starts[i]
            if (i == 0 || (start > 0 && text[start - 1] == '\n')) out[i] = ++line
        }
        return out
    }

    /**
     * The span priority of [layer]: the text box applies a higher priority first, so a higher
     * layer, with a lower priority, is applied last and its colours show.
     */
    fun priorityOf(layer: Int): Int = (Spanned.SPAN_PRIORITY shr Spanned.SPAN_PRIORITY_SHIFT) - 1 - layer

    /** [style] as the platform's text styles. */
    fun platformStyles(style: SpanStyle): List<CharacterStyle> {
        val out = ArrayList<CharacterStyle>(3)
        if (style.color.isSpecified) out += ForegroundColorSpan(style.color.toArgb())
        if (style.background.isSpecified) out += BackgroundColorSpan(style.background.toArgb())
        val bold = (style.fontWeight?.weight ?: 0) >= FontWeight.SemiBold.weight
        val italic = style.fontStyle == FontStyle.Italic
        when {
            bold && italic -> out += StyleSpan(Typeface.BOLD_ITALIC)
            bold -> out += StyleSpan(Typeface.BOLD)
            italic -> out += StyleSpan(Typeface.ITALIC)
        }
        style.textDecoration?.let {
            if (it.contains(TextDecoration.Underline)) out += UnderlineSpan()
            if (it.contains(TextDecoration.LineThrough)) out += StrikethroughSpan()
        }
        return out
    }
}

/** Android's text box over the view model's text. */
@SuppressLint("ViewConstructor")
internal class SourceEditText(context: Context, private val vm: TextEditorViewModel) : EditText(context) {

    /** The view model's text this box shows; when it changes to another, the box catches up. */
    private var mirrored: CharSequence? = null
    private var applying = false
    private var styles: SourceStyles? = null
    /** The styles on the text now, by the range and style they were painted for. */
    private val painted = HashMap<StyledRange, List<CharacterStyle>>()
    private var paintedFrom = -1
    private var paintedTo = -1
    var onScrolled: (Int) -> Unit = {}

    /** Hears the offset of the first line on screen as it changes, once the box has been scrolled to its place. */
    var onPlace: (Int) -> Unit = {}

    /** An offset to scroll to, and where its line goes, as a fraction of the box's height from the top. */
    private class Goal(val offset: Int, val fraction: Float)

    /** Where the box still has to scroll to, once its text is laid out; null when it is there. */
    private var goal: Goal? = null

    /** True once the box has reached a goal. Before that its scroll says nothing about the reader. */
    private var placed = false

    /**
     * True from a repaint of the styles until the next keystroke, caret move or change
     * from the view model. A bold or italic style lays its paragraph out again, and after
     * any new layout the text box scrolls its caret back into view, which would pull the
     * text back from where the scroll bar or a fling took it.
     */
    internal var keepsScroll = false
        private set

    private var code: Boolean? = null

    /** Changes with every change of the text, so the line numbers know to count again. */
    private var textVersion = 0
    private val gutterPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val rulePaint = Paint()
    private var numberColor = 0
    private var currentNumberColor = 0

    /** For each layout line, the number of the text line it belongs to, or 0 for a wrapped part. */
    private var numbers = IntArray(0)
    private var numbersFor: Triple<Layout, Int, Int>? = null
    private var gutterDigits = 0
    private var cutout = 0
    private var textScale = 0f

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setHorizontallyScrolling(false)
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        // A text file states no direction: each paragraph goes by its first letter.
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG_LTR
        typeface = resources.getFont(R.font.ibm_plex_mono_regular)
        gutterDigits = MIN_GUTTER_DIGITS
        setTextScale(1f)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                textVersion++
                if (applying) return
                keepsScroll = false
                coast?.forceFinished(true)
                // A keystroke reaches the view model as the change it is, never as the whole text.
                vm.edit(start, start + before, s.subSequence(start, start + count).toString(), TextRange(start + count), typed = true)
                mirrored = vm.state.text
            }
            override fun afterTextChanged(s: Editable) {
                // Once this change is laid out: other text is on screen now, though no style may change.
                post { paintable()?.let { vm.onPaintedPart(it.first, it.second) } }
            }
        })
    }

    /** Shows the text, its lines and the line numbers at [scale] times their normal size. */
    fun setTextScale(scale: Float) {
        if (scale == textScale) return
        textScale = scale
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SIZE_SP * scale)
        val lineHeightPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LINE_HEIGHT_SP * scale, resources.displayMetrics)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lineHeight = lineHeightPx.toInt()
        } else {
            setLineSpacing(lineHeightPx - paint.getFontMetricsInt(null), 1f)
        }
        pad()
    }

    /**
     * A code file takes no spelling suggestions or autocorrect: they would change code, and
     * the spell checker would read every identifier again as the text changes.
     */
    fun setCode(code: Boolean) {
        if (this.code == code) return
        this.code = code
        val base = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        setRawInputType(if (code) base or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS else base)
    }

    fun setColours(colors: KernColorScheme, styles: SourceStyles) {
        numberColor = colors.textDim.toArgb()
        currentNumberColor = colors.textMid.toArgb()
        rulePaint.color = colors.borderSoft.toArgb()
        setTextColor(colors.text.toArgb())
        highlightColor = colors.accent.copy(alpha = SELECTION_ALPHA).toArgb()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) textCursorDrawable?.setTint(colors.accent.toArgb())
        if (this.styles !== styles) {
            this.styles = styles
            restyle(force = true)
        }
    }

    /** Shows [text] and [selection] from the view model, changing only the part that differs. */
    fun mirror(text: CharSequence, selection: TextRange) {
        if (text !== mirrored) {
            val editable = editableText
            applying = true
            try {
                if (mirrored == null || editable.isEmpty()) {
                    setText(text)
                } else {
                    SourceText.changed(editable, text)?.let { (start, oldEnd, newEnd) ->
                        editable.replace(start, oldEnd, text, start, newEnd)
                    }
                }
            } finally {
                applying = false
            }
            mirrored = text
            keepsScroll = false
            restyle(force = true)
        }
        val length = editableText.length
        val start = selection.start.coerceIn(0, length)
        val end = selection.end.coerceIn(0, length)
        if (selectionStart != start || selectionEnd != end) {
            applying = true
            try {
                setSelection(start, end)
            } finally {
                applying = false
            }
        }
    }

    /** [vm] once this class's fields are set; null while the text box's own constructor runs. */
    private val ready: TextEditorViewModel? = vm

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        val model = ready ?: return
        if (applying || selStart < 0) return
        keepsScroll = false
        model.select(selStart, selEnd)
        model.spell.caret(minOf(selStart, selEnd), maxOf(selStart, selEnd))
    }

    private var misspelt: List<Misspelt> = emptyList()
    private var ownSpelling = false
    private val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /** The words to underline in [colour]; [ownSpelling] says Kern checks, so the phone does not. */
    fun showMisspelt(words: List<Misspelt>, ownSpelling: Boolean, colour: Int) {
        misspelt = words
        this.ownSpelling = ownSpelling
        wordPaint.color = colour
        wordPaint.strokeWidth = resources.displayMetrics.density * MARK_WIDTH_DP
        invalidate()
    }

    /** Off while Kern checks: the keyboard still suggests, and Android's own marks are not drawn. */
    override fun isSuggestionsEnabled(): Boolean = !ownSpelling && super.isSuggestionsEnabled()

    private fun drawMisspelt(canvas: Canvas, layout: Layout) {
        if (misspelt.isEmpty()) return
        val first = layout.getLineStart(layout.getLineForVertical((scrollY - totalPaddingTop).coerceAtLeast(0)))
        val last = layout.getLineEnd(layout.getLineForVertical(scrollY + height - totalPaddingTop))
        for (word in misspelt) {
            if (word.to < first || word.from > last || !word.standsIn(text)) continue
            // A word broken over two lines is underlined on each.
            for (line in layout.getLineForOffset(word.from)..layout.getLineForOffset(word.to)) {
                val from = maxOf(word.from, layout.getLineStart(line))
                val to = minOf(word.to, layout.getLineEnd(line))
                if (from >= to) continue
                val start = layout.getPrimaryHorizontal(from)
                val end = if (to == layout.getLineEnd(line)) layout.getSecondaryHorizontal(to) else layout.getPrimaryHorizontal(to)
                val y = totalPaddingTop + layout.getLineBaseline(line) + wordPaint.strokeWidth * 2
                canvas.drawLine(totalPaddingLeft + start, y, totalPaddingLeft + end, y, wordPaint)
            }
        }
    }

    /**
     * Carries the scroll on after a flick, which Android's text box does not do itself. Null while
     * the text box's own constructor runs.
     */
    private val coast: OverScroller? = OverScroller(context)

    /** True while [computeScroll] moves the text; any other scroll ends the coasting. */
    private var coasting = false
    private var speed: VelocityTracker? = null
    private var touchedAt = 0
    private var touchedSelection = 0 to 0

    /** Whether the finger now down stopped the coasting: lifted soon and in place, it does nothing more. */
    private var stoppedCoast = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val coast = coast ?: return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stoppedCoast = !coast.isFinished
                coast.forceFinished(true)
                touchedAt = scrollY
                touchedSelection = selectionStart to selectionEnd
                speed?.recycle()
                speed = VelocityTracker.obtain()
            }
            // Only one finger flicks.
            MotionEvent.ACTION_POINTER_DOWN -> dropSpeed()
        }
        speed?.addMovement(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && stoppedCoast && scrollY == touchedAt &&
            event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()
        ) {
            dropSpeed()
            val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            return super.onTouchEvent(cancel).also { cancel.recycle() }
        }
        val handled = super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                // A finger that selected text has scrolled only to keep up with the selection.
                if (scrollY != touchedAt && touchedSelection == selectionStart to selectionEnd) startCoast(coast)
                dropSpeed()
            }
            MotionEvent.ACTION_CANCEL -> dropSpeed()
        }
        return handled
    }

    private fun startCoast(coast: OverScroller) {
        val tracker = speed ?: return
        val limits = ViewConfiguration.get(context)
        tracker.computeCurrentVelocity(MS_PER_SECOND, limits.scaledMaximumFlingVelocity.toFloat())
        val velocity = -tracker.yVelocity.toInt()
        if (abs(velocity) < limits.scaledMinimumFlingVelocity) return
        coast.fling(scrollX, scrollY, 0, velocity, scrollX, scrollX, 0, maxScrollY)
        postInvalidateOnAnimation()
    }

    private fun dropSpeed() {
        speed?.recycle()
        speed = null
    }

    override fun computeScroll() {
        super.computeScroll()
        val coast = coast ?: return
        if (!coast.computeScrollOffset()) return
        coasting = true
        // The text may have become shorter than it was when the coasting began.
        scrollTo(scrollX, coast.currY.coerceIn(0, maxScrollY))
        coasting = false
        postInvalidateOnAnimation()
    }

    override fun scrollTo(x: Int, y: Int) {
        if (!coasting) coast?.forceFinished(true)
        super.scrollTo(x, y)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onScrolled(t)
        reportPlace()
        restyle(force = false)
    }

    /** The text line numbers of the layout lines, counted again when the text or its wrapping changed. */
    private fun lineNumbers(layout: Layout): IntArray {
        val key = Triple(layout, textVersion, layout.lineCount * 31 + layout.width)
        if (key == numbersFor) return numbers
        val out = SourceText.lineNumbers(layout.text, IntArray(layout.lineCount) { layout.getLineStart(it) })
        numbers = out
        numbersFor = key
        val digits = maxOf(MIN_GUTTER_DIGITS, (out.maxOrNull() ?: 0).toString().length)
        if (digits != gutterDigits) {
            gutterDigits = digits
            // A new width moves the text, so it is set after this draw.
            post { pad() }
        }
        return out
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    private fun textGap(): Int = dp(GUTTER_TEXT_GAP_DP)

    private fun pad() {
        setPadding(gutterWidth() + textGap(), dp(TEXT_END_DP), maxOf(dp(TEXT_SIDE_DP), cutout), dp(TEXT_END_DP))
    }

    /** Keeps the line numbers and the text [px] clear of both side edges, for a camera cutout. */
    fun setCutout(px: Int) {
        if (px == cutout) return
        cutout = px
        pad()
    }

    /** The gutter from the box's left edge to the end of its numbers. */
    private fun gutterWidth(): Int {
        gutterPaint.typeface = typeface
        gutterPaint.textSize = textSize * GUTTER_TEXT_SCALE
        return maxOf(dp(GUTTER_START_DP), cutout) + kotlin.math.ceil(gutterPaint.measureText("0") * gutterDigits).toInt()
    }

    /** The number of each text line on screen in a gutter at the left, once per line when it wraps. */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val layout = layout ?: return
        drawMisspelt(canvas, layout)
        val numbers = lineNumbers(layout)
        if (gutterDigits == 0 || numbers.isEmpty()) return
        val right = gutterWidth().toFloat()
        val top = layout.getLineForVertical((scrollY - totalPaddingTop).coerceAtLeast(0))
        val bottom = layout.getLineForVertical(scrollY + height - totalPaddingTop)
        val caretLine = layout.getLineForOffset(selectionStart.coerceAtLeast(0))
        var caretNumber = 0
        for (i in caretLine downTo 0) if (numbers[i] != 0) { caretNumber = numbers[i]; break }
        for (i in top..bottom.coerceAtMost(numbers.size - 1)) {
            val number = numbers[i]
            if (number == 0) continue
            gutterPaint.color = if (number == caretNumber) currentNumberColor else numberColor
            canvas.drawText(number.toString(), right, (totalPaddingTop + layout.getLineBaseline(i)).toFloat(), gutterPaint)
        }
        val rule = right + dp(GUTTER_RULE_DP)
        canvas.drawRect(rule, scrollY.toFloat(), rule + maxOf(1, dp(0.5f)), (scrollY + height).toFloat(), rulePaint)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) restyle(force = true)
        scrollToGoal()
    }

    /** Pasted text comes in plain, so no style of another app's lands in the file's text. */
    override fun onTextContextMenuItem(id: Int): Boolean =
        super.onTextContextMenuItem(if (id == android.R.id.paste) android.R.id.pasteAsPlainText else id)

    /**
     * Puts the colours, error marks and matches on the text on screen and a screen
     * either side. Scrolling repaints only once it leaves the painted part.
     */
    fun restyle(force: Boolean) {
        keepsScroll = true
        val styles = styles ?: return
        val layout = layout ?: return
        val (from, to) = paintable() ?: return
        val visibleFrom = layout.getLineStart(layout.getLineForVertical(scrollY))
        val visibleTo = layout.getLineEnd(layout.getLineForVertical(scrollY + height))
        if (!force && visibleFrom >= paintedFrom && visibleTo <= paintedTo) return
        val editable = editableText
        val matches = vm.sourceMatches
        val ranges = SourceText.stylesIn(
            from, to, editable,
            vm.sourceSpans,
            vm.syntaxErrors,
            matches,
            vm.find.currentIn(matches.size),
            styles,
        )
        // Only what changed is taken off or put on: each span set or removed costs the text box
        // work, and after a pause in typing nearly every colour is the one already there.
        val now = HashMap<StyledRange, List<CharacterStyle>>(painted.size)
        for ((range, spans) in painted) {
            val first = spans.first()
            val at = range.copy(start = editable.getSpanStart(first), end = editable.getSpanEnd(first))
            if (at.start < 0 || now.containsKey(at)) spans.forEach(editable::removeSpan) else now[at] = spans
        }
        val wanted = ranges.toHashSet()
        for ((range, spans) in now) if (range !in wanted) spans.forEach(editable::removeSpan)
        now.keys.retainAll(wanted)
        for (range in ranges) {
            if (range in now) continue
            val spans = SourceText.platformStyles(range.style)
            if (spans.isEmpty()) continue
            val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (SourceText.priorityOf(range.layer) shl Spanned.SPAN_PRIORITY_SHIFT)
            for (style in spans) editable.setSpan(style, range.start, range.end, flags)
            now[range] = spans
        }
        painted.clear()
        painted.putAll(now)
        paintedFrom = from
        paintedTo = to
        vm.onPaintedPart(from, to)
    }

    /** The text on screen and a screen either side, as its first and last offset; null before the first layout. */
    private fun paintable(): Pair<Int, Int>? {
        val layout = layout ?: return null
        if (height == 0) return null
        val top = (scrollY - height).coerceAtLeast(0)
        val bottom = scrollY + 2 * height
        return layout.getLineStart(layout.getLineForVertical(top)) to layout.getLineEnd(layout.getLineForVertical(bottom))
    }

    override fun bringPointIntoView(offset: Int): Boolean = !keepsScroll && super.bringPointIntoView(offset)

    override fun bringPointIntoView(offset: Int, requestRectWithoutFocus: Boolean): Boolean =
        !keepsScroll && super.bringPointIntoView(offset, requestRectWithoutFocus)

    /** Scrolls the line that holds [offset] to the top, once the text has been laid out. */
    fun showTop(offset: Int) = scrollTo(Goal(offset, 0f))

    /** Scrolls [offset] into view, once the text has been laid out. */
    fun reveal(offset: Int) = scrollTo(Goal(offset, REVEAL_VIEWPORT_FRACTION))

    private fun scrollTo(goal: Goal) {
        this.goal = goal
        scrollToGoal()
    }

    /** Scrolls to the [goal], or leaves it for the next layout, which calls this again. */
    private fun scrollToGoal() {
        val goal = goal ?: return
        val layout = layout ?: return
        if (height == 0) return
        val digits = gutterDigits
        lineNumbers(layout)
        // The numbers need a wider gutter, which wraps the text again: the layout to come counts.
        if (gutterDigits != digits) return
        this.goal = null
        placed = true
        val line = layout.getLineForOffset(goal.offset.coerceIn(0, editableText.length))
        // The first line is shown with the space above it.
        val y = if (line == 0) 0 else layout.getLineTop(line) + totalPaddingTop - (height * goal.fraction).toInt()
        scrollTo(0, y.coerceIn(0, maxScrollY))
        reportPlace()
    }

    /** Tells [onPlace] which line is at the top of the screen. */
    fun reportPlace() {
        if (!placed || goal != null) return
        val layout = layout ?: return
        onPlace(layout.getLineStart(layout.getLineForVertical((scrollY - totalPaddingTop).coerceAtLeast(0))))
    }

    /** Pixels the text can scroll: its full height less the part on screen. */
    val maxScrollY: Int get() = ((layout?.height ?: 0) + totalPaddingTop + totalPaddingBottom - height).coerceAtLeast(0)

    fun release() {
        coast?.forceFinished(true)
        dropSpeed()
        onScrolled = {}
        onPlace = {}
        goal = null
        placed = false
    }

    private companion object {
        const val MS_PER_SECOND = 1_000
        const val TEXT_SIZE_SP = 14f
        const val LINE_HEIGHT_SP = 21f
        const val SELECTION_ALPHA = 0.35f
        const val MIN_GUTTER_DIGITS = 2
        const val GUTTER_TEXT_SCALE = 0.85f
        const val GUTTER_START_DP = 8f
        const val GUTTER_RULE_DP = 6f
        const val GUTTER_TEXT_GAP_DP = 14f
        const val TEXT_SIDE_DP = 16f
        const val TEXT_END_DP = 8f
    }
}

/** The text box as a [FastScrollTarget]; [scrollY] is mirrored into state so the thumb follows. */
private class EditTextScrollTarget : FastScrollTarget {
    var view: SourceEditText? = null
    var scrollY by mutableIntStateOf(0)

    private val metrics: FastScrollMath.PixelMetrics
        get() {
            val v = view ?: return FastScrollMath.PixelMetrics(0, 0, 0)
            return FastScrollMath.PixelMetrics(scrollY, v.maxScrollY, v.height)
        }

    override val fraction get() = metrics.fraction
    override val visibleFraction get() = metrics.visibleFraction
    override val canScroll get() = metrics.canScroll

    override fun scrollToFraction(fraction: Float) {
        val v = view ?: return
        v.scrollTo(0, metrics.offsetFor(fraction))
    }
}
