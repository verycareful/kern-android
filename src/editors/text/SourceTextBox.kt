// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.text.Editable
import android.text.InputType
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
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import dev.kern.R
import dev.kern.shared.theme.KernColorScheme
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.FastScrollBox
import dev.kern.shared.ui.FastScrollMath
import dev.kern.shared.ui.FastScrollTarget
import dev.kern.shared.ui.FindHighlight

/**
 * The source editor: Android's own text box, which lays out again only the paragraph
 * that changed, where a Compose text field lays out the whole file after every
 * keystroke. The text and its history stay in [TextEditorViewModel]; the box mirrors
 * them. Colours, error marks and find matches are put only on the part of the text on
 * screen and a screen either side, and moved as it scrolls.
 */
@Composable
internal fun SourceTextBox(vm: TextEditorViewModel, hue: Color, onScroll: () -> Unit) {
    val colors = KernTheme.colors
    val currentOnScroll by rememberUpdatedState(onScroll)
    val styles = remember(colors) { SourceStyles(colors) }
    var box by remember { mutableStateOf<SourceEditText?>(null) }
    val target = remember { EditTextScrollTarget() }

    FastScrollBox(target, hue, Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                SourceEditText(context, vm).also {
                    box = it
                    target.view = it
                    it.onScrolled = { y ->
                        target.scrollY = y
                        currentOnScroll()
                    }
                }
            },
            update = { it.setColours(colors, styles) },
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
        // Read again when it runs: by then more typing may have reached the view model.
        snapshotFlow { vm.state.text to vm.state.selection }.collect { view.mirror(vm.state.text, vm.state.selection) }
    }
    LaunchedEffect(view) {
        snapshotFlow { Triple(vm.sourceSpans, vm.syntaxErrors, vm.sourceMatches to vm.find.currentIn(vm.sourceMatches.size)) }
            .collect { view.restyle(force = true) }
    }
    LaunchedEffect(view, vm.find.revision) {
        val matches = vm.sourceMatches
        val match = matches.getOrNull(vm.find.currentIn(matches.size)) ?: return@LaunchedEffect
        view.reveal(match.start)
    }
    LaunchedEffect(view, vm.jumpRevision) {
        if (vm.jumpRevision != 0) view.reveal(vm.jumpOffset)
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
    private val string = SpanStyle(color = colors.accent.copy(alpha = STRING_ALPHA))
    private val literal = SpanStyle(color = colors.textMid)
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
        "keyword" to SpanStyle(color = colors.accent),
        "tag" to SpanStyle(color = colors.accent),
        "string" to string,
        "regex" to string,
        "escape" to string,
        "number" to literal,
        "constant" to literal,
        "type" to literal,
        "attribute" to literal,
        // Colour only: a font style would make every repaint lay the text out again.
        "comment" to SpanStyle(color = colors.textDim),
        "invalid" to SpanStyle(color = colors.danger),
    )

    fun of(kind: String): SpanStyle? = byKind[kind]
}

/** How strongly a string's accent colour shows, to tell it from a keyword. */
private const val STRING_ALPHA = 0.7f

/** How strongly a syntax error is tinted in the editor. */
private const val ERROR_MARK_ALPHA = 0.25f

/** Where a revealed match sits in the viewport, as a fraction of its height from the top. */
private const val REVEAL_VIEWPORT_FRACTION = 0.3f

/** The text a span covers, and the style it takes. */
internal data class StyledRange(val start: Int, val end: Int, val style: SpanStyle)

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
        fun add(start: Int, end: Int, style: SpanStyle?) {
            if (style == null) return
            val s = maxOf(start, from, 0)
            val e = minOf(end, to, length)
            if (s < e) out += StyledRange(s, e, style)
        }
        // Spans come in order of their start; one that ends before [from] has nothing to paint.
        for (span in spans) {
            if (span.start >= to) break
            if (span.end > from) add(span.start, span.end, styles.syntax.of(span.kind))
        }
        for (error in errors) {
            val (start, end) = errorRange(text, error.from, error.to)
            add(start, end, styles.error)
        }
        matches.forEachIndexed { i, match ->
            if (match.end > from && match.start < to) add(match.start, match.end, if (i == current) styles.current else styles.match)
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
    private val painted = ArrayList<CharacterStyle>()
    private var paintedFrom = -1
    private var paintedTo = -1
    var onScrolled: (Int) -> Unit = {}

    /**
     * True from a repaint of the styles until the next keystroke, caret move or change
     * from the view model. A bold or italic style lays its paragraph out again, and after
     * any new layout the text box scrolls its caret back into view, which would pull the
     * text back from where the scroll bar or a fling took it.
     */
    internal var keepsScroll = false
        private set

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        val dp = resources.displayMetrics.density
        setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt())
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setHorizontallyScrolling(false)
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        // A text file states no direction: each paragraph goes by its first letter.
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG_LTR
        typeface = resources.getFont(R.font.ibm_plex_mono_regular)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SIZE_SP)
        val lineHeightPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LINE_HEIGHT_SP, resources.displayMetrics)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lineHeight = lineHeightPx.toInt()
        } else {
            setLineSpacing(lineHeightPx - paint.getFontMetricsInt(null), 1f)
        }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (applying) return
                keepsScroll = false
                // A keystroke reaches the view model as the change it is, never as the whole text.
                vm.edit(start, start + before, s.subSequence(start, start + count).toString(), TextRange(start + count), typed = true)
                mirrored = vm.state.text
            }
            override fun afterTextChanged(s: Editable) = Unit
        })
    }

    fun setColours(colors: KernColorScheme, styles: SourceStyles) {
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
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onScrolled(t)
        restyle(force = false)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) restyle(force = true)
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
        if (height == 0) return
        val top = (scrollY - height).coerceAtLeast(0)
        val bottom = scrollY + 2 * height
        val from = layout.getLineStart(layout.getLineForVertical(top))
        val to = layout.getLineEnd(layout.getLineForVertical(bottom))
        val visibleFrom = layout.getLineStart(layout.getLineForVertical(scrollY))
        val visibleTo = layout.getLineEnd(layout.getLineForVertical(scrollY + height))
        if (!force && visibleFrom >= paintedFrom && visibleTo <= paintedTo) return
        val editable = editableText
        for (style in painted) editable.removeSpan(style)
        painted.clear()
        val matches = vm.sourceMatches
        val ranges = SourceText.stylesIn(
            from, to, editable,
            vm.sourceSpans,
            vm.syntaxErrors,
            matches,
            vm.find.currentIn(matches.size),
            styles,
        )
        for (range in ranges) {
            for (style in SourceText.platformStyles(range.style)) {
                editable.setSpan(style, range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                painted += style
            }
        }
        paintedFrom = from
        paintedTo = to
    }

    override fun bringPointIntoView(offset: Int): Boolean = !keepsScroll && super.bringPointIntoView(offset)

    override fun bringPointIntoView(offset: Int, requestRectWithoutFocus: Boolean): Boolean =
        !keepsScroll && super.bringPointIntoView(offset, requestRectWithoutFocus)

    /** Scrolls [offset] into view, once the text has been laid out. */
    fun reveal(offset: Int) {
        val layout = layout
        if (layout == null || height == 0) {
            post { reveal(offset) }
            return
        }
        val line = layout.getLineForOffset(offset.coerceIn(0, editableText.length))
        val y = layout.getLineTop(line) + totalPaddingTop - (height * REVEAL_VIEWPORT_FRACTION).toInt()
        scrollTo(0, y.coerceIn(0, maxScrollY))
    }

    /** Pixels the text can scroll: its full height less the part on screen. */
    val maxScrollY: Int get() = ((layout?.height ?: 0) + totalPaddingTop + totalPaddingBottom - height).coerceAtLeast(0)

    fun release() {
        onScrolled = {}
    }

    private companion object {
        const val TEXT_SIZE_SP = 14f
        const val LINE_HEIGHT_SP = 21f
        const val SELECTION_ALPHA = 0.35f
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
