package dev.kern.editors.epub

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kern.shared.DocumentFormat
import dev.kern.shared.find.TextMatch
import dev.kern.shared.theme.KernColorScheme
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.place.followPlace
import dev.kern.shared.place.showPlace
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.theme.OutfitFamily
import dev.kern.shared.theme.SoraFamily
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.ui.EditorChrome
import dev.kern.shared.ui.cutoutSide
import dev.kern.shared.ui.marginPastCutout
import dev.kern.shared.ui.FastScrollBox
import dev.kern.shared.ui.FindHighlight
import dev.kern.shared.ui.GoToPageDialog
import dev.kern.shared.ui.PageUnit
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.pinchZoom
import dev.kern.shared.ui.rememberFastScrollTarget
import dev.kern.shared.ui.rememberZoomState
import androidx.compose.ui.text.style.TextDirection
import dev.kern.R
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import dev.kern.shared.ui.KeepListUnderPinch
import dev.kern.shared.ui.ZoomBadge
import dev.kern.shared.ui.pinchPreview
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import dev.kern.shared.ui.ZoomState
import dev.kern.shared.ui.layout.Pager
import dev.kern.shared.ui.layout.TabAction
import dev.kern.shared.ui.layout.onHeldPress
import dev.kern.shared.ui.layout.onPageTap
import dev.kern.shared.ui.layout.rememberHidingBars

private const val EPUB_MIME = "application/epub+zip"

@Composable
fun EpubEditorScreen(
    filePath: String?,
    vm: EpubEditorViewModel = viewModel(),
) {
    LaunchedEffect(filePath) { vm.start(filePath) }
    val hue = KernTheme.formatColor(DocumentFormat.EPUB)

    // Held here because the chapter row and the page both reach them.
    var tocOpen by remember { mutableStateOf(false) }
    var goToOpen by remember { mutableStateOf(false) }
    val zoom = rememberZoomState()
    val list = rememberLazyListState()
    var textSelected by remember { mutableStateOf(false) }
    LaunchedEffect(vm.editing) { textSelected = false }
    val hiding = rememberHidingBars(held = textSelected || vm.find.isOpen)
    // The bars hide only while the book is read; while it is edited they stay.
    val bars = hiding.takeUnless { vm.editing }
    // A tap drops a text selection first, and otherwise hides or shows the bars.
    val pageTapped = { if (textSelected) textSelected = false else hiding.pageTapped() }

    val pager = Pager(
        counter = stringResource(R.string.epub_counter, if (vm.chapterCount == 0) 0 else vm.currentChapter + 1, vm.chapterCount),
        index = vm.currentChapter,
        count = vm.chapterCount,
        hue = hue,
        previousLabel = stringResource(R.string.epub_prev_chapter),
        nextLabel = stringResource(R.string.epub_next_chapter),
        goToLabel = stringResource(R.string.go_to_chapter_title),
        onStep = vm::goToChapter,
        onGoTo = { goToOpen = true },
        contents = TabAction(KernIcons.List, stringResource(R.string.epub_toc)) { tocOpen = true },
        // The next chapter is on the side the book's pages turn to, else the side the app reads to.
        rightToLeft = vm.pagesRightToLeft,
    )

    EditorChrome(
        title = vm.bookTitle.ifBlank { vm.fileName.ifBlank { stringResource(R.string.epub_default_title) } },
        file = DocumentIo.fromRouteArgument(filePath),
        dirty = vm.dirty,
        loading = vm.loading,
        error = vm.error,
        hue = hue,
        onSave = vm::save,
        exportMimeType = EPUB_MIME,
        exportFileName = vm.fileName.ifBlank { "export.epub" },
        onExportToUri = vm::exportTo,
        find = vm,
        actions = {
            KernIconButton(
                if (vm.editing) KernIcons.Preview else KernIcons.Pen,
                stringResource(if (vm.editing) R.string.text_mode_preview else R.string.text_mode_edit),
                onClick = { vm.editing = !vm.editing },
            )
        },
        tabs = pager,
        bars = bars,
    ) { padding ->
        ChapterPage(vm, hue, zoom, list, padding, pageTapped, onTextHeld = { textSelected = true })
    }

    if (tocOpen) {
        ContentsSheet(vm, hue, onDismiss = { tocOpen = false })
    }

    if (goToOpen) {
        GoToPageDialog(
            unit = PageUnit.Chapter,
            current = vm.currentChapter,
            total = vm.chapterCount,
            onDismiss = { goToOpen = false },
            onGo = { index ->
                vm.goToChapter(index)
                goToOpen = false
            },
        )
    }
}

@Composable
private fun ChapterPage(
    vm: EpubEditorViewModel,
    hue: Color,
    zoom: ZoomState,
    list: LazyListState,
    padding: PaddingValues,
    onPageTap: () -> Unit,
    onTextHeld: () -> Unit,
) {
    val colors = KernTheme.colors
    val chapterLabel = vm.chapterTitles().getOrNull(vm.currentChapter)?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.epub_chapter_n, vm.currentChapter + 1)
    LaunchedEffect(vm.currentChapter) {
        list.showPlace(vm.places[PlaceKeeper.ITEM], vm.places[PlaceKeeper.PART])
        list.followPlace { item, part -> vm.places.note(PlaceKeeper.ITEM to item, PlaceKeeper.PART to part) }
    }
    KeepListUnderPinch(zoom, list, reflows = true)

    LaunchedEffect(vm.find.revision) {
        val spot = vm.currentMatch?.key ?: return@LaunchedEffect
        if (spot.chapter != vm.currentChapter) {
            vm.goToChapter(spot.chapter)
            // Let the chapter compose and its scroll reset before moving to the match.
            repeat(LAYOUT_FRAMES) { withFrameNanos { } }
        }
        val index = spot.position + BLOCKS_START
        fun laid() = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        if (laid() == null) list.animateScrollToItem(index)
        val item = laid() ?: return@LaunchedEffect
        val info = list.layoutInfo
        list.animateScrollBy(item.offset - info.viewportStartOffset - info.viewportSize.height * MATCH_VIEWPORT_FRACTION)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.sunken)
            // The strip at the side of a landscape screen lies over this room, so the text is
            // laid out as wide with it as without.
            .absolutePadding(right = padding.calculateRightPadding(LocalLayoutDirection.current))
            .onPageTap(onPageTap),
    ) {
        FastScrollBox(rememberFastScrollTarget(list), hue, Modifier.fillMaxSize().pinchZoom(zoom, applyOnRelease = true), barPadding = padding) {
            val side = marginPastCutout(cutoutSide(), own = 18.dp, inner = CARD_SIDE)
            val chapter = vm.currentChapter
            val blocks = vm.currentBlocks
            val card = ChapterCard(
                fill = if (colors.dark) colors.raised else colors.surface,
                line = colors.borderSoft,
            )
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().clipToBounds().pinchPreview(zoom),
                contentPadding = PaddingValues(
                    start = side,
                    end = side,
                    top = padding.calculateTopPadding() + PAGE_END,
                    bottom = padding.calculateBottomPadding() + PAGE_END,
                ),
            ) {
                item(key = "label-$chapter") {
                    Text(
                        chapterLabel,
                        style = KernType.sectionLabel.copy(textDirection = TextDirection.Content),
                        color = hue,
                        modifier = Modifier
                            .fillMaxWidth()
                            .cardSlice(card, first = true, last = false)
                            .padding(start = CARD_SIDE, end = CARD_SIDE, top = CARD_END, bottom = 14.dp),
                    )
                }
                if (blocks.isEmpty()) {
                    item(key = "empty-$chapter") {
                        Text(
                            stringResource(R.string.epub_no_text),
                            style = KernType.body,
                            color = colors.textMid,
                            modifier = Modifier
                                .fillMaxWidth()
                                .cardSlice(card, first = false, last = true)
                                .padding(start = CARD_SIDE, end = CARD_SIDE, bottom = CARD_END),
                        )
                    }
                } else {
                    items(blocks.size, key = { position -> blockKey(chapter, position) }) { position ->
                        val block = blocks[position]
                        val last = position == blocks.lastIndex
                        // Each block reads only its own text and matches, so an edit or a new match
                        // elsewhere leaves it alone.
                        val text by remember(chapter, block) { derivedStateOf { vm.blockText(block) } }
                        val ranges by remember(chapter, position) {
                            derivedStateOf {
                                val current = vm.currentMatch
                                vm.search.inGroup(EpubEditorViewModel.BlockSpot(chapter, position))
                                    .map { it.match to (it == current) }
                            }
                        }
                        val style = blockStyle(block.style, block.rightToLeft, zoom.scale)
                        val painted = remember(ranges, colors) { findHighlights(ranges, colors) }
                        val room = Modifier
                            .cardSlice(card, first = false, last = last)
                            .padding(start = CARD_SIDE, end = CARD_SIDE, bottom = if (last) CARD_END else 0.dp)
                            .fillMaxWidth()
                            .padding(vertical = BLOCK_GAP)
                        if (vm.editing) {
                            BasicTextField(
                                value = text,
                                onValueChange = { vm.editBlock(block, it) },
                                textStyle = style,
                                cursorBrush = SolidColor(colors.accent),
                                visualTransformation = painted,
                                modifier = room,
                            )
                        } else {
                            SelectionContainer {
                                Text(
                                    painted.filter(AnnotatedString(text)).text,
                                    style = style,
                                    modifier = room.onHeldPress { onTextHeld() },
                                )
                            }
                        }
                    }
                }
            }
            ZoomBadge(zoom, hue, Modifier.align(Alignment.TopEnd).padding(top = padding.calculateTopPadding()))
        }
    }
}

/** The book's chapters by name; a tap goes to one. */
@Composable
private fun ContentsSheet(vm: EpubEditorViewModel, hue: Color, onDismiss: () -> Unit) {
    val colors = KernTheme.colors
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.epub_contents)) {
        vm.chapterTitles().forEachIndexed { i, title ->
            val selected = i == vm.currentChapter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { vm.goToChapter(i); onDismiss() }
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("${i + 1}".padStart(2, '0'), style = KernType.meta, color = if (selected) hue else colors.textDim)
                Text(
                    title.ifBlank { stringResource(R.string.epub_chapter_n, i + 1) },
                    style = KernType.body.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        textDirection = TextDirection.Content,
                    ),
                    color = if (selected) colors.text else colors.textMid,
                )
            }
        }
        Box(Modifier.padding(bottom = 12.dp))
    }
}

/** How a block of the book is set, read or edited, at [scale]. */
@Composable
private fun blockStyle(style: EpubDocument.Style, rightToLeft: Boolean?, scale: Float): TextStyle {
    val colors = KernTheme.colors
    val reading = style == EpubDocument.Style.BODY
    val (size, weight, lineHeight) = when (style) {
        EpubDocument.Style.TITLE -> Triple(26.sp, FontWeight.Bold, 32.sp)
        EpubDocument.Style.HEADING1 -> Triple(22.sp, FontWeight.Bold, 28.sp)
        EpubDocument.Style.HEADING2 -> Triple(18.sp, FontWeight.SemiBold, 24.sp)
        EpubDocument.Style.BODY -> Triple(16.5.sp, FontWeight.Normal, 28.sp)
    }
    return TextStyle(
        fontFamily = if (reading) SoraFamily else OutfitFamily,
        fontSize = size * scale,
        fontWeight = weight,
        color = colors.text,
        lineHeight = lineHeight * scale,
        textDirection = when (rightToLeft) {
            true -> TextDirection.Rtl
            false -> TextDirection.Ltr
            null -> TextDirection.ContentOrLtr
        },
    )
}

/** The room above and below the chapter card. */
private val PAGE_END = 16.dp

/** The room above and below each block of text. */
private val BLOCK_GAP = 5.dp

/** Frames to wait after switching chapter before block positions are current. */
private const val LAYOUT_FRAMES = 2

/** The list index of a chapter's first block: the chapter label comes before it. */
private const val BLOCKS_START = 1

/** The space inside the chapter card at its sides, and at its top and bottom. */
private val CARD_SIDE = 26.dp
private val CARD_END = 28.dp

/** A key for the block at [position] in [chapter], unique across chapters and storable in a Bundle. */
private fun blockKey(chapter: Int, position: Int): Long = (chapter.toLong() shl Int.SIZE_BITS) or position.toLong()

/** The colours of the card the chapter is set on. */
private class ChapterCard(val fill: Color, val line: Color)

/**
 * Draws this item's part of the chapter card: the card's top edge and corners on the [first]
 * item, its bottom on the [last], and its sides on every item, so the items read as one card.
 * Each part is drawn as a whole card running past the item's shared edges and cut to the item.
 */
private fun Modifier.cardSlice(card: ChapterCard, first: Boolean, last: Boolean): Modifier = drawBehind {
    val radius = KernRadius.base.toPx()
    val stroke = CARD_LINE.toPx()
    val past = radius + stroke
    val top = if (first) 0f else -past
    val bottom = if (last) size.height else size.height + past
    clipRect {
        drawRoundRect(card.fill, topLeft = Offset(0f, top), size = Size(size.width, bottom - top), cornerRadius = CornerRadius(radius))
        drawRoundRect(
            card.line,
            topLeft = Offset(stroke / 2, top + stroke / 2),
            size = Size(size.width - stroke, bottom - top - stroke),
            cornerRadius = CornerRadius(radius - stroke / 2),
            style = Stroke(stroke),
        )
    }
}

/** The width of the chapter card's border. */
private val CARD_LINE = 1.dp

/** Where a revealed match lands, as a fraction of the viewport height from the top. */
private const val MATCH_VIEWPORT_FRACTION = 0.25f

/** Paints [ranges] (each with whether it is the current match) without touching the text. */
private fun findHighlights(ranges: List<Pair<TextMatch, Boolean>>, colors: KernColorScheme): VisualTransformation {
    if (ranges.isEmpty()) return VisualTransformation.None
    val matchStyle = FindHighlight.matchStyle(colors)
    val currentStyle = FindHighlight.currentStyle(colors)
    return VisualTransformation { text ->
        val painted = buildAnnotatedString {
            append(text)
            for ((m, isCurrent) in ranges) {
                if (m.end <= text.length) addStyle(if (isCurrent) currentStyle else matchStyle, m.start, m.end)
            }
        }
        TransformedText(painted, OffsetMapping.Identity)
    }
}
