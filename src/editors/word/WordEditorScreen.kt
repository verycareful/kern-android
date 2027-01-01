package dev.kern.editors.word

import androidx.compose.ui.text.TextLayoutResult
import dev.kern.shared.spell.PickAtCaret
import dev.kern.shared.spell.SpellBar
import dev.kern.shared.spell.SpellSession
import dev.kern.shared.spell.rememberMarks
import dev.kern.shared.spell.underlined
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kern.shared.DocumentFormat
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.place.followPlace
import dev.kern.shared.place.showPlace
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.theme.OutfitFamily
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.ui.EditorChrome
import dev.kern.shared.ui.layout.Tool
import dev.kern.shared.ui.cutoutSide
import dev.kern.shared.ui.marginPastCutout
import dev.kern.shared.ui.FastScrollBox
import dev.kern.shared.ui.rememberFastScrollTarget
import dev.kern.shared.ui.FindHighlight
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.ToolbarButton
import dev.kern.shared.ui.ToolbarSeparator
import dev.kern.shared.ui.pinchZoom
import dev.kern.shared.ui.rememberZoomState
import dev.kern.shared.find.FindMark
import dev.kern.shared.theme.KernColorScheme
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import kotlin.math.roundToInt
import dev.kern.R
import dev.kern.shared.ui.AppDirection
import dev.kern.shared.ui.DecodedPicture
import dev.kern.shared.ui.PictureCache
import dev.kern.shared.ui.DocumentGeometry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource

private const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

private val FontSizes = listOf(8f, 9f, 10f, 11f, 12f, 14f, 16f, 18f, 20f, 24f, 28f, 36f, 48f, 72f)

@Composable
fun WordEditorScreen(
    filePath: String?,
    vm: WordEditorViewModel = viewModel(),
) {
    LaunchedEffect(filePath) { vm.start(filePath) }
    val hue = KernTheme.formatColor(DocumentFormat.WORD)
    var showColor by remember { mutableStateOf(false) }
    var showSize by remember { mutableStateOf(false) }
    var showStyles by remember { mutableStateOf(false) }
    var showAlign by remember { mutableStateOf(false) }

    EditorChrome(
        title = vm.fileName.ifBlank { stringResource(R.string.word_default_title) },
        file = DocumentIo.fromRouteArgument(filePath),
        dirty = vm.dirty,
        loading = vm.loading,
        error = vm.error,
        hue = hue,
        onSave = vm::save,
        exportMimeType = DOCX_MIME,
        exportFileName = vm.fileName.ifBlank { "export.docx" },
        onExportToUri = vm::exportTo,
        find = vm,
        tools = wordTools(
            vm = vm,
            onColor = { showColor = true },
            onSize = { showSize = true },
            onStyles = { showStyles = true },
            onAlign = { showAlign = true },
        ),
        picked = vm.spell.picked?.let { word -> { SpellBar(vm.spell, word, vm::replaceWord) } },
    ) {
        WordPage(vm, hue, Modifier.fillMaxSize())
    }

    if (showColor) {
        WordColorPicker(
            current = vm.activeStyle()?.colorHex,
            recent = vm.recentColors,
            customSlots = vm.customSlots,
            onPick = { vm.setColor(it) },
            onSetCustom = { slot, input -> vm.setCustomSlot(slot, input) },
            onDismiss = { showColor = false },
        )
    }
    if (showSize) {
        WordSizePicker(
            current = vm.activeStyle()?.sizePt,
            onPick = { vm.setFontSize(it); showSize = false },
            onDismiss = { showSize = false },
        )
    }
    if (showStyles) {
        WordStylePicker(
            current = vm.activeParaProps()?.kind ?: WordDocument.Kind.BODY,
            onPick = { vm.setParagraphKind(it); showStyles = false },
            onDismiss = { showStyles = false },
        )
    }
    if (showAlign) {
        WordAlignPicker(
            props = vm.activeParaProps() ?: WordDocument.ParaProps(),
            onPick = { vm.setAlignment(it); showAlign = false },
            onDismiss = { showAlign = false },
        )
    }
    if (vm.activeTableBlockIndex != null) {
        TableEditorSheet(
            vm = vm,
            onDismiss = vm::closeTableEditor,
        )
    }
}

/** The formatting tools: undo and redo, the character styles, then the paragraph's style, lists and indentation. */
@Composable
private fun wordTools(
    vm: WordEditorViewModel,
    onColor: () -> Unit,
    onSize: () -> Unit,
    onStyles: () -> Unit,
    onAlign: () -> Unit,
): List<List<Tool>> {
    val style = vm.activeStyle()
    val props = vm.activeParaProps()
    val enabled = vm.canFormat()
    val sizeLabel = style?.sizePt?.let { "${it.roundToInt()}" } ?: stringResource(R.string.word_size_label)
    val kindLabel = stringResource(
        when (props?.kind) {
            WordDocument.Kind.TITLE -> R.string.word_kind_title
            WordDocument.Kind.HEADING1 -> R.string.word_kind_h1
            WordDocument.Kind.HEADING2 -> R.string.word_kind_h2
            WordDocument.Kind.BODY, null -> R.string.word_kind_body
        },
    )
    // The indent arrows point the way the paragraph moves; with none active, the way the app reads.
    val paragraphDirection = props?.rightToLeft

    return listOf(
        listOf(
            Tool(KernIcons.Undo, stringResource(R.string.common_undo), vm::undo, enabled = vm.canUndo),
            Tool(KernIcons.Redo, stringResource(R.string.common_redo), vm::redo, enabled = vm.canRedo),
        ),
        listOf(
            Tool(KernIcons.Bold, stringResource(R.string.fmt_bold), vm::toggleBold, active = style?.bold == true, enabled = enabled),
            Tool(KernIcons.Italic, stringResource(R.string.fmt_italic), vm::toggleItalic, active = style?.italic == true, enabled = enabled),
            Tool(KernIcons.Underline, stringResource(R.string.fmt_underline), vm::toggleUnderline, active = style?.underline == true, enabled = enabled),
            Tool(KernIcons.Strikethrough, stringResource(R.string.fmt_strikethrough), vm::toggleStrike, active = style?.strike == true, enabled = enabled),
        ),
        listOf(
            Tool(KernIcons.FontSize, stringResource(R.string.word_font_size), onSize, label = sizeLabel, enabled = enabled),
            Tool(KernIcons.FontColor, stringResource(R.string.word_text_colour), onColor, active = style?.colorHex != null, enabled = enabled),
        ),
        listOf(
            Tool(KernIcons.Text, stringResource(R.string.word_paragraph_style), onStyles, label = kindLabel, enabled = enabled),
            Tool(KernIcons.AlignLeft, stringResource(R.string.word_alignment), onAlign, enabled = enabled),
            Tool(KernIcons.Bullet, stringResource(R.string.word_bullet_list), vm::toggleBulletList, active = props?.listType == WordDocument.ListType.BULLET, enabled = enabled),
            Tool(KernIcons.NumberedList, stringResource(R.string.word_numbered_list), vm::toggleNumberedList, active = props?.listType == WordDocument.ListType.NUMBER, enabled = enabled),
            Tool(KernIcons.IndentIncrease, stringResource(R.string.word_indent_more), vm::increaseIndent, enabled = enabled, rightToLeft = paragraphDirection),
            Tool(KernIcons.IndentDecrease, stringResource(R.string.word_indent_less), vm::decreaseIndent, enabled = enabled, rightToLeft = paragraphDirection),
        ),
    )
}

@Composable
private fun WordPage(vm: WordEditorViewModel, hue: Color, modifier: Modifier) {
    val colors = KernTheme.colors
    val zoom = rememberZoomState()
    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        listState.showPlace(vm.places[PlaceKeeper.ITEM], vm.places[PlaceKeeper.PART])
        listState.followPlace { item, part -> vm.places.note(PlaceKeeper.ITEM to item, PlaceKeeper.PART to part) }
    }
    LaunchedEffect(vm.find.revision) {
        val match = vm.currentMatch ?: return@LaunchedEffect
        // Item 0 is the paper header, so block i is item i + 1.
        listState.animateScrollToItem(match.key.block + 1, -listState.layoutInfo.viewportSize.height / MATCH_SCROLL_DIVISOR)
    }
    FastScrollBox(rememberFastScrollTarget(listState), hue, modifier.background(colors.sunken).pinchZoom(zoom)) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = marginPastCutout(cutoutSide(), own = 18.dp, inner = PAPER_SIDE), vertical = 16.dp),
        ) {
            item(key = "paper_header") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = KernRadius.base, topEnd = KernRadius.base))
                        .background(if (colors.dark) colors.raised else colors.surface)
                        .border(
                            1.dp,
                            colors.borderSoft,
                            RoundedCornerShape(topStart = KernRadius.base, topEnd = KernRadius.base),
                        )
                        .padding(top = 28.dp, start = PAPER_SIDE, end = PAPER_SIDE),
                )
            }
            itemsIndexed(
                items = vm.blocks,
                key = { index, _ -> "block_$index" },
            ) { index, block ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (colors.dark) colors.raised else colors.surface)
                        .padding(horizontal = PAPER_SIDE),
                ) {
                    when (block) {
                        is WordDocument.ParagraphBlock -> {
                            val props = vm.paraProps[index] ?: block.props
                            DocumentGeometry(props.rightToLeft) {
                                EditableParagraph(
                                    value = vm.fields[index] ?: remember(block) { TextFieldValue(WordRichText.toAnnotated(block.runs)) },
                                    props = props,
                                    highlights = findHighlights(vm, index, colors),
                                    scale = zoom.scale,
                                    onChange = { vm.onValueChange(index, it) },
                                    onFocus = { vm.setFocus(index) },
                                    spell = vm.spell,
                                )
                            }
                        }
                        is WordDocument.TableBlock -> {
                            TablePreviewCard(
                                block = block,
                                table = vm.tableStates[index] ?: remember(block) { WordDocument.TableEdit.of(block.rows) },
                                findMark = tableMark(vm, index),
                                scale = zoom.scale,
                                onEditTable = { vm.openTableEditor(index) },
                            )
                        }
                        is WordDocument.ImageBlock -> {
                            ImageView(block, zoom.scale)
                        }
                        WordDocument.OpaqueBlock -> Unit
                    }
                }
            }
            item(key = "paper_footer") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(bottomStart = KernRadius.base, bottomEnd = KernRadius.base))
                        .background(if (colors.dark) colors.raised else colors.surface)
                        .border(
                            1.dp,
                            colors.borderSoft,
                            RoundedCornerShape(bottomStart = KernRadius.base, bottomEnd = KernRadius.base),
                        )
                        .padding(bottom = 28.dp, start = PAPER_SIDE, end = PAPER_SIDE),
                ) {
                    Spacer(Modifier.height(16.dp))
                }
                Text(
                    listOf(
                        pluralStringResource(R.plurals.word_status_blocks, vm.blocks.size, vm.blocks.size),
                        pluralStringResource(R.plurals.word_status_words, vm.totalWordCount, vm.totalWordCount),
                        pluralStringResource(R.plurals.word_status_chars, vm.totalCharCount, vm.totalCharCount),
                    ).joinToString(" \u00b7 "),
                    style = KernType.caption,
                    color = colors.textMid,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 24.dp),
                )
            }
        }
        if (zoom.scale != 1f) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(KernRadius.innerSmall))
                    .background(colors.sunken)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(stringResource(R.string.common_zoom_percent, (zoom.scale * 100).roundToInt()), style = KernType.meta, color = hue)
            }
        }
    }
}

/** How far the text sits in from the side of the paper. */
private val PAPER_SIDE = 26.dp

private val PreviewColumnWidth = 100.dp
/** The narrowest a column of the table editor is drawn; a wider table scrolls. */
private val SheetColumnWidth = 110.dp

internal const val TABLE_MATRIX_TAG = "tableMatrix"

/** A revealed match lands this fraction of the viewport (1 / divisor) below the top. */
private const val MATCH_SCROLL_DIVISOR = 4

/**
 * Paints the find matches in paragraph [index] without touching its value, so what
 * the user types never picks the highlight up.
 */
private fun findHighlights(vm: WordEditorViewModel, index: Int, colors: KernColorScheme): VisualTransformation {
    val current = vm.currentMatch
    val ranges = vm.search.inGroup(index).filter { !it.key.isCell }
    if (ranges.isEmpty()) return VisualTransformation.None
    val matchStyle = FindHighlight.matchStyle(colors)
    val currentStyle = FindHighlight.currentStyle(colors)
    return VisualTransformation { text ->
        val painted = buildAnnotatedString {
            append(text)
            for (m in ranges) {
                if (m.match.end <= text.length) addStyle(if (m == current) currentStyle else matchStyle, m.match.start, m.match.end)
            }
        }
        TransformedText(painted, OffsetMapping.Identity)
    }
}

/** A table's whole card is tinted while one of its cells matches; its cells are edited in the table sheet. */
private fun tableMark(vm: WordEditorViewModel, index: Int): FindMark = when {
    vm.currentMatch?.key?.let { it.block == index && it.isCell } == true -> FindMark.CURRENT
    vm.search.inGroup(index).any { it.key.isCell } -> FindMark.MATCH
    else -> FindMark.NONE
}

private data class KindMetrics(val size: TextUnit, val weight: FontWeight, val lineHeight: TextUnit)

private fun metricsFor(kind: WordDocument.Kind): KindMetrics = when (kind) {
    WordDocument.Kind.TITLE -> KindMetrics(26.sp, FontWeight.Bold, 32.sp)
    WordDocument.Kind.HEADING1 -> KindMetrics(22.sp, FontWeight.Bold, 28.sp)
    WordDocument.Kind.HEADING2 -> KindMetrics(18.sp, FontWeight.SemiBold, 24.sp)
    WordDocument.Kind.BODY -> KindMetrics(15.sp, FontWeight.Normal, 24.sp)
}

private fun mapTextAlign(align: WordDocument.Align): TextAlign = when (align) {
    WordDocument.Align.START -> TextAlign.Start
    WordDocument.Align.CENTER -> TextAlign.Center
    WordDocument.Align.END -> TextAlign.End
    WordDocument.Align.JUSTIFY -> TextAlign.Justify
}

/** Draws note references as marks, then applies [highlights]; offsets are unchanged by the marks. */
private fun noteMarks(color: Color, highlights: VisualTransformation = VisualTransformation.None) =
    VisualTransformation { highlights.filter(WordRichText.showNoteMarks(it, color)) }

private fun directionOf(rightToLeft: Boolean): TextDirection = if (rightToLeft) TextDirection.Rtl else TextDirection.Ltr

/** One paragraph, laid out inside [DocumentGeometry] in its own direction: start is its leading side. */
@Composable
private fun EditableParagraph(
    value: TextFieldValue,
    props: WordDocument.ParaProps,
    highlights: VisualTransformation,
    scale: Float,
    onChange: (TextFieldValue) -> Unit,
    onFocus: () -> Unit,
    spell: SpellSession,
) {
    val colors = KernTheme.colors
    val m = metricsFor(props.kind)
    val indentPadding = (props.indentTwips / 20).dp.coerceAtMost(120.dp) * scale

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indentPadding)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (props.listType == WordDocument.ListType.BULLET) {
            Text("• ", style = TextStyle(fontFamily = OutfitFamily, fontSize = m.size * scale, color = colors.accent), modifier = Modifier.padding(end = 4.dp))
        } else if (props.listType == WordDocument.ListType.NUMBER) {
            Text("1. ", style = TextStyle(fontFamily = OutfitFamily, fontSize = m.size * scale, color = colors.accent), modifier = Modifier.padding(end = 4.dp))
        }
        val marks = rememberMarks(spell, value.text)
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        var focused by remember { mutableStateOf(false) }
        PickAtCaret(spell, marks, focused, value.selection)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            visualTransformation = noteMarks(colors.accent, highlights),
            onTextLayout = { layout = it },
            textStyle = TextStyle(
                fontFamily = OutfitFamily,
                fontSize = m.size * scale,
                fontWeight = m.weight,
                color = colors.text,
                lineHeight = m.lineHeight * scale,
                textAlign = mapTextAlign(props.align),
                textDirection = directionOf(props.rightToLeft),
            ),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier
                .weight(1f)
                .underlined(marks, { layout }, colors.danger)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocus()
                },
        )
    }
}

@Composable
private fun TablePreviewCard(
    block: WordDocument.TableBlock,
    table: WordDocument.TableEdit,
    scale: Float,
    onEditTable: () -> Unit,
    findMark: FindMark = FindMark.NONE,
) {
    val colors = KernTheme.colors
    val rows = table.rows
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(KernRadius.innerSmall))
            .background(colors.sunken)
            .background(
                when (findMark) {
                    FindMark.NONE -> Color.Transparent
                    FindMark.MATCH -> FindHighlight.match(colors)
                    FindMark.CURRENT -> FindHighlight.current(colors)
                },
            )
            .border(1.dp, colors.borderSoft, RoundedCornerShape(KernRadius.innerSmall))
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(
                    R.string.word_table_summary,
                    pluralStringResource(R.plurals.word_table_rows, rows.size, rows.size),
                    block.columnCount(table).let { pluralStringResource(R.plurals.word_table_cols, it, it) },
                ),
                style = KernType.meta,
                color = colors.textMid,
            )
            ToolbarButton(
                icon = KernIcons.Table,
                contentDescription = stringResource(R.string.word_table_edit),
                onClick = onEditTable,
                label = stringResource(R.string.word_table_edit),
            )
        }
        DocumentGeometry(block.rightToLeft) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                Column(
                    Modifier
                        .clip(RoundedCornerShape(KernRadius.innerSmall))
                        .border(0.5.dp, colors.borderSoft, RoundedCornerShape(KernRadius.innerSmall)),
                ) {
                    rows.take(6).forEachIndexed { r, row ->
                        Row {
                            Spacer(Modifier.width(PreviewColumnWidth * block.columnsBefore(table, r)))
                            row.forEachIndexed { c, cell ->
                                Box(
                                    Modifier
                                        .width(PreviewColumnWidth * block.spanOf(table, r, c))
                                        .border(0.5.dp, colors.borderSoft)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = WordRichText.showNoteMarks(AnnotatedString(cell.ifBlank { "-" }), colors.accent),
                                        style = TextStyle(
                                            fontFamily = OutfitFamily,
                                            fontSize = 13.sp * scale,
                                            color = if (cell.isBlank()) colors.textDim else colors.text,
                                            textDirection = directionOf(block.isCellRightToLeft(table, r, c)),
                                        ),
                                        maxLines = 1,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                    if (rows.size > 6) {
                        AppDirection {
                            Box(Modifier.padding(6.dp)) {
                                Text(pluralStringResource(R.plurals.word_table_more_rows, rows.size - 6, rows.size - 6), style = KernType.caption, color = colors.textDim)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TableEditorSheet(
    vm: WordEditorViewModel,
    onDismiss: () -> Unit,
) {
    val colors = KernTheme.colors
    val grid = vm.activeTableData
    val selectedRow = vm.activeSelectedRow.coerceIn(0, (grid.size - 1).coerceAtLeast(0))
    val selectedCol = vm.activeSelectedCol.coerceIn(0, ((grid.getOrNull(selectedRow)?.size ?: 1) - 1).coerceAtLeast(0))
    val activeCellText = grid.getOrNull(selectedRow)?.getOrNull(selectedCol) ?: ""

    KernBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.word_table_editor_title, grid.size, vm.activeColumnCount),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp),
        ) {
            // Active Cell Input Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(KernRadius.innerSmall))
                    .background(colors.sunken)
                    .border(1.dp, colors.borderSoft, RoundedCornerShape(KernRadius.innerSmall))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(KernRadius.innerSmall))
                        .background(colors.accentSoft)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        stringResource(R.string.word_cell_ref, selectedRow + 1, vm.activeColumnOf(selectedRow, selectedCol) + 1),
                        style = KernType.meta,
                        color = colors.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                BasicTextField(
                    value = activeCellText,
                    readOnly = vm.activeCellReadOnly,
                    onValueChange = { vm.updateActiveTableCell(selectedRow, selectedCol, it) },
                    textStyle = TextStyle(
                        fontFamily = OutfitFamily,
                        fontSize = 14.sp,
                        color = colors.text,
                        textDirection = directionOf(vm.isActiveCellRightToLeft(selectedRow, selectedCol)),
                    ),
                    cursorBrush = SolidColor(colors.accent),
                    visualTransformation = noteMarks(colors.accent),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (activeCellText.isEmpty()) {
                            Text(stringResource(R.string.word_cell_hint), color = colors.textDim, fontSize = 14.sp)
                        }
                        inner()
                    },
                )
            }

            // Table Action Controls Toolbar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolbarButton(KernIcons.Plus, stringResource(R.string.word_row_above_desc), onClick = { vm.insertTableRow(selectedRow) }, label = stringResource(R.string.word_row_above_label), enabled = vm.canInsertTableRow(selectedRow))
                    ToolbarButton(KernIcons.Plus, stringResource(R.string.word_row_below_desc), onClick = { vm.insertTableRow(selectedRow + 1) }, label = stringResource(R.string.word_row_below_label), enabled = vm.canInsertTableRow(selectedRow + 1))
                    if (grid.size > 1) {
                        ToolbarButton(KernIcons.Trash, stringResource(R.string.word_row_delete_desc), onClick = { vm.deleteTableRow(selectedRow) }, label = stringResource(R.string.word_row_delete_label), enabled = vm.canDeleteTableRow(selectedRow))
                    }
                    ToolbarSeparator()
                    ToolbarButton(KernIcons.Plus, stringResource(R.string.word_col_left_desc), onClick = { vm.insertTableColumn(if (vm.activeTableRightToLeft) selectedCol + 1 else selectedCol) }, label = stringResource(R.string.word_col_left_label), enabled = vm.canInsertTableColumn(if (vm.activeTableRightToLeft) selectedCol + 1 else selectedCol))
                    ToolbarButton(KernIcons.Plus, stringResource(R.string.word_col_right_desc), onClick = { vm.insertTableColumn(if (vm.activeTableRightToLeft) selectedCol else selectedCol + 1) }, label = stringResource(R.string.word_col_right_label), enabled = vm.canInsertTableColumn(if (vm.activeTableRightToLeft) selectedCol else selectedCol + 1))
                    if ((grid.firstOrNull()?.size ?: 0) > 1) {
                        ToolbarButton(KernIcons.Trash, stringResource(R.string.word_col_delete_desc), onClick = { vm.deleteTableColumn(selectedCol) }, label = stringResource(R.string.word_col_delete_label), enabled = vm.canDeleteTableColumn(selectedCol))
                    }
                }
            }

            if (vm.activeColumnsLocked) {
                Text(
                    stringResource(if (vm.activeRowsLocked) R.string.word_table_locked else R.string.word_table_columns_locked),
                    style = KernType.caption,
                    color = colors.textMid,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            val protectionNote = when {
                vm.activeCellReadOnly -> R.string.word_cell_protected
                vm.activeTableProtected -> R.string.word_table_protected
                else -> null
            }
            if (protectionNote != null) {
                Text(
                    stringResource(protectionNote),
                    style = KernType.caption,
                    color = colors.textMid,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            // 2D Scrollable Matrix of Selectable Tiles
            DocumentGeometry(vm.activeTableRightToLeft) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag(TABLE_MATRIX_TAG)
                        .clip(RoundedCornerShape(KernRadius.innerSmall))
                        .background(colors.sunken)
                        .border(1.dp, colors.borderSoft, RoundedCornerShape(KernRadius.innerSmall)),
                ) {
                    BoxWithConstraints {
                        // The columns share the box as the file shares its width among them.
                        val widths = shareWidths(vm.activeColumnWeights, constraints.maxWidth, with(LocalDensity.current) { SheetColumnWidth.roundToPx() })
                        fun widthOf(from: Int, count: Int) = widths.drop(from).take(count).sum()
                        Column(Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())) {
                            grid.forEachIndexed { r, row ->
                                Row {
                                    Spacer(Modifier.width(with(LocalDensity.current) { widthOf(0, vm.activeColumnsBefore(r)).toDp() }))
                                    row.forEachIndexed { c, cell ->
                                        val isSelected = r == selectedRow && c == selectedCol
                                        Box(
                                            modifier = Modifier
                                                .width(with(LocalDensity.current) { widthOf(vm.activeColumnOf(r, c), vm.activeCellSpan(r, c)).toDp() })
                                                .heightIn(min = 44.dp)
                                                .border(
                                                    width = if (isSelected) 2.dp else 0.5.dp,
                                                    color = if (isSelected) colors.accent else colors.borderSoft,
                                                )
                                                .background(if (isSelected) colors.accentSoft.copy(alpha = 0.35f) else colors.surface)
                                                .clickable {
                                                    vm.activeSelectedRow = r
                                                    vm.activeSelectedCol = c
                                                }
                                                .padding(8.dp),
                                            contentAlignment = Alignment.CenterStart,
                                        ) {
                                            Text(
                                                text = WordRichText.showNoteMarks(AnnotatedString(cell.ifBlank { "-" }), colors.accent),
                                                style = TextStyle(
                                                    fontFamily = OutfitFamily,
                                                    fontSize = 13.sp,
                                                    color = if (isSelected) colors.accent else if (cell.isBlank()) colors.textDim else colors.text,
                                                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                                    textDirection = directionOf(vm.isActiveCellRightToLeft(r, c)),
                                                ),
                                                maxLines = 2,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Done Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                ToolbarButton(
                    icon = KernIcons.Check,
                    contentDescription = stringResource(R.string.word_table_done_desc),
                    onClick = vm::saveTableEditor,
                    label = stringResource(R.string.word_table_done_label),
                    active = true,
                )
            }
        }
    }
}

@Composable
private fun ImageView(block: WordDocument.ImageBlock, scale: Float) {
    val size = remember(block.bytes) { PictureCache.sizeOf(block.bytes) } ?: return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        DecodedPicture(
            bytes = block.bytes,
            size = size,
            contentDescription = block.fileName ?: stringResource(R.string.word_image_fallback),
            modifier = Modifier
                .clip(RoundedCornerShape(KernRadius.innerSmall))
                .heightIn(max = (260 * scale).dp),
        )
    }
}

@Composable
private fun WordSizePicker(current: Float?, onPick: (Float?) -> Unit, onDismiss: () -> Unit) {
    val colors = KernTheme.colors
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.word_font_size)) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            OptionRow(stringResource(R.string.word_size_default), selected = current == null, onClick = { onPick(null) })
            FontSizes.forEach { pt ->
                OptionRow(stringResource(R.string.fmt_font_size_pt, pt.roundToInt()), selected = current == pt, onClick = { onPick(pt) })
            }
        }
    }
}

@Composable
private fun WordStylePicker(current: WordDocument.Kind, onPick: (WordDocument.Kind) -> Unit, onDismiss: () -> Unit) {
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.word_paragraph_style)) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            OptionRow(stringResource(R.string.word_kind_title), selected = current == WordDocument.Kind.TITLE, onClick = { onPick(WordDocument.Kind.TITLE) })
            OptionRow(stringResource(R.string.word_style_h1), selected = current == WordDocument.Kind.HEADING1, onClick = { onPick(WordDocument.Kind.HEADING1) })
            OptionRow(stringResource(R.string.word_style_h2), selected = current == WordDocument.Kind.HEADING2, onClick = { onPick(WordDocument.Kind.HEADING2) })
            OptionRow(stringResource(R.string.word_style_body), selected = current == WordDocument.Kind.BODY, onClick = { onPick(WordDocument.Kind.BODY) })
        }
    }
}

@Composable
private fun WordAlignPicker(props: WordDocument.ParaProps, onPick: (WordDocument.Align) -> Unit, onDismiss: () -> Unit) {
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.word_align_title)) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            OptionRow(stringResource(R.string.word_align_left), selected = props.align == props.leftAlign, onClick = { onPick(props.leftAlign) })
            OptionRow(stringResource(R.string.word_align_center), selected = props.align == WordDocument.Align.CENTER, onClick = { onPick(WordDocument.Align.CENTER) })
            OptionRow(stringResource(R.string.word_align_right), selected = props.align == props.rightAlign, onClick = { onPick(props.rightAlign) })
            OptionRow(stringResource(R.string.word_align_justify), selected = props.align == WordDocument.Align.JUSTIFY, onClick = { onPick(WordDocument.Align.JUSTIFY) })
        }
    }
}
