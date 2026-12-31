package dev.kern.editors.epub

import dev.kern.shared.ui.ExternalLinks
import dev.kern.epubbridge.Chapter
import dev.kern.shared.spell.SpellBar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kern.shared.DocumentFormat
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.place.followPlace
import dev.kern.shared.place.showPlace
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.ui.EditorChrome
import dev.kern.shared.ui.cutoutSide
import dev.kern.shared.ui.marginPastCutout
import dev.kern.shared.ui.FastScrollBox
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
import dev.kern.epubbridge.BlockKind
import dev.kern.epubbridge.RunStyle
import dev.kern.i18n.asString
import dev.kern.shared.ui.OpenLinkDialog
import dev.kern.shared.ui.SheetActionRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.saveable.rememberSaveable
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.shared.ui.layout.Tool
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.platform.LocalLayoutDirection
import dev.kern.shared.ui.ZoomState
import dev.kern.shared.ui.layout.Pager
import dev.kern.shared.ui.layout.TabAction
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
    var styleOpen by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf<ChapterQuestion?>(null) }
    var link by remember { mutableStateOf<String?>(null) }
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
        tools = if (vm.editing) bookTools(vm) { styleOpen = true } else emptyList(),
        picked = vm.spell.picked?.takeIf { vm.editing }?.let { word -> { SpellBar(vm.spell, word, vm::replaceWord) } },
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
        ChapterPage(vm, hue, zoom, list, padding, pageTapped, onTextHeld = { textSelected = true }, onLink = {
            if (ExternalLinks.isOpenable(it)) link = it else vm.follow(it)
        })
    }

    link?.let { OpenLinkDialog(it) { link = null } }

    if (styleOpen) StyleSheet(vm, onDismiss = { styleOpen = false })

    vm.problem?.let { problem ->
        AlertDialog(
            onDismissRequest = { vm.problem = null },
            containerColor = KernTheme.colors.surface,
            text = { Text(problem.asString()) },
            confirmButton = { TextButton(onClick = { vm.problem = null }) { Text(stringResource(R.string.common_ok)) } },
        )
    }

    vm.signatureAsked?.let { answer ->
        AlertDialog(
            onDismissRequest = { answer(false) },
            containerColor = KernTheme.colors.surface,
            title = { Text(stringResource(R.string.epub_signature_title)) },
            text = { Text(stringResource(R.string.epub_signature_body)) },
            confirmButton = { TextButton(onClick = { answer(true) }) { Text(stringResource(R.string.editor_save)) } },
            dismissButton = { TextButton(onClick = { answer(false) }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (tocOpen) {
        ContentsSheet(vm, hue, onDismiss = { tocOpen = false }, onAsk = { question = it })
    }

    question?.let { asked -> ChapterDialog(vm, asked) { question = null } }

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
    onLink: (String) -> Unit,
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
        val row = unitsOf(vm.currentBlocks).indexOfFirst { spot.position in it.positions }
        if (row < 0) return@LaunchedEffect
        val index = row + ROWS_START
        fun laid() = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        if (laid() == null) list.animateScrollToItem(index)
        val item = laid() ?: return@LaunchedEffect
        val info = list.layoutInfo
        list.animateScrollBy(item.offset - info.viewportStartOffset - info.viewportSize.height * MATCH_VIEWPORT_FRACTION)
    }

    // Brings the block a link or the contents asked for to the top, once its chapter is drawn.
    LaunchedEffect(vm.wanted) {
        val spot = vm.wanted ?: return@LaunchedEffect
        repeat(LAYOUT_FRAMES) { withFrameNanos { } }
        val row = unitsOf(vm.currentBlocks).indexOfFirst { spot.position in it.positions }
        if (row >= 0) list.scrollToItem(row + ROWS_START)
        vm.wanted = null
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
            val rows = remember(blocks) { unitsOf(blocks) }
            val numbers = remember(blocks) { listNumbers(blocks) }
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
                    items(rows.size, key = { row -> blockKey(chapter, rows[row].positions.first) }) { at ->
                        val row = rows[at]
                        val last = at == rows.lastIndex
                        val room = Modifier
                            .cardSlice(card, first = false, last = last)
                            .padding(start = CARD_SIDE, end = CARD_SIDE, bottom = if (last) CARD_END else 0.dp)
                            .fillMaxWidth()
                            .padding(vertical = BLOCK_GAP)
                        val block: @Composable (Int, Modifier) -> Unit = { position, modifier ->
                            BookBlock(vm, position, numbers[position], zoom.scale, onTextHeld, onLink, modifier)
                        }
                        when (row) {
                            is PageRow.Single -> block(row.position, room)
                            is PageRow.Table -> BookTable(blocks, row.positions, room) { block(it, Modifier) }
                        }
                    }
                }
            }
            ZoomBadge(zoom, hue, Modifier.align(Alignment.TopEnd).padding(top = padding.calculateTopPadding()))
        }
    }
}

/** The block at [position] of the shown chapter. */
@Composable
private fun BookBlock(
    vm: EpubEditorViewModel,
    position: Int,
    number: Int?,
    scale: Float,
    onTextHeld: () -> Unit,
    onLink: (String) -> Unit,
    modifier: Modifier,
) {
    // A block reads its own text and matches, so an edit or a new match elsewhere leaves it alone.
    val block by remember(vm, vm.currentChapter, position) { derivedStateOf { vm.currentBlocks.getOrNull(position) } }
    val ranges by remember(vm, vm.currentChapter, position) {
        derivedStateOf {
            val current = vm.currentMatch
            vm.search.inGroup(EpubEditorViewModel.BlockSpot(vm.currentChapter, position)).map { it.match to (it == current) }
        }
    }
    val shown = block ?: return
    val picture = shown.picture
    if (picture != null) {
        BookImage(picture.alt, picture.entry, { vm.picture(picture.entry) }, modifier)
        return
    }
    if (shown.kind == BlockKind.RULE) {
        BookRule(modifier)
        return
    }
    val style = blockStyle(shown, scale)
    BlockFrame(shown, number, style, modifier) { text ->
        if (vm.editing) {
            val actions = remember(vm) {
                BlockActions(
                    text = vm::setText,
                    split = vm::split,
                    join = vm::join,
                    select = vm::select,
                    caretTaken = { vm.caret = null },
                )
            }
            val caret = vm.caret?.takeIf { it.block == position }?.offset
            BlockField(position, shown, ranges, style, caret, actions, vm.spell, vm.language, text)
        } else {
            ReadText(shown, ranges, style, onTextHeld, onLink, text)
        }
    }
}

/** The tools of a book being edited. */
@Composable
private fun bookTools(vm: EpubEditorViewModel, onStyle: () -> Unit): List<List<Tool>> {
    val picked = vm.selection?.let { it.from < it.to } == true
    val focused = vm.focused
    val kind = stringResource(
        when {
            focused?.kind != BlockKind.HEADING -> R.string.word_kind_body
            focused.level == 1 -> R.string.word_kind_h1
            else -> R.string.word_kind_h2
        },
    )
    @Composable
    fun look(icon: ImageVector, label: Int, style: RunStyle) =
        Tool(icon, stringResource(label), { vm.toggle(style) }, active = vm.has(style), enabled = picked)
    return listOf(
        listOf(
            Tool(KernIcons.Undo, stringResource(R.string.common_undo), vm::undo, enabled = vm.canUndo),
            Tool(KernIcons.Redo, stringResource(R.string.common_redo), vm::redo, enabled = vm.canRedo),
        ),
        listOf(
            look(KernIcons.Bold, R.string.fmt_bold, RunStyle.BOLD),
            look(KernIcons.Italic, R.string.fmt_italic, RunStyle.ITALIC),
            look(KernIcons.Underline, R.string.fmt_underline, RunStyle.UNDERLINE),
            look(KernIcons.Strikethrough, R.string.fmt_strikethrough, RunStyle.STRIKE),
        ),
        listOf(
            Tool(KernIcons.Text, stringResource(R.string.word_paragraph_style), onStyle, label = kind, enabled = focused != null),
        ),
    )
}

/** Body text or a heading, for the block being typed in. */
@Composable
private fun StyleSheet(vm: EpubEditorViewModel, onDismiss: () -> Unit) {
    val focused = vm.focused
    val level = focused?.takeIf { it.kind == BlockKind.HEADING }?.level
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.word_paragraph_style)) {
        listOf(null to R.string.word_style_body, 1 to R.string.word_style_h1, 2 to R.string.word_style_h2, 3 to R.string.epub_style_h3)
            .forEach { (heading, label) ->
                OptionRow(stringResource(label), selected = level == heading) {
                    vm.setKind(heading)
                    onDismiss()
                }
            }
        Box(Modifier.padding(bottom = 12.dp))
    }
}

/** The lines of the book's own contents under [chapter], but for the one that is the chapter. */
@Composable
private fun ContentsUnder(vm: EpubEditorViewModel, chapter: Chapter, onDismiss: () -> Unit) {
    val colors = KernTheme.colors
    vm.contents.filter { it.chapter == chapter.id && (it.anchor != null || it.title != chapter.title) }.forEach { entry ->
        Text(
            entry.title,
            style = KernType.body.copy(textDirection = TextDirection.Content),
            color = colors.textMid,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { vm.goToPlace(chapter.id, entry.anchor); onDismiss() }
                .padding(start = CONTENTS_START + CONTENTS_STEP * entry.level.coerceIn(0, 5), end = 22.dp, top = 8.dp, bottom = 8.dp),
        )
    }
}

private val CONTENTS_START = 58.dp
private val CONTENTS_STEP = 14.dp

/** The book's chapters by name; a tap goes to one. */
@Composable
private fun ContentsSheet(vm: EpubEditorViewModel, hue: Color, onDismiss: () -> Unit, onAsk: (ChapterQuestion) -> Unit) {
    val colors = KernTheme.colors
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.epub_contents)) {
        // A long list of chapters scrolls, so the chapter actions under it are always reached.
        Column(Modifier.verticalScroll(rememberScrollState())) {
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
            ContentsUnder(vm, vm.chapters[i], onDismiss)
        }
        if (vm.editing) ChapterActions(vm, onDismiss, onAsk)
        Box(Modifier.padding(bottom = 12.dp))
        }
    }
}

/** What needs an answer before it changes the chapters. */
private enum class ChapterQuestion { ADD, RENAME, DELETE }

/** What can be done to the shown chapter. */
@Composable
private fun ChapterActions(vm: EpubEditorViewModel, onDismiss: () -> Unit, onAsk: (ChapterQuestion) -> Unit) {
    fun ask(question: ChapterQuestion) {
        onDismiss()
        onAsk(question)
    }
    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = KernTheme.colors.borderSoft)
    SheetActionRow(KernIcons.Plus, stringResource(R.string.epub_add_chapter), onClick = { ask(ChapterQuestion.ADD) })
    SheetActionRow(KernIcons.Pen, stringResource(R.string.epub_rename_chapter), onClick = { ask(ChapterQuestion.RENAME) })
    if (vm.currentChapter > 0) {
        SheetActionRow(KernIcons.ArrowUp, stringResource(R.string.epub_move_chapter_up), onClick = { vm.moveChapter(-1); onDismiss() })
    }
    if (vm.currentChapter < vm.chapterCount - 1) {
        SheetActionRow(KernIcons.ArrowDown, stringResource(R.string.epub_move_chapter_down), onClick = { vm.moveChapter(1); onDismiss() })
    }
    if (vm.chapterCount > 1) {
        SheetActionRow(KernIcons.Trash, stringResource(R.string.epub_delete_chapter), onClick = { ask(ChapterQuestion.DELETE) }, danger = true)
    }
}

/** The dialog behind a [ChapterQuestion]: a title to type, or leave to delete. */
@Composable
private fun ChapterDialog(vm: EpubEditorViewModel, question: ChapterQuestion, onDismiss: () -> Unit) {
    val colors = KernTheme.colors
    val start = if (question == ChapterQuestion.RENAME) {
        vm.chapterTitles().getOrNull(vm.currentChapter).orEmpty()
    } else {
        stringResource(R.string.epub_chapter_n, vm.chapterCount + 1)
    }
    var title by rememberSaveable { mutableStateOf(start) }
    val label = when (question) {
        ChapterQuestion.ADD -> R.string.epub_add_chapter
        ChapterQuestion.RENAME -> R.string.epub_rename_chapter
        ChapterQuestion.DELETE -> R.string.epub_delete_chapter
    }
    val delete = question == ChapterQuestion.DELETE
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(stringResource(label)) },
        text = {
            if (delete) {
                Text(stringResource(R.string.epub_delete_chapter_body))
            } else {
                OutlinedTextField(title, { title = it }, singleLine = true, label = { Text(stringResource(R.string.create_book_title)) })
            }
        },
        confirmButton = {
            TextButton(
                enabled = delete || title.isNotBlank(),
                onClick = {
                    when (question) {
                        ChapterQuestion.ADD -> vm.addChapter(title.trim())
                        ChapterQuestion.RENAME -> vm.renameChapter(title.trim())
                        ChapterQuestion.DELETE -> vm.deleteChapter()
                    }
                    onDismiss()
                },
            ) { Text(stringResource(label), color = if (delete) colors.danger else colors.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** The room above and below the chapter card. */
private val PAGE_END = 16.dp

/** The room above and below each block of text. */
private val BLOCK_GAP = 5.dp

/** Frames to wait after switching chapter before block positions are current. */
private const val LAYOUT_FRAMES = 2

/** The list index of a chapter's first row: the chapter label comes before it. */
private const val ROWS_START = 1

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
