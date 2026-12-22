package dev.kern.shared.ui

import android.net.Uri
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import dev.kern.shared.CellMerge
import dev.kern.shared.find.FindMark
import dev.kern.shared.find.GridFindTarget
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.theme.OutfitFamily
import dev.kern.shared.theme.PlexMonoFamily
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import dev.kern.R
import androidx.compose.ui.res.stringResource
import dev.kern.i18n.uiText
import dev.kern.i18n.UiText
import dev.kern.i18n.asString

private val CellWidth = 108.dp
private val CellHeight = 40.dp
private val GutterWidth = 52.dp
private val HeaderHeight = 36.dp

/** How far in from the top-left edge a revealed cell lands, as a fraction of the viewport. */
private const val REVEAL_MARGIN_FRACTION = 0.25f

/** Spreadsheet-style column label for a zero-based index: 0 -> A, 25 -> Z, 26 -> AA. */
fun spreadsheetColumnLabel(index: Int): String {
    var i = index
    val sb = StringBuilder()
    while (i >= 0) {
        sb.insert(0, 'A' + (i % 26))
        i = i / 26 - 1
    }
    return sb.toString()
}

/**
 * Shared editor UI for the grid-based formats (CSV, Excel): a titled top bar with
 * save state, a cell-reference/value bar, a scrollable grid with a frozen header
 * row and row gutter, and add row/column actions. The host wires its ViewModel via
 * the callbacks; this composable owns no format-specific logic.
 *
 * @param onSave invoked with a result callback (success via snackbar, error via dialog).
 * @param onExportToUri invoked with the chosen Save-as URI and a result callback.
 * @param rightToLeft the first column is the rightmost one.
 * @param places keeps the sheet and the cell at the top left; none for a grid that always opens at its start.
 * @param cellRightToLeft the reading order a cell states, or null for one that goes by its text.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GridEditorScreen(
    title: String,
    dirty: Boolean,
    loading: Boolean,
    error: UiText?,
    hue: Color,
    rows: List<List<String>>,
    selectedRow: Int,
    selectedCol: Int,
    selectedValue: String,
    onSelect: (row: Int, col: Int) -> Unit,
    onEditSelected: (String) -> Unit,
    onSave: (onResult: (Boolean, UiText?) -> Unit) -> Unit,
    exportMimeType: String,
    exportFileName: String,
    onExportToUri: (Uri, onResult: (Boolean, UiText?) -> Unit) -> Unit,
    onAddRow: () -> Unit,
    onAddColumn: () -> Unit,
    sheetNames: List<String> = emptyList(),
    currentSheet: Int = 0,
    onSelectSheet: (Int) -> Unit = {},
    mergedRegions: List<CellMerge> = emptyList(),
    colWidths: Map<Int, Float> = emptyMap(),
    rowHeights: Map<Int, Float> = emptyMap(),
    onResizeColumn: (Int, Float) -> Unit = { _, _ -> },
    onResizeRow: (Int, Float) -> Unit = { _, _ -> },
    onAutoResizeColumn: (Int) -> Unit = {},
    onAutoResizeRow: (Int) -> Unit = {},
    find: GridFindTarget? = null,
    rightToLeft: Boolean = false,
    cellRightToLeft: (row: Int, col: Int) -> Boolean? = { _, _ -> null },
    selectedIsFormula: Boolean = false,
    places: PlaceKeeper? = null,
) {
    val directionOf: (Int, Int) -> TextDirection = { r, c -> cellDirection(cellRightToLeft(r, c), rightToLeft) }
    UnsavedChangesGuard(dirty)
    val snackbar = remember { SnackbarHostState() }
    var errorDialog by remember { mutableStateOf<Pair<UiText, UiText>?>(null) }
    val scope = rememberCoroutineScope()
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val zoom = rememberZoomState()
    val exportedText = stringResource(R.string.editor_exported)
    val savedText = stringResource(R.string.editor_saved)

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(exportMimeType),
    ) { uri ->
        if (uri != null) {
            onExportToUri(uri) { ok, msg ->
                if (ok) scope.launch { snackbar.showSnackbar(exportedText) }
                else errorDialog = uiText(R.string.editor_export_failed) to (msg ?: uiText(R.string.editor_unknown_error))
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = KernTheme.colors.bg,
        // Not the camera cutout: the grid uses the full width.
        contentWindowInsets = WindowInsets.systemBars,
        topBar = {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))) {
            KernTopBar(
                title = title,
                monoTitle = true,
                formatColor = hue,
                subtitle = stringResource(if (dirty) R.string.editor_unsaved_changes else R.string.editor_saved_on_device),
                subtitleColor = if (dirty) KernTheme.colors.accent else null,
                onBack = { backDispatcher?.onBackPressed() },
                actions = {
                    find?.let { FindButton(it) }
                    KernIconButton(
                        KernIcons.Save,
                        stringResource(R.string.editor_save),
                        onClick = {
                            onSave { ok, msg ->
                                if (ok) scope.launch { snackbar.showSnackbar(savedText) }
                                else errorDialog = uiText(R.string.editor_save_failed) to (msg ?: uiText(R.string.editor_read_only))
                            }
                        },
                        enabled = dirty,
                        tint = if (dirty) KernTheme.colors.accent else null,
                    )
                    KernIconButton(KernIcons.Download, stringResource(R.string.editor_export_copy), onClick = { exportLauncher.launch(exportFileName) })
                },
            )
            find?.let { FindBar(it) }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = KernTheme.colors.accent)
                error != null -> Text(
                    text = error.asString(),
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = maxOf(24.dp, cutoutSide()), vertical = 24.dp),
                    color = KernTheme.colors.danger,
                )
                else -> Column(Modifier.fillMaxSize()) {
                    val revealKey = find?.find?.revision ?: 0
                    LaunchedEffect(revealKey) {
                        val cell = find?.currentCell ?: return@LaunchedEffect
                        if (cell.sheet != currentSheet) onSelectSheet(cell.sheet)
                        onSelect(cell.row, cell.col)
                    }
                    val revealCell = find?.currentCell?.takeIf { it.sheet == currentSheet }?.let { it.row to it.col }
                    val markOf: (Int, Int) -> FindMark = { r, c -> find?.cellMark(currentSheet, r, c) ?: FindMark.NONE }
                    if (sheetNames.size > 1) SheetBar(sheetNames, currentSheet, onSelectSheet, hue)
                    CellReferenceBar(rows.isNotEmpty(), selectedRow, selectedCol, selectedValue, hue, onEditSelected, directionOf(selectedRow, selectedCol), selectedIsFormula)
                    Box(Modifier.weight(1f).pinchZoom(zoom)) {
                        Grid(rows, selectedRow, selectedCol, hue, onSelect, zoom.scale, currentSheet, mergedRegions, colWidths, rowHeights, onResizeColumn, onResizeRow, onAutoResizeColumn, onAutoResizeRow, Modifier.fillMaxSize(), markOf, revealKey, revealCell, rightToLeft, directionOf, places)
                        if (zoom.scale != 1f) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .background(KernTheme.colors.sunken, RoundedCornerShape(KernRadius.innerSmall))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(stringResource(R.string.common_zoom_percent, (zoom.scale * 100).roundToInt()), style = KernType.meta, color = hue)
                            }
                        }
                    }
                    EditorToolbar {
                        ToolbarButton(KernIcons.Undo, stringResource(R.string.common_undo), onClick = {}, enabled = false)
                        ToolbarButton(KernIcons.Redo, stringResource(R.string.common_redo), onClick = {}, enabled = false)
                        ToolbarSeparator()
                        ToolbarButton(KernIcons.Plus, stringResource(R.string.grid_insert_row), onClick = onAddRow, label = stringResource(R.string.grid_row_label))
                        ToolbarButton(KernIcons.Plus, stringResource(R.string.grid_insert_column), onClick = onAddColumn, label = stringResource(R.string.grid_col_label))
                        ToolbarSeparator()
                        ToolbarButton(KernIcons.Sort, stringResource(R.string.grid_sort), onClick = {}, enabled = false)
                        ToolbarButton(KernIcons.Filter, stringResource(R.string.grid_filter), onClick = {}, enabled = false)
                    }
                }
            }
        }
    }

    errorDialog?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { errorDialog = null },
            title = { Text(title.asString()) },
            text = { Text(body.asString()) },
            confirmButton = { TextButton(onClick = { errorDialog = null }) { Text(stringResource(R.string.common_ok)) } },
        )
    }
}

/** A cell whose text has no letters to go by, such as a number, reads the way its sheet runs. */
private fun cellDirection(stated: Boolean?, sheetRightToLeft: Boolean): TextDirection = when (stated) {
    true -> TextDirection.Rtl
    false -> TextDirection.Ltr
    null -> if (sheetRightToLeft) TextDirection.ContentOrRtl else TextDirection.ContentOrLtr
}

@Composable
private fun SheetBar(names: List<String>, current: Int, onSelect: (Int) -> Unit, hue: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        names.forEachIndexed { i, name ->
            val selected = i == current
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(KernRadius.innerSmall))
                    .background(if (selected) hue.copy(alpha = if (KernTheme.colors.dark) 0.2f else 0.13f) else KernTheme.colors.sunken)
                    .clickable { onSelect(i) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = name,
                    color = if (selected) hue else KernTheme.colors.textMid,
                    style = KernType.chip.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CellReferenceBar(
    hasCells: Boolean,
    selectedRow: Int,
    selectedCol: Int,
    value: String,
    hue: Color,
    onEditSelected: (String) -> Unit,
    direction: TextDirection,
    isFormula: Boolean,
) {
    val colors = KernTheme.colors
    val ref = if (hasCells) "${spreadsheetColumnLabel(selectedCol)}${selectedRow + 1}" else "-"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .padding(horizontal = KernTheme.density.screenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(KernRadius.innerSmall))
                .background(colors.sunken)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(ref, style = KernType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = colors.accent)
        }
        Text("=", style = KernType.meta.copy(fontSize = 13.sp), color = colors.textDim)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(stringResource(R.string.grid_empty_cell), style = KernType.meta.copy(fontSize = 13.sp), color = colors.textDim)
            }
            BasicTextField(
                value = value,
                onValueChange = onEditSelected,
                enabled = hasCells,
                readOnly = isFormula,
                singleLine = true,
                textStyle = KernType.meta.copy(fontSize = 13.sp, color = colors.text, textDirection = direction),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (isFormula) {
        Text(
            stringResource(R.string.grid_formula_read_only),
            style = KernType.meta,
            color = colors.textDim,
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bg)
                .padding(start = KernTheme.density.screenPadding, end = KernTheme.density.screenPadding, bottom = 8.dp),
        )
    }
}

@Composable
private fun Grid(
    rows: List<List<String>>,
    selectedRow: Int,
    selectedCol: Int,
    hue: Color,
    onSelect: (Int, Int) -> Unit,
    scale: Float,
    currentSheet: Int = 0,
    mergedRegions: List<CellMerge> = emptyList(),
    colWidths: Map<Int, Float> = emptyMap(),
    rowHeights: Map<Int, Float> = emptyMap(),
    onResizeColumn: (Int, Float) -> Unit = { _, _ -> },
    onResizeRow: (Int, Float) -> Unit = { _, _ -> },
    onAutoResizeColumn: (Int) -> Unit = {},
    onAutoResizeRow: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    markOf: (Int, Int) -> FindMark = { _, _ -> FindMark.NONE },
    revealKey: Int = 0,
    revealCell: Pair<Int, Int>? = null,
    rightToLeft: Boolean = false,
    directionOf: (Int, Int) -> TextDirection = { _, _ -> TextDirection.ContentOrLtr },
    places: PlaceKeeper? = null,
) {
    // Column offsets and the sideways scroll count from the first column's side. A finger moves in
    // screen pixels, so its sideways travel is turned to count the same way.
    val towardsLaterColumns = if (rightToLeft) -1f else 1f
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val flingSpec = remember { exponentialDecay<Float>() }

    val numRows = rows.size
    val columns = rows.firstOrNull()?.size ?: 1

    val cellW = CellWidth * scale
    val cellH = CellHeight * scale
    val gutterW = GutterWidth * scale
    val headerH = HeaderHeight * scale
    val cellFont = (13 * scale).sp
    val headerFont = (12 * scale).sp
    val gutterFont = (11 * scale).sp

    val defaultColWPx = remember(cellW, density) { with(density) { cellW.roundToPx() } }
    val defaultRowHPx = remember(cellH, density) { with(density) { cellH.roundToPx() } }
    val gutterWPx = remember(gutterW, density) { with(density) { gutterW.roundToPx() } }

    val customColWidthsPx = remember(colWidths, scale, density) {
        colWidths.mapValues { with(density) { (it.value * scale).dp.roundToPx() } }
    }
    val customRowHeightsPx = remember(rowHeights, scale, density) {
        rowHeights.mapValues { with(density) { (it.value * scale).dp.roundToPx() } }
    }

    val colAxis = remember(columns, defaultColWPx, customColWidthsPx) { GridAxis(columns, defaultColWPx, customColWidthsPx) }
    val rowAxis = remember(numRows, defaultRowHPx, customRowHeightsPx) { GridAxis(numRows, defaultRowHPx, customRowHeightsPx) }

    var hScrollPx by remember { mutableIntStateOf(0) }
    var vScrollPx by remember { mutableIntStateOf(0) }
    var verticalFling by remember { mutableStateOf<Job?>(null) }
    var activeCol by remember { mutableStateOf<Int?>(null) }
    var activeRow by remember { mutableStateOf<Int?>(null) }

    val handleSelect = { r: Int, c: Int ->
        activeCol = null
        activeRow = null
        onSelect(r, c)
    }

    // A cell's slot keeps its content lambda while the cell stays on screen, so a scroll frame only
    // places the cells again. The lambda reads what it shows through this state, and a change to it
    // recomposes the cells on screen.
    val cellInputs = rememberUpdatedState(CellInputs(rows, selectedRow, selectedCol, hue, cellFont, markOf, directionOf, handleSelect))
    val cellSlots = remember(mergedRegions) { CellSlots() }

    Column(modifier) {
        DocumentGeometry(rightToLeft) {
            // Frozen column-header row
            Row {
                Tile("", gutterW, headerH, headerFont, hue, selected = false)
                BoxWithConstraints(Modifier.weight(1f).height(headerH).clipToBounds()) {
                    val vpW = constraints.maxWidth
                    // The scroll is read here only to find which columns show, which changes when a column
                    // edge passes, and in placement, so a scroll frame moves the tiles without recomposing them.
                    val shownCols by remember(colAxis, vpW) { derivedStateOf { colAxis.visible(hScrollPx, vpW) } }
                    for (c in shownCols) {
                        key(c) {
                            val cWPx = colAxis.size(c)
                            val cW = if (c in customColWidthsPx) with(density) { cWPx.toDp() } else cellW
                            Box(Modifier.offset { IntOffset(colAxis.offset(c) - hScrollPx, 0) }.clickable {
                                activeCol = c
                                activeRow = null
                            }) {
                                Tile(spreadsheetColumnLabel(c), cW, headerH, headerFont, hue, c == activeCol || (activeCol == null && c == selectedCol))
                            }
                            if (c == activeCol) {
                                val dividerWidthPx = with(density) { 48.dp.roundToPx() }
                                // The drag gesture outlives the composition that started it, so it reads the size through
                                // state: a drag starts from the size the cell has now.
                                val latestWidthPx by rememberUpdatedState(cWPx)
                                var lastClickTime by remember { mutableStateOf(0L) }
                                Box(
                                    Modifier
                                        .zIndex(1f)
                                        .offset { IntOffset(colAxis.offset(c) - hScrollPx + cWPx - dividerWidthPx / 2, 0) }
                                        .size(48.dp, headerH)
                                        .pointerInput(c, "tap") {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    val down = awaitFirstDown(requireUnconsumed = false)
                                                    val up = waitForUpOrCancellation()
                                                    if (up != null && (up.uptimeMillis - down.uptimeMillis) < 200) {
                                                        if (up.uptimeMillis - lastClickTime < 300) {
                                                            onAutoResizeColumn(c)
                                                        }
                                                        lastClickTime = up.uptimeMillis
                                                    }
                                                }
                                            }
                                        }
                                        .pointerInput(c, "drag", rightToLeft) {
                                            var currentWidthPx = 0f
                                            detectDragGestures(
                                                onDragStart = { currentWidthPx = latestWidthPx.toFloat() },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    currentWidthPx += dragAmount.x * towardsLaterColumns
                                                    val newWidthDp = with(density) { currentWidthPx.toDp() }.value / scale
                                                    onResizeColumn(c, newWidthDp.coerceAtLeast(24f))
                                                }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        Modifier
                                            .size(20.dp, 20.dp)
                                            .background(hue, RoundedCornerShape(10.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("<|>", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Body: frozen row-gutter + 2D virtual cell area
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val vpW = constraints.maxWidth - gutterWPx
            val vpH = constraints.maxHeight
            val maxHScroll = (colAxis.end - vpW).coerceAtLeast(0)
            val maxVScroll = (rowAxis.end - vpH).coerceAtLeast(0)
            val currentMaxVScroll by rememberUpdatedState(maxVScroll)
            val currentRowAxis by rememberUpdatedState(rowAxis)
            val currentColAxis by rememberUpdatedState(colAxis)
            // Each sheet opens at its start (issue #3), but for the one the reader left, which opens
            // where it was.
            LaunchedEffect(currentSheet) {
                vScrollPx = rowAxis.offset(places?.index(PlaceKeeper.ROW, numRows) ?: 0).coerceAtMost(maxVScroll)
                hScrollPx = colAxis.offset(places?.index(PlaceKeeper.COLUMN, columns) ?: 0).coerceAtMost(maxHScroll)
                if (places == null) return@LaunchedEffect
                snapshotFlow { currentRowAxis.indexAt(vScrollPx) to currentColAxis.indexAt(hScrollPx) }.collect { (row, column) ->
                    // Once another sheet is chosen, the scroll still seen here is the last one's.
                    if (places[PlaceKeeper.SHEET] == currentSheet) places.note(PlaceKeeper.ROW to row, PlaceKeeper.COLUMN to column)
                }
            }
            // Brings the current find match into view; keyed on the sheet too, since
            // switching sheet resets the scroll first.
            LaunchedEffect(revealKey, currentSheet) {
                val (r, c) = revealCell ?: return@LaunchedEffect
                val x = colAxis.offset(c)
                val y = rowAxis.offset(r)
                if (x < hScrollPx || colAxis.offset(c + 1) > hScrollPx + vpW) {
                    hScrollPx = (x - (vpW * REVEAL_MARGIN_FRACTION).toInt()).coerceIn(0, maxHScroll)
                }
                if (y < vScrollPx || rowAxis.offset(r + 1) > vScrollPx + vpH) {
                    verticalFling?.cancel()
                    vScrollPx = (y - (vpH * REVEAL_MARGIN_FRACTION).toInt()).coerceIn(0, maxVScroll)
                }
            }
            val currentViewportH by rememberUpdatedState(vpH)
            val verticalTarget = remember {
                object : FastScrollTarget {
                    private val metrics
                        get() = FastScrollMath.PixelMetrics(vScrollPx, currentMaxVScroll, currentViewportH)
                    override val fraction get() = metrics.fraction
                    override val visibleFraction get() = metrics.visibleFraction
                    override val canScroll get() = metrics.canScroll
                    override fun scrollToFraction(fraction: Float) {
                        verticalFling?.cancel()
                        vScrollPx = metrics.offsetFor(fraction)
                    }
                }
            }
            DocumentGeometry(rightToLeft) {
                Row(Modifier.fillMaxSize()) {
                    // Frozen row-number gutter
                    Box(Modifier.width(gutterW).fillMaxHeight().clipToBounds()) {
                        // Read like the header's columns: which rows show, then the scroll in placement.
                        val shownRows by remember(rowAxis, vpH) { derivedStateOf { rowAxis.visible(vScrollPx, vpH) } }
                        for (r in shownRows) {
                            key(r) {
                                val rHPx = rowAxis.size(r)
                                val rH = if (r in customRowHeightsPx) with(density) { rHPx.toDp() } else cellH
                                Box(Modifier.offset { IntOffset(0, rowAxis.offset(r) - vScrollPx) }.clickable {
                                    activeRow = r
                                    activeCol = null
                                }) {
                                    Tile((r + 1).toString(), gutterW, rH, gutterFont, hue, r == activeRow || (activeRow == null && r == selectedRow))
                                }
                                if (r == activeRow) {
                                    val dividerHeightPx = with(density) { 48.dp.roundToPx() }
                                    // The drag gesture outlives the composition that started it, so it reads the size through
                                    // state: a drag starts from the size the cell has now.
                                    val latestHeightPx by rememberUpdatedState(rHPx)
                                    var lastClickTime by remember { mutableStateOf(0L) }
                                    Box(
                                        Modifier
                                            .zIndex(1f)
                                            .offset { IntOffset(0, rowAxis.offset(r) - vScrollPx + rHPx - dividerHeightPx / 2) }
                                            .size(gutterW, 48.dp)
                                            .pointerInput(r, "tap") {
                                                awaitPointerEventScope {
                                                    while (true) {
                                                        val down = awaitFirstDown(requireUnconsumed = false)
                                                        val up = waitForUpOrCancellation()
                                                        if (up != null && (up.uptimeMillis - down.uptimeMillis) < 200) {
                                                            if (up.uptimeMillis - lastClickTime < 300) {
                                                                onAutoResizeRow(r)
                                                            }
                                                            lastClickTime = up.uptimeMillis
                                                        }
                                                    }
                                                }
                                            }
                                            .pointerInput(r, "drag") {
                                                var currentHeightPx = 0f
                                                detectDragGestures(
                                                    onDragStart = { currentHeightPx = latestHeightPx.toFloat() },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        currentHeightPx += dragAmount.y
                                                        val newHeightDp = with(density) { currentHeightPx.toDp() }.value / scale
                                                        onResizeRow(r, newHeightDp.coerceAtLeast(24f))
                                                    }
                                                )
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            Modifier
                                                .size(20.dp, 20.dp)
                                                .background(hue, RoundedCornerShape(10.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("↕", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // The fast scroll strip lies along one edge of its box: the left one in a right to left
                    // sheet, else the side the app's language reads to. The box holds the cells only, so the
                    // strip never covers the row numbers and their dividers.
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        val stripSide: @Composable (@Composable () -> Unit) -> Unit =
                            if (rightToLeft) { content -> DocumentGeometry(true, content) } else { content -> AppDirection(content) }
                        stripSide {
                            FastScrollBox(verticalTarget, hue, Modifier.fillMaxSize()) {
                                DocumentGeometry(rightToLeft) {
                                    // 2D virtual cell body: SubcomposeLayout places only visible cells (and
                                    // merged-region origins that overlap the viewport) at pixel coordinates.
                                    // Both scroll axes are driven by detectDragGestures so a single finger
                                    // drag moves H and V simultaneously, and fling runs per-axis via Animatable.
                                    SubcomposeLayout(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clipToBounds()
                                            .pointerInput(maxHScroll, maxVScroll, rightToLeft) {
                                                val velocityTracker = VelocityTracker()
                                                detectDragGestures(
                                                    onDragStart = { velocityTracker.resetTracking() },
                                                    onDragEnd = {
                                                        val v = velocityTracker.calculateVelocity()
                                                        coroutineScope.launch {
                                                            Animatable(hScrollPx.toFloat()).animateDecay(-v.x * towardsLaterColumns, flingSpec) {
                                                                hScrollPx = value.roundToInt().coerceIn(0, maxHScroll)
                                                            }
                                                        }
                                                        verticalFling = coroutineScope.launch {
                                                            Animatable(vScrollPx.toFloat()).animateDecay(-v.y, flingSpec) {
                                                                vScrollPx = value.roundToInt().coerceIn(0, maxVScroll)
                                                            }
                                                        }
                                                    },
                                                    onDrag = { change, delta ->
                                                        hScrollPx = (hScrollPx - (delta.x * towardsLaterColumns).roundToInt()).coerceIn(0, maxHScroll)
                                                        vScrollPx = (vScrollPx - delta.y.roundToInt()).coerceIn(0, maxVScroll)
                                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                        change.consume()
                                                    },
                                                )
                                            },
                                    ) { constraints ->
                                        val vpWPx = constraints.maxWidth
                                        val vpHPx = constraints.maxHeight
                                        val shownRows = rowAxis.visible(vScrollPx, vpHPx)
                                        val shownCols = colAxis.visible(hScrollPx, vpWPx)
                                        val merges = GridMerges(mergedRegions, shownRows, shownCols)

                                        val previous = cellSlots.shown
                                        val shown = HashMap<Long, @Composable () -> Unit>(previous.size)
                                        val placements = mutableListOf<Pair<Placeable, IntOffset>>()
                                        val renderedMerges = HashSet<Int>()

                                        fun place(row: Int, col: Int, merge: CellMerge?, width: Int, height: Int) {
                                            val slot = GridMerges.key(row, col)
                                            if (slot in shown) return
                                            val content = previous[slot] ?: cellContent(row, col, merge, cellInputs)
                                            shown[slot] = content
                                            val offset = IntOffset(colAxis.offset(col) - hScrollPx, rowAxis.offset(row) - vScrollPx)
                                            placements.add(subcompose(slot, content).first().measure(Constraints.fixed(width, height)) to offset)
                                        }

                                        fun place(merge: CellMerge) = place(
                                            merge.firstRow,
                                            merge.firstCol,
                                            merge,
                                            colAxis.offset(merge.lastCol + 1) - colAxis.offset(merge.firstCol),
                                            rowAxis.offset(merge.lastRow + 1) - rowAxis.offset(merge.firstRow),
                                        )

                                        // A merge origin takes the size of its whole region; the other cells of a
                                        // region are skipped, since the origin already covers them.
                                        for (r in shownRows) {
                                            for (c in shownCols) {
                                                val mi = merges.indexAt(r, c)
                                                if (mi < 0) {
                                                    place(r, c, null, colAxis.size(c), rowAxis.size(r))
                                                    continue
                                                }
                                                val merge = mergedRegions[mi]
                                                if (merge.isOrigin(r, c) && renderedMerges.add(mi)) place(merge)
                                            }
                                        }

                                        // A region whose origin lies outside the rows and columns on screen can still
                                        // reach into the viewport, so its origin is placed too.
                                        for (mi in merges.overlapping) {
                                            if (mi in renderedMerges) continue
                                            val merge = mergedRegions[mi]
                                            val xM = colAxis.offset(merge.firstCol)
                                            val yM = rowAxis.offset(merge.firstRow)
                                            if (xM >= hScrollPx + vpWPx || colAxis.offset(merge.lastCol + 1) <= hScrollPx) continue
                                            if (yM >= vScrollPx + vpHPx || rowAxis.offset(merge.lastRow + 1) <= vScrollPx) continue
                                            place(merge)
                                        }
                                        cellSlots.shown = shown

                                        layout(vpWPx, vpHPx) {
                                            placements.forEach { (placeable, offset) -> placeable.placeRelative(offset) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** What every cell on screen reads to draw itself. */
private class CellInputs(
    val rows: List<List<String>>,
    val selectedRow: Int,
    val selectedCol: Int,
    val hue: Color,
    val fontSize: TextUnit,
    val markOf: (Int, Int) -> FindMark,
    val directionOf: (Int, Int) -> TextDirection,
    val onSelect: (Int, Int) -> Unit,
)

/** The content lambda of every cell placed in the last measure, keyed by [GridMerges.key]. */
private class CellSlots {
    var shown = HashMap<Long, @Composable () -> Unit>()
}

private fun cellContent(row: Int, col: Int, merge: CellMerge?, inputs: State<CellInputs>): @Composable () -> Unit =
    { GridSlot(row, col, merge, inputs.value) }

/** The cell at [row], [col], covering [merge] when it is that region's origin. */
@Composable
private fun GridSlot(row: Int, col: Int, merge: CellMerge?, inputs: CellInputs) {
    val selected = if (merge != null) {
        inputs.selectedRow in merge.firstRow..merge.lastRow && inputs.selectedCol in merge.firstCol..merge.lastCol
    } else {
        row == inputs.selectedRow && col == inputs.selectedCol
    }
    GridCell(
        value = inputs.rows.getOrNull(row)?.getOrElse(col) { "" } ?: "",
        fontSize = inputs.fontSize,
        selected = selected,
        mark = inputs.markOf(row, col),
        hue = inputs.hue,
        isHeader = row == 0,
        direction = inputs.directionOf(row, col),
        onClick = { inputs.onSelect(row, col) },
    )
}

@Composable
private fun Tile(text: String, width: Dp, height: Dp, fontSize: TextUnit, hue: Color, selected: Boolean) {
    val colors = KernTheme.colors
    Box(
        modifier = Modifier
            .size(width, height)
            .background(if (selected) colors.accentSoft else colors.sunken)
            .border(0.5.dp, colors.borderSoft),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontFamily = PlexMonoFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = fontSize,
            color = if (selected) colors.accent else colors.textMid,
        )
    }
}

@Composable
private fun GridCell(
    value: String,
    fontSize: TextUnit,
    selected: Boolean,
    hue: Color,
    isHeader: Boolean,
    direction: TextDirection,
    onClick: () -> Unit,
    mark: FindMark = FindMark.NONE,
) {
    val colors = KernTheme.colors
    val findTint = when (mark) {
        FindMark.NONE -> Color.Transparent
        FindMark.MATCH -> FindHighlight.match(colors)
        FindMark.CURRENT -> FindHighlight.current(colors)
    }
    val bg = when {
        selected -> colors.accentSoft
        isHeader -> hue.copy(alpha = if (colors.dark) 0.20f else 0.13f)
        else -> colors.surface
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .background(findTint)
            .border(width = if (selected) 2.dp else 0.5.dp, color = if (selected) colors.accent else colors.borderSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            value,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = fontSize,
            fontFamily = if (isHeader) PlexMonoFamily else OutfitFamily,
            fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isHeader) hue else colors.text,
            style = LocalTextStyle.current.copy(textDirection = direction, textAlign = TextAlign.Start),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
