// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

@file:OptIn(ExperimentalComposeUiApi::class)

package dev.kern.editors.epub

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.TextLayoutResult
import dev.kern.shared.spell.PickAtCaret
import dev.kern.shared.spell.SpellSession
import dev.kern.shared.spell.rememberMarks
import dev.kern.shared.spell.underlined
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.inputmethod.InputConnectionWrapper
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.kern.epubbridge.Block
import dev.kern.epubbridge.BlockKind
import dev.kern.epubbridge.Run
import dev.kern.shared.find.TextMatch
import dev.kern.shared.theme.KernColorScheme
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.theme.OutfitFamily
import dev.kern.shared.theme.PlexMonoFamily
import dev.kern.shared.theme.SoraFamily
import dev.kern.shared.ui.ExternalLinks
import dev.kern.shared.ui.FindHighlight
import dev.kern.shared.ui.layout.onHeldPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One row of the chapter's list: a block, or a table with the places of its blocks. */
internal sealed interface PageRow {
    val positions: IntRange

    data class Single(val position: Int) : PageRow {
        override val positions = position..position
    }

    data class Table(override val positions: IntRange) : PageRow
}

/** [blocks] as the rows of the chapter's list: blocks of one table make one row. */
internal fun unitsOf(blocks: List<Block>): List<PageRow> {
    val units = ArrayList<PageRow>()
    var at = 0
    while (at < blocks.size) {
        val table = blocks[at].cell?.table
        if (table == null) {
            units += PageRow.Single(at++)
            continue
        }
        var end = at
        while (end + 1 < blocks.size && blocks[end + 1].cell?.table == table) end++
        units += PageRow.Table(at..end)
        at = end + 1
    }
    return units
}

/** The number each numbered list item shows, by its place in [blocks]. */
internal fun listNumbers(blocks: List<Block>): Map<Int, Int> {
    val numbers = HashMap<Int, Int>()
    val counts = ArrayList<Int>()
    blocks.forEachIndexed { position, block ->
        val place = block.list
        if (place == null) {
            // A list goes on across the further blocks of an item, and ends at anything else outside it.
            if (block.kind == BlockKind.HEADING) counts.clear()
            return@forEachIndexed
        }
        while (counts.size > place.level + 1) counts.removeAt(counts.lastIndex)
        while (counts.size <= place.level) counts.add(0)
        if (block.kind == BlockKind.LIST_ITEM) counts[place.level]++
        if (place.ordered && block.kind == BlockKind.LIST_ITEM) numbers[position] = counts[place.level]
    }
    return numbers
}

/** Where Enter was typed: the place of a new line that [new] has and the text it was made from did not. */
internal fun typedBreak(old: String, new: TextFieldValue): Int? {
    val at = new.selection.start
    if (!new.selection.collapsed || at == 0 || new.text.getOrNull(at - 1) != '\n') return null
    return (at - 1).takeIf { new.text.count { it == '\n' } == old.count { it == '\n' } + 1 }
}

/** What a block's field tells the editor. */
internal class BlockActions(
    val text: (position: Int, text: String) -> Unit,
    val split: (position: Int, text: String, at: Int) -> Unit,
    val join: (position: Int) -> Unit,
    val select: (position: Int, from: Int, to: Int) -> Unit,
    val caretTaken: () -> Unit,
)

/** A block's text as it looks: the runs' own looks, and the find matches painted over them. */
internal fun styled(
    block: Block,
    ranges: List<Pair<TextMatch, Boolean>>,
    colors: KernColorScheme,
    onLink: ((String) -> Unit)? = null,
): AnnotatedString = buildAnnotatedString {
    for (run in block.runs) {
        val link = run.link?.takeIf { onLink != null && (ExternalLinks.isOpenable(it) || BookLinks.place("", it) != null) }
        if (link != null) {
            val looks = TextLinkStyles(run.looks().merge(SpanStyle(color = colors.accent, textDecoration = TextDecoration.Underline)))
            pushLink(LinkAnnotation.Clickable(link, looks) { onLink?.invoke(link) })
            append(run.text)
            pop()
        } else {
            pushStyle(run.looks())
            append(run.text)
            pop()
        }
    }
    val match = FindHighlight.matchStyle(colors)
    val current = FindHighlight.currentStyle(colors)
    for ((m, isCurrent) in ranges) {
        if (m.end <= length) addStyle(if (isCurrent) current else match, m.start, m.end)
    }
}

private fun Run.looks(): SpanStyle {
    val lines = listOfNotNull(TextDecoration.Underline.takeIf { underline }, TextDecoration.LineThrough.takeIf { strike })
    return SpanStyle(
        fontWeight = FontWeight.Bold.takeIf { bold },
        fontStyle = FontStyle.Italic.takeIf { italic },
        textDecoration = if (lines.isEmpty()) null else TextDecoration.combine(lines),
        baselineShift = when {
            superscript -> BaselineShift.Superscript
            subscript -> BaselineShift.Subscript
            else -> null
        },
        fontSize = if (superscript || subscript) SMALL_TEXT else TextUnit.Unspecified,
        fontFamily = PlexMonoFamily.takeIf { code },
    )
}

/** How a block of the book is set, read or edited, at [scale]. */
@Composable
internal fun blockStyle(block: Block, scale: Float): TextStyle {
    val colors = KernTheme.colors
    val heading = block.kind == BlockKind.HEADING
    val (size, weight, lineHeight) = when {
        !heading -> Triple(16.5.sp, if (block.cell?.header == true) FontWeight.SemiBold else FontWeight.Normal, 28.sp)
        block.level == 1 -> Triple(26.sp, FontWeight.Bold, 32.sp)
        block.level == 2 -> Triple(22.sp, FontWeight.Bold, 28.sp)
        else -> Triple(18.sp, FontWeight.SemiBold, 24.sp)
    }
    return TextStyle(
        fontFamily = when {
            block.kind == BlockKind.PREFORMATTED -> PlexMonoFamily
            heading -> OutfitFamily
            else -> SoraFamily
        },
        fontSize = size * scale,
        fontWeight = weight,
        color = colors.text,
        lineHeight = lineHeight * scale,
        textDirection = when (block.rightToLeft) {
            true -> TextDirection.Rtl
            false -> TextDirection.Ltr
            null -> TextDirection.ContentOrLtr
        },
    )
}

/** A block's text, read: it can be selected, and its web links ask to be opened. */
@Composable
internal fun ReadText(
    block: Block,
    ranges: List<Pair<TextMatch, Boolean>>,
    style: TextStyle,
    onHeld: () -> Unit,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KernTheme.colors
    val text = remember(block, ranges, colors) { styled(block, ranges, colors, onLink) }
    SelectionContainer {
        Text(text, style = style, modifier = modifier.fillMaxWidth().onHeldPress { onHeld() })
    }
}

/** A block's text as it is typed in. Enter starts a new block; Backspace at its start joins the one before. */
@Composable
internal fun BlockField(
    position: Int,
    block: Block,
    ranges: List<Pair<TextMatch, Boolean>>,
    style: TextStyle,
    caret: Int?,
    actions: BlockActions,
    spell: SpellSession,
    language: String,
    modifier: Modifier = Modifier,
) {
    val colors = KernTheme.colors
    var held by remember(position) { mutableStateOf(TextFieldValue(block.text)) }
    // The book's text is the truth: after an undo or a replacement the field takes it.
    val value = if (held.text == block.text) {
        held
    } else {
        TextFieldValue(block.text, TextRange(held.selection.end.coerceAtMost(block.text.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(caret) {
        if (caret != null) {
            held = TextFieldValue(block.text, TextRange(caret.coerceIn(0, block.text.length)))
            focus.requestFocus()
            actions.select(position, held.selection.min, held.selection.max)
            actions.caretTaken()
        }
    }
    var focused by remember { mutableStateOf(false) }
    val marks = rememberMarks(spell, block.text, language)
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    PickAtCaret(spell, marks, focused, value.selection)
    val painted = remember(block, ranges, colors) {
        val text = styled(block, ranges, colors)
        VisualTransformation { typed ->
            // While a keystroke is on its way to the book the styles are of the text before it.
            TransformedText(if (typed.text == text.text) text else typed, OffsetMapping.Identity)
        }
    }
    val atStart = { value.selection.collapsed && value.selection.start == 0 }
    JoinOnDeleteAtStart(atStart, onJoin = { actions.join(position) }) {
        BasicTextField(
            value = value,
            onValueChange = { new ->
                val breakAt = typedBreak(value.text, new)
                if (breakAt != null) {
                    actions.split(position, new.text.removeRange(breakAt, breakAt + 1), breakAt)
                } else {
                    held = new
                    if (new.text != block.text) actions.text(position, new.text)
                    if (focused) actions.select(position, new.selection.min, new.selection.max)
                }
            },
            textStyle = style,
            cursorBrush = SolidColor(colors.accent),
            visualTransformation = painted,
            onTextLayout = { layout = it },
            modifier = modifier
                .fillMaxWidth()
                .underlined(marks, { layout }, colors.danger)
                .focusRequester(focus)
                .onFocusChanged {
                    focused = it.isFocused
                    if (focused) actions.select(position, value.selection.min, value.selection.max)
                }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        event.key == Key.Backspace && atStart() -> {
                            actions.join(position)
                            true
                        }
                        // Shift and Enter is a line break inside the block.
                        event.key == Key.Enter && event.isShiftPressed -> {
                            val new = value.text.replaceRange(value.selection.min, value.selection.max, "\n")
                            held = TextFieldValue(new, TextRange(value.selection.min + 1))
                            actions.text(position, new)
                            true
                        }
                        else -> false
                    }
                },
        )
    }
}

/**
 * A keyboard on the screen deletes through its input connection, which says nothing where there is nothing before the
 * caret. This hears it there.
 */
@Composable
private fun JoinOnDeleteAtStart(atStart: () -> Boolean, onJoin: () -> Unit, content: @Composable () -> Unit) {
    val start by rememberUpdatedState(atStart)
    val join by rememberUpdatedState(onJoin)
    InterceptPlatformTextInput(
        interceptor = { request, next ->
            val heard = PlatformTextInputMethodRequest { attributes ->
                object : InputConnectionWrapper(request.createInputConnection(attributes), false) {
                    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                        if (beforeLength > 0 && afterLength == 0 && start()) {
                            join()
                            return true
                        }
                        return super.deleteSurroundingText(beforeLength, afterLength)
                    }
                }
            }
            next.startInputMethod(heard)
        },
        content = content,
    )
}

/** A block's marker and margins around [text]: the bullet or number of a list item, the line beside a quotation. */
@Composable
internal fun BlockFrame(
    block: Block,
    number: Int?,
    style: TextStyle,
    modifier: Modifier = Modifier,
    text: @Composable (Modifier) -> Unit,
) {
    val colors = KernTheme.colors
    val quoted = if (block.quote) {
        Modifier
            .drawBehind {
                val x = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width
                drawLine(colors.border, Offset(x, 0f), Offset(x, size.height), QUOTE_LINE.toPx())
            }
            .padding(start = QUOTE_INSET)
    } else {
        Modifier
    }
    // A screen reader moves from heading to heading.
    val spokenAs = if (block.kind == BlockKind.HEADING) Modifier.semantics { heading() } else Modifier
    val list = block.list
    if (list == null) {
        Column(modifier.then(quoted)) { text(spokenAs) }
    } else {
        Row(modifier.then(quoted).padding(start = LIST_STEP * list.level)) {
            val marker = when {
                block.kind != BlockKind.LIST_ITEM -> ""
                number != null -> "$number."
                else -> BULLET
            }
            Text(marker, style = style, modifier = Modifier.width(MARKER_WIDTH))
            Column(Modifier.weight(1f)) { text(spokenAs) }
        }
    }
}

/** A table's cells in their rows, each row's cells sharing its width. */
@Composable
internal fun BookTable(
    blocks: List<Block>,
    positions: IntRange,
    modifier: Modifier = Modifier,
    cell: @Composable (position: Int) -> Unit,
) {
    val line = KernTheme.colors.borderSoft
    val rows = positions.groupBy { blocks[it].cell?.row }
    val columns = positions.maxOf { blocks[it].cell?.column ?: 0 } + 1
    Column(modifier.fillMaxWidth()) {
        rows.values.forEach { row ->
            val cells = row.groupBy { blocks[it].cell?.column ?: 0 }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                repeat(columns) { column ->
                    Column(Modifier.weight(1f).fillMaxHeight().border(TABLE_LINE, line).padding(TABLE_INSET)) {
                        cells[column]?.forEach { cell(it) }
                    }
                }
            }
        }
    }
}

/** A picture from the book, or what the book says of it where it cannot be drawn. */
@Composable
internal fun BookImage(alt: String, key: Any, load: () -> ByteArray?, modifier: Modifier = Modifier) {
    val picture by produceState<Result<Bitmap?>?>(null, key) {
        val bytes = load()
        value = Result.success(withContext(Dispatchers.Default) { bytes?.let(::decode) })
    }
    val drawn = picture?.getOrNull()
    when {
        drawn != null -> Image(
            drawn.asImageBitmap(),
            contentDescription = alt.ifBlank { null },
            contentScale = ContentScale.FillWidth,
            modifier = modifier.fillMaxWidth(),
        )
        picture != null -> Text(alt.ifBlank { "▢" }, style = KernType.caption, color = KernTheme.colors.textDim, modifier = modifier)
    }
}

/** [bytes] as a picture no wider than a screen needs, or null for a kind Android cannot read. */
private fun decode(bytes: ByteArray): Bitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    val options = BitmapFactory.Options()
    var sample = 1
    while (size.outWidth / sample > PICTURE_PIXELS || size.outHeight / sample > PICTURE_PIXELS) sample *= 2
    options.inSampleSize = sample
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** A rule across the page. */
@Composable
internal fun BookRule(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, color = KernTheme.colors.border)
}

private val SMALL_TEXT = 0.75.em
private val QUOTE_LINE = 3.dp
private val QUOTE_INSET = 14.dp
private val LIST_STEP = 18.dp
private val MARKER_WIDTH = 26.dp
private val TABLE_LINE = 1.dp
private val TABLE_INSET = 6.dp
private const val BULLET = "•"
private const val PICTURE_PIXELS = 2048
