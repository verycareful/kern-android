package dev.kern.editors.pdf

import dev.kern.shared.spell.SpellBar
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import dev.kern.shared.DocumentFormat
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.ui.OpenLinkDialog
import dev.kern.shared.theme.KernColorScheme
import dev.kern.shared.ui.FindHighlight
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.place.followPlace
import dev.kern.shared.place.showPlace
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.theme.PlexMonoFamily
import dev.kern.shared.ui.FastScrollBox
import dev.kern.shared.ui.GoToPageDialog
import dev.kern.shared.ui.PageUnit
import dev.kern.shared.ui.rememberFastScrollTarget
import dev.kern.shared.ui.EditorChrome
import dev.kern.shared.ui.fileSizeText
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.pinchZoom
import dev.kern.shared.ui.KeepListUnderPinch
import dev.kern.shared.ui.PinchAnchor
import dev.kern.shared.ui.ZoomBadge
import dev.kern.shared.ui.pinchPreview
import dev.kern.shared.ui.rememberZoomState
import kotlin.math.roundToInt
import dev.kern.R
import androidx.compose.ui.res.stringResource
import dev.kern.i18n.asString
import dev.kern.i18n.UiText
import androidx.compose.ui.platform.LocalContext
import dev.kern.shared.ui.DocumentGeometry
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import dev.kern.shared.ui.ZoomState
import dev.kern.shared.ui.layout.Pager
import dev.kern.shared.ui.layout.SheetItem
import dev.kern.shared.ui.layout.Tool
import dev.kern.shared.ui.layout.onHeldPress
import dev.kern.shared.ui.layout.onPageTap
import dev.kern.shared.ui.layout.rememberHidingBars

/** Frames between the pages' heights being read and the list standing laid out at them. */
private const val PAGE_LAYOUT_FRAMES = 2

private const val PDF_MIME = "application/pdf"

/** How many pages past the last one on screen are drawn ahead; one before the first is too. */
private const val PREFETCH_AFTER = 2

private val PageVerticalGap = 12.dp

/**
 * PDF editor: paged, pinch-zoomable pages drawn by the kernkraft engine, with find,
 * marking, ink, notes, text editing and the page tools. Save appends the edits to the
 * file; Export writes a copy of the document as it stands.
 */
@Composable
fun PdfEditorScreen(
    filePath: String?,
    onOpenCopy: (Uri) -> Unit,
    vm: PdfEditorViewModel = viewModel(),
) {
    LaunchedEffect(filePath) { vm.start(filePath) }
    val hue = KernTheme.formatColor(DocumentFormat.PDF)

    // Held here because the tools, the page row and the pages all reach them.
    var toolsSheetOpen by remember { mutableStateOf(false) }
    var goToOpen by remember { mutableStateOf(false) }
    val zoom = rememberZoomState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val annotating = vm.annotateMode != PdfEditorViewModel.AnnotateMode.None
    val selecting = vm.selectedAnnotation != null && !annotating
    var textSelected by remember { mutableStateOf(false) }
    // Starting to mark drops any text selection.
    LaunchedEffect(annotating) { if (annotating) textSelected = false }
    val hiding = rememberHidingBars(held = annotating || selecting || textSelected || vm.find.isOpen)
    // While marking or with something chosen the pages stand between the bars, so that neither
    // the rows that open nor the keyboard cover any of a page.
    val bars = hiding.takeUnless { annotating || selecting }
    // A tap with nothing under it drops a text selection first, and otherwise hides or shows the bars.
    val pageTapped = { if (textSelected) textSelected = false else hiding.pageTapped() }

    val compactLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PDF_MIME),
    ) { uri -> if (uri != null) vm.saveCompactedTo(uri) }
    val copyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PDF_MIME),
    ) { uri -> vm.copyPicked(uri) }
    LaunchedEffect(vm.copyPickerRequest) { vm.copyPickerRequest?.let { copyLauncher.launch(it) } }
    val repairLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PDF_MIME),
    ) { uri -> if (uri != null) vm.saveRepairedCopy(uri) else vm.dismissRepairOffer() }
    LaunchedEffect(vm.openCopy) { vm.openCopy?.let { vm.consumeOpenCopy(); onOpenCopy(it) } }

    if (vm.repairOffer) {
        RepairedCopyDialog(
            onSave = { repairLauncher.launch(repairedCopyName(vm.fileName)) },
            onCancel = vm::dismissRepairOffer,
        )
    }

    vm.compactedCopy?.let { copy ->
        CompactedCopyDialog(
            copy = copy,
            busy = vm.editBusy,
            onSave = { compactLauncher.launch(compactedCopyName(vm.fileName)) },
            onCancel = vm::dismissCompactedCopy,
        )
    }

    vm.editWarning?.let { warning ->
        FirstEditDialog(
            warning = warning,
            onCopyFirst = vm::chooseCopyFirst,
            onWithoutCopy = vm::editWithoutCopy,
            onCancel = vm::cancelEdit,
        )
    }

    val top = listState.firstVisibleItemIndex
    val pages = Pager(
        counter = stringResource(R.string.pdf_page_indicator, top + 1, vm.pageCount),
        index = top,
        count = vm.pageCount,
        hue = hue,
        previousLabel = stringResource(R.string.pdf_previous_page),
        nextLabel = stringResource(R.string.pdf_next_page),
        goToLabel = stringResource(R.string.go_to_page_title),
        onStep = { page -> scope.launch { listState.animateScrollToItem(page) } },
        onGoTo = { goToOpen = true },
    )
    val compactedCopy = SheetItem(
        KernIcons.Save,
        stringResource(R.string.pdf_action_save_compacted),
        if (vm.editBusy) null else vm::makeCompactedCopy,
    )
    val picked: (@Composable () -> Unit)? = when {
        annotating -> ({ AnnotateBar(vm) })
        selecting -> ({ SelectionBar(vm) })
        else -> null
    }

    EditorChrome(
        title = vm.fileName.ifBlank { stringResource(R.string.format_pdf) },
        file = DocumentIo.fromRouteArgument(filePath),
        dirty = vm.dirty,
        loading = vm.loading,
        error = vm.error,
        hue = hue,
        onSave = vm::save,
        exportMimeType = PDF_MIME,
        exportFileName = vm.fileName.ifBlank { "export.pdf" },
        onExportToUri = vm::exportTo,
        find = vm,
        notices = { vm.leftOutNotice?.let { PdfLeftOutNotice(it) } },
        // A marked word of the text being typed comes before what else is picked.
        picked = vm.spell.picked?.takeIf { vm.textFieldOpen }?.let { word -> { SpellBar(vm.spell, word, vm::replaceWord) } } ?: picked,
        tools = pdfTools(
            vm,
            onPages = { toolsSheetOpen = true },
            onEditRepairedCopy = { repairLauncher.launch(repairedCopyName(vm.fileName)) },
        ),
        tabs = pages.takeIf { vm.pageCount > 0 && !vm.textFieldOpen },
        bars = bars,
        sheetItems = listOf(compactedCopy),
    ) { padding ->
        PdfPager(
            vm = vm,
            hue = hue,
            zoom = zoom,
            listState = listState,
            padding = padding,
            onPageTap = pageTapped,
            onTextHeld = { textSelected = true },
            toolsSheetOpen = toolsSheetOpen,
            onToolsSheetOpenChange = { toolsSheetOpen = it },
        )
    }

    if (goToOpen) {
        GoToPageDialog(
            unit = PageUnit.Page,
            current = listState.firstVisibleItemIndex,
            total = vm.pageCount,
            onDismiss = { goToOpen = false },
            onGo = { index ->
                listState.requestScrollToItem(index)
                goToOpen = false
            },
        )
    }
}

/**
 * The tools of a PDF: undo and redo, the marking and text tools, and then either the page tools
 * or, while marking, Done.
 */
@Composable
private fun pdfTools(vm: PdfEditorViewModel, onPages: () -> Unit, onEditRepairedCopy: () -> Unit): List<List<Tool>> {
    val mode = vm.annotateMode
    val annotating = mode != PdfEditorViewModel.AnnotateMode.None
    // A change of tool drops what is typed in an open field, so only the field's own buttons end it.
    val free = !vm.editBusy && !vm.textFieldOpen
    val history = listOf(
        Tool(KernIcons.Undo, stringResource(R.string.common_undo), vm::undo, enabled = vm.canUndo && free),
        Tool(KernIcons.Redo, stringResource(R.string.common_redo), vm::redo, enabled = vm.canRedo && free),
    )
    fun marking(icon: ImageVector, description: String, of: PdfEditorViewModel.AnnotateMode, enabled: Boolean, start: () -> Unit) =
        Tool(icon, description, start, active = mode == of, enabled = enabled)
    val marks = listOf(
        marking(KernIcons.Highlight, stringResource(R.string.pdf_action_markup), PdfEditorViewModel.AnnotateMode.Markup, free && vm.canSelectText, vm::startMarkup),
        marking(KernIcons.Pen, stringResource(R.string.pdf_action_draw), PdfEditorViewModel.AnnotateMode.Ink, free, vm::startInk),
        marking(KernIcons.Note, stringResource(R.string.pdf_action_notes), PdfEditorViewModel.AnnotateMode.Note, free, vm::startNote),
        marking(KernIcons.Text, stringResource(R.string.pdf_action_edit_text), PdfEditorViewModel.AnnotateMode.Text, free && vm.canSelectText, vm::startTextEdit),
    )
    val done = stringResource(R.string.pdf_annotate_done)
    val repaired = stringResource(R.string.pdf_action_edit_repaired)
    val pageTools = stringResource(R.string.pdf_pages)
    val pageToolsLabel = stringResource(R.string.pdf_pages_label)
    val rest = if (annotating) {
        listOfNotNull(Tool(KernIcons.Check, done, vm::finishAnnotating, label = done, active = true).takeUnless { vm.textFieldOpen })
    } else {
        listOfNotNull(
            Tool(KernIcons.Merge, pageTools, onPages, label = pageToolsLabel),
            Tool(KernIcons.Text, repaired, onEditRepairedCopy, label = repaired, enabled = !vm.editBusy).takeIf { vm.needsRepairedCopy },
        )
    }
    return listOf(history, marks, rest)
}

/** The text the engine did not draw in the pages shown so far. It stays above the pages while the file is open; a long list scrolls. */
@Composable
private fun PdfLeftOutNotice(notice: UiText) {
    val colors = KernTheme.colors
    Text(
        text = notice.asString(),
        style = KernType.meta,
        color = colors.textMid,
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface)
            .heightIn(max = LEFT_OUT_NOTICE_MAX_HEIGHT)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

private val LEFT_OUT_NOTICE_MAX_HEIGHT = 96.dp

/**
 * Says that this file cannot be edited in place and offers to save a repaired copy as a new file and edit
 * that. The file itself is not changed either way.
 */
@Composable
private fun RepairedCopyDialog(onSave: () -> Unit, onCancel: () -> Unit) {
    val colors = KernTheme.colors
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.pdf_repair_title)) },
        text = { Text(stringResource(R.string.pdf_repair_body)) },
        confirmButton = { TextButton(onClick = onSave) { Text(stringResource(R.string.pdf_repair_save), color = colors.accent) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel), color = colors.textMid) } },
    )
}

/** The size of a compacted copy beside the original's, before the reader picks where to save it. */
@Composable
private fun CompactedCopyDialog(copy: PdfEditorViewModel.CompactedCopy, busy: Boolean, onSave: () -> Unit, onCancel: () -> Unit) {
    val colors = KernTheme.colors
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.pdf_action_save_compacted)) },
        text = {
            Column {
                Text(stringResource(R.string.pdf_compacted_sizes, fileSizeText(copy.originalSize), fileSizeText(copy.size)))
                if (!copy.isSmaller) Text(stringResource(R.string.pdf_compacted_not_smaller), Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onSave, enabled = !busy) { Text(stringResource(R.string.editor_save), color = colors.accent) } },
        dismissButton = { TextButton(onClick = onCancel, enabled = !busy) { Text(stringResource(R.string.common_cancel), color = colors.textMid) } },
    )
}

/** The name the save picker suggests for a repaired copy of [fileName]. */
private fun repairedCopyName(fileName: String): String = "${OriginalCopy.stem(fileName.ifBlank { "document" })} (repaired).pdf"

/** The name the save picker suggests for a compacted copy of [fileName]. */
private fun compactedCopyName(fileName: String): String = "${OriginalCopy.stem(fileName.ifBlank { "document" })} (compacted).pdf"

/** The warning before the first edit of an open PDF: edits change the file, so a copy comes first. */
@Composable
private fun FirstEditDialog(warning: EditWarning, onCopyFirst: () -> Unit, onWithoutCopy: () -> Unit, onCancel: () -> Unit) {
    val colors = KernTheme.colors
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.pdf_first_edit_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.pdf_first_edit_body))
                if (warning.destination is CopyDestination.Picker) {
                    Text(stringResource(R.string.pdf_first_edit_picker), color = colors.textDim)
                }
                warning.problem?.let { Text(it.asString(), color = colors.danger) }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onCopyFirst) { Text(stringResource(R.string.pdf_first_edit_copy_first), color = colors.accent) }
                TextButton(onClick = onWithoutCopy) { Text(stringResource(R.string.pdf_first_edit_without_copy), color = colors.accent) }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel), color = colors.textDim) }
            }
        },
    )
}

@Composable
private fun PdfPager(
    vm: PdfEditorViewModel,
    hue: Color,
    zoom: ZoomState,
    listState: LazyListState,
    padding: PaddingValues,
    onPageTap: () -> Unit,
    onTextHeld: () -> Unit,
    toolsSheetOpen: Boolean,
    onToolsSheetOpenChange: (Boolean) -> Unit,
) {
    val colors = KernTheme.colors
    // A pinch is drawn as a scale of the list while the fingers are down; when it goes into the
    // page widths, the page under the pinch is kept where the pinch showed it.
    KeepListUnderPinch(zoom, listState, reflows = false)
    var containerWidthPx by remember { mutableIntStateOf(0) }
    val above = padding.calculateTopPadding()
    val below = padding.calculateBottomPadding()

    // Once every page on screen is drawn, the pages just past it are drawn too, so a short scroll
    // shows them at once. A scroll that changes what is on screen stops what has not started yet.
    LaunchedEffect(listState, containerWidthPx) {
        if (containerWidthPx <= 0) return@LaunchedEffect
        snapshotFlow {
            val shown = listState.layoutInfo.visibleItemsInfo.map { it.index }
            shown.takeIf { it.isNotEmpty() && it.all { page -> vm.isShown(page, vm.pageVersion(page)) } }
        }.filterNotNull().distinctUntilChanged().collectLatest { shown ->
            val after = shown.max()
            vm.prefetch((1..PREFETCH_AFTER).map { after + it } + (shown.min() - 1), containerWidthPx)
        }
    }

    LaunchedEffect(listState) {
        val page = vm.places.index(PlaceKeeper.PAGE, vm.pageCount)
        val part = vm.places[PlaceKeeper.PART]
        listState.showPlace(page, part = 0)
        // How far into the page is known only once the page has its own height.
        if (part > 0) launch {
            snapshotFlow { vm.pageShapesRead }.first { it }
            // The first frame composes the pages at their heights and the second has them laid out.
            repeat(PAGE_LAYOUT_FRAMES) { withFrameNanos { } }
            if (listState.firstVisibleItemIndex == page && listState.firstVisibleItemScrollOffset == 0) listState.showPlace(page, part)
        }
        listState.followPlace { item, into -> vm.places.note(PlaceKeeper.PAGE to item, PlaceKeeper.PART to into) }
    }

    // An internal link was tapped: show the page it points at.
    LaunchedEffect(vm.linkTargetPage) {
        val page = vm.linkTargetPage ?: return@LaunchedEffect
        listState.animateScrollToItem(page)
        vm.consumeLinkTarget()
    }

    // Scrolls the current match's page into view, then down to the match itself.
    LaunchedEffect(vm.find.revision) {
        val match = vm.currentMatch ?: return@LaunchedEffect
        listState.scrollToItem(match.page)
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == match.page } ?: return@LaunchedEffect
        val top = match.rects.minOfOrNull { it.top } ?: 0f
        val viewport = listState.layoutInfo.viewportSize.height
        listState.animateScrollBy(item.size * top - viewport * MATCH_VIEWPORT_FRACTION)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.sunken)
            // The strip at the side of a landscape screen lies over this room, so the pages are
            // as wide with it as without.
            .absolutePadding(right = padding.calculateRightPadding(LocalLayoutDirection.current))
            .onSizeChanged { containerWidthPx = it.width }
            .onPageTap(onPageTap)
            .pinchZoom(zoom, applyOnRelease = true),
    ) {
        if (vm.pageCount > 0 && containerWidthPx > 0) {
            FastScrollBox(rememberFastScrollTarget(listState), hue, Modifier.fillMaxSize(), barPadding = padding) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().clipToBounds().pinchPreview(zoom),
                    contentPadding = PaddingValues(top = above + PageVerticalGap, bottom = below + PageVerticalGap),
                    verticalArrangement = Arrangement.spacedBy(PageVerticalGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    items(vm.pageCount) { index ->
                        DocumentGeometry {
                            PdfPageView(
                                vm,
                                index,
                                baseWidthPx = containerWidthPx,
                                zoom = zoom.scale,
                                pinchX = { zoom.pinchOrigin.x },
                                onPageTap = onPageTap,
                                onTextHeld = onTextHeld,
                            )
                        }
                    }
                }
            }
        }

        ZoomBadge(zoom, hue, Modifier.align(Alignment.TopEnd).padding(top = above))

        PdfToolsLayer(vm, toolsSheetOpen, onToolsSheetOpenChange, below)
    }

    vm.pendingLink?.let { link -> OpenLinkDialog(link, onDismiss = vm::dismissLink) }

    vm.noteRequest?.let { request -> NoteDialog(request, vm.spell, onCancel = vm::cancelNoteText, onConfirm = vm::commitNoteText) }
}

/**
 * Overlay for the PDF edit tools (merge / extract) backed by the kernkraft native engine.
 * A tool produces a file in the app cache; this layer then prompts the user for a
 * SAF destination to save it out. Lives inside the pager [Box] so it can align its
 * snackbar and busy indicator. The tools sheet open-state is hoisted to the screen
 * so the bottom toolbar can open it. [below] is the room the bottom bars lie over.
 */
@Composable
private fun BoxScope.PdfToolsLayer(
    vm: PdfEditorViewModel,
    sheetOpen: Boolean,
    onSheetOpenChange: (Boolean) -> Unit,
    below: Dp,
) {
    val colors = KernTheme.colors
    val snackbar = remember { SnackbarHostState() }
    var extractOpen by remember { mutableStateOf(false) }
    var organiseOpen by remember { mutableStateOf(false) }

    // Save a produced file to a user-chosen SAF location.
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PDF_MIME),
    ) { uri -> if (uri != null) vm.saveOutputTo(uri) else vm.dismissPendingOutput() }

    // When a tool finishes, prompt for where to save its output.
    LaunchedEffect(vm.pendingOutput) {
        vm.pendingOutput?.let { saveLauncher.launch(it.suggestedName) }
    }

    // Merge: pick the additional PDFs to append.
    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> if (uris.isNotEmpty()) vm.merge(uris) }

    val toolContext = LocalContext.current
    LaunchedEffect(vm.toolMessage) {
        vm.toolMessage?.let { snackbar.showSnackbar(it.asString(toolContext)); vm.consumeToolMessage() }
    }

    if (vm.toolBusy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = colors.accent)

    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = below + 8.dp))

    vm.toolError?.let { message ->
        AlertDialog(
            onDismissRequest = { vm.consumeToolError() },
            containerColor = colors.surface,
            title = { Text(stringResource(R.string.pdf_tools_title)) },
            text = { Text(message.asString()) },
            confirmButton = { TextButton(onClick = { vm.consumeToolError() }) { Text(stringResource(R.string.common_ok), color = colors.accent) } },
        )
    }

    if (sheetOpen) {
        KernBottomSheet(onDismiss = { onSheetOpenChange(false) }, title = stringResource(R.string.pdf_tools_title)) {
            if (!vm.engineAvailable) {
                Text(
                    stringResource(R.string.pdf_native_engine_missing),
                    style = KernType.caption,
                    color = colors.danger,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                )
            }
            SheetActionRow(
                icon = KernIcons.Merge,
                label = stringResource(R.string.pdf_tool_merge),
                sublabel = stringResource(R.string.pdf_tool_merge_sub),
                onClick = {
                    onSheetOpenChange(false)
                    pickLauncher.launch(arrayOf(PDF_MIME))
                },
            )
            SheetActionRow(
                icon = KernIcons.Grid,
                label = stringResource(R.string.pdf_tool_organise),
                sublabel = stringResource(R.string.pdf_tool_organise_sub),
                onClick = {
                    onSheetOpenChange(false)
                    organiseOpen = true
                },
            )
            SheetActionRow(
                icon = KernIcons.Split,
                label = stringResource(R.string.pdf_tool_extract),
                sublabel = stringResource(R.string.pdf_tool_extract_sub),
                onClick = {
                    onSheetOpenChange(false)
                    extractOpen = true
                },
            )
        }
    }

    if (organiseOpen) OrganisePagesSheet(vm, onDismiss = { organiseOpen = false })

    if (extractOpen) {
        ExtractPagesDialog(
            onDismiss = { extractOpen = false },
            onExtract = { range -> extractOpen = false; vm.extractPages(range) },
        )
    }
}

/**
 * Dialog asking for a single 1-based page range to extract into a new PDF.
 *
 * Only one produced file can be staged and saved, so the input is validated by
 * [PdfEditorViewModel.rangeSpecError] before it is submitted: a list such as
 * "1-3,5-7" is refused inline instead of quietly yielding pages 1-3 alone.
 */
@Composable
private fun ExtractPagesDialog(onDismiss: () -> Unit, onExtract: (String) -> Unit) {
    val colors = KernTheme.colors
    var range by remember { mutableStateOf("") }
    var rangeError by remember { mutableStateOf<UiText?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.pdf_tool_extract)) },
        text = {
            Column {
                Text(stringResource(R.string.pdf_extract_hint), style = KernType.body, color = colors.textMid)
                Box(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(KernRadius.field))
                        .background(colors.sunken)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    if (range.isEmpty()) {
                        Text("1-3", style = KernType.meta.copy(fontSize = 13.sp), color = colors.textDim)
                    }
                    BasicTextField(
                        value = range,
                        onValueChange = { range = it; rangeError = null },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = PlexMonoFamily,
                            fontSize = 13.sp,
                            color = colors.text,
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                rangeError?.let { message ->
                    Text(
                        message.asString(),
                        style = KernType.caption,
                        color = colors.danger,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val problem = PdfEditorViewModel.rangeSpecError(range)
                    if (problem != null) rangeError = problem else onExtract(range)
                },
            ) { Text(stringResource(R.string.pdf_extract_button), color = colors.accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), color = colors.textMid) }
        },
    )
}

/**
 * One rendered page. The bitmap is rendered once at [baseWidthPx] (crisp at 1x) and
 * only re-rendered when that width changes, so pinch-zoom just rescales the existing
 * bitmap. When zoomed past 1x the page overflows the viewport and pans horizontally.
 */
/** Where a revealed match lands, as a fraction of the viewport height from the top. */
private const val MATCH_VIEWPORT_FRACTION = 0.3f

/** Tints the boxes of [matches] over the page, the [current] one more strongly. */
private fun Modifier.drawFindMatches(matches: List<PdfTextMatch>, current: PdfTextMatch?, colors: KernColorScheme): Modifier =
    if (matches.isEmpty()) this else drawWithContent {
        drawContent()
        for (match in matches) {
            val tint = if (match == current) FindHighlight.current(colors) else FindHighlight.match(colors)
            for (r in match.rects) {
                drawRect(
                    tint,
                    topLeft = Offset(r.left * size.width, r.top * size.height),
                    size = Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height),
                )
            }
        }
    }

/**
 * The page's text laid invisibly over its picture, line by line, inside a selection
 * container, so a long press gives Android's own text selection: handles, magnifier, and
 * the Copy and Select all menu. Each line is stretched to the box the renderer reports
 * for it, so the selection lines up with the printed text.
 */
@Composable
private fun PdfTextOverlay(lines: List<PdfTextLine>, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    val colors = KernTheme.colors
    val measurer = rememberTextMeasurer()
    val selectionColors = remember(colors) {
        TextSelectionColors(handleColor = colors.accent, backgroundColor = colors.accent.copy(alpha = SELECTION_ALPHA))
    }
    BoxWithConstraints(modifier) {
        val pageWidth = constraints.maxWidth.toFloat()
        val pageHeight = constraints.maxHeight.toFloat()
        CompositionLocalProvider(LocalTextSelectionColors provides selectionColors) {
            SelectionContainer {
                Box(Modifier.fillMaxSize()) {
                    for (line in lines) {
                        if (line.rect.right > line.rect.left && line.rect.bottom > line.rect.top) {
                            key(line.text, line.rect) { OverlayLine(line, pageWidth, pageHeight, measurer) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One invisible line of page text, scaled to fill the box it is printed in. The line is laid out
 * once at [OverlayTextStyle] and only its layer is scaled to the box, so a page of a new size
 * costs no text layout.
 */
@Composable
private fun OverlayLine(line: PdfTextLine, pageWidth: Float, pageHeight: Float, measurer: TextMeasurer) {
    val r = line.rect
    val boxWidth = (r.right - r.left) * pageWidth
    val boxHeight = (r.bottom - r.top) * pageHeight
    val measured = remember(line.text) { measurer.measure(line.text, OverlayTextStyle, softWrap = false, maxLines = 1).size }
    BasicText(
        text = line.text,
        style = OverlayTextStyle,
        softWrap = false,
        maxLines = 1,
        modifier = Modifier.layout { measurable, c ->
            val placeable = measurable.measure(c.copy(maxWidth = Constraints.Infinity, maxHeight = Constraints.Infinity))
            layout(placeable.width, placeable.height) {
                placeable.placeWithLayer((r.left * pageWidth).roundToInt(), (r.top * pageHeight).roundToInt()) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = boxWidth / measured.width.coerceAtLeast(1)
                    scaleY = boxHeight / measured.height.coerceAtLeast(1)
                }
            }
        },
    )
}

private const val SELECTION_ALPHA = 0.35f

/** The size the overlay lays its lines out at; each is then scaled to its printed box. */
private val OverlayTextStyle = TextStyle(color = Color.Transparent, fontSize = 16.sp)

/**
 * Keeps a page row's horizontal scroll where the pinch that brought the page to [zoom] showed it
 * ([PinchAnchor.rowScroll]). [laidOutZoom] holds the zoom the row was last laid out at; the
 * scroll is read before the row is measured at the new width, which is when it still describes
 * the old one.
 */
private fun Modifier.keepRowOnPinch(scroll: ScrollState, zoom: Float, pinchX: () -> Float, laidOutZoom: FloatArray): Modifier =
    layout { measurable, constraints ->
        val (oldScroll, oldMax) = Snapshot.withoutReadObservation { scroll.value to scroll.maxValue }
        val placeable = measurable.measure(constraints)
        val from = laidOutZoom[0]
        if (from > 0f && from != zoom && oldMax != Int.MAX_VALUE) {
            Snapshot.withoutReadObservation {
                val target = PinchAnchor.rowScroll(oldScroll, oldMax, scroll.maxValue, placeable.width, pinchX(), zoom / from)
                scroll.dispatchRawDelta((target - scroll.value).toFloat())
            }
        }
        laidOutZoom[0] = zoom
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }


@Composable
private fun PdfPageView(
    vm: PdfEditorViewModel,
    index: Int,
    baseWidthPx: Int,
    zoom: Float,
    pinchX: () -> Float,
    onPageTap: () -> Unit,
    onTextHeld: () -> Unit,
) {
    // Read through state, since the gestures below outlive the composition that started them.
    val pageTapped by rememberUpdatedState(onPageTap)
    val textHeld by rememberUpdatedState(onTextHeld)
    val colors = KernTheme.colors
    val version = vm.pageVersion(index)
    // A page drawn before shows at once; the effect then finds it in the same cache.
    var bitmap by remember(index, baseWidthPx) { mutableStateOf(vm.cachedPage(index, baseWidthPx)?.asImageBitmap()) }
    LaunchedEffect(index, baseWidthPx, version, vm.documentEpoch) {
        val drawn = vm.renderPage(index, baseWidthPx)
        bitmap = drawn?.let { picture -> bitmap?.takeIf { it.asAndroidBitmap() === picture } ?: picture.asImageBitmap() }
        vm.pictureShown(index, version)
    }

    val widthDp = with(LocalDensity.current) { (baseWidthPx * zoom).toDp() }
    val reach = touchReachPx()
    val bmp = bitmap
    if (bmp != null) {
        val rowScroll = rememberScrollState()
        val laidOutZoom = remember { floatArrayOf(0f) }
        Box(
            modifier = Modifier.fillMaxWidth().keepRowOnPinch(rowScroll, zoom, pinchX, laidOutZoom).horizontalScroll(rowScroll),
            contentAlignment = Alignment.TopCenter,
        ) {
            val matches = vm.pdfMatches.filter { it.page == index }
            val current = vm.currentMatch
            var lines by remember(index) { mutableStateOf<List<PdfTextLine>>(emptyList()) }
            // The text of the page is read only where a mode uses it, and after the page's picture is up.
            val usesLines = vm.annotateMode == PdfEditorViewModel.AnnotateMode.None || vm.annotateMode == PdfEditorViewModel.AnnotateMode.Markup
            var boxSize by remember { mutableStateOf(IntSize.Zero) }
            val shown = vm.isShown(index, version)
            LaunchedEffect(index, version, vm.documentEpoch, usesLines, shown) { if (usesLines && shown) lines = vm.pageLines(index) }
            Box(
                Modifier
                    .width(widthDp)
                    .then(if (vm.annotateMode == PdfEditorViewModel.AnnotateMode.None) Modifier.carryAnnotation(vm, index, reach) else Modifier)
                    .pointerInput(index, vm.annotateMode) {
                        // Marking and drawing take the touches themselves; a tap on a link is for reading.
                        if (vm.annotateMode == PdfEditorViewModel.AnnotateMode.None) {
                            detectTapGestures {
                                vm.tapPage(index, PagePoint(it.x / size.width, it.y / size.height), size.height.toFloat() / size.width, reach / size.width) { pageTapped() }
                            }
                        }
                    }
                    .onHeldPress { at ->
                        // Only a press on a line of text selects any.
                        val x = at.x / boxSize.width.coerceAtLeast(1)
                        val y = at.y / boxSize.height.coerceAtLeast(1)
                        val onText = lines.any { x in it.rect.left..it.rect.right && y in it.rect.top..it.rect.bottom }
                        if (vm.annotateMode == PdfEditorViewModel.AnnotateMode.None && onText) textHeld()
                    }
                    .onSizeChanged { boxSize = it },
            ) {
            Image(
                bitmap = bmp,
                contentDescription = stringResource(R.string.pdf_page_description, index + 1),
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .drawFindMatches(if (vm.matchCount == 0) emptyList() else matches, current, colors)
                    .shadow(8.dp, RoundedCornerShape(KernRadius.pdfPage))
                    .clip(RoundedCornerShape(KernRadius.pdfPage))
                    .border(1.dp, colors.borderSoft, RoundedCornerShape(KernRadius.pdfPage)),
            )
            HeldMarks(vm, index, Modifier.matchParentSize())
            when (vm.annotateMode) {
                PdfEditorViewModel.AnnotateMode.None -> {
                    PdfTextOverlay(lines, Modifier.matchParentSize())
                    SelectionOutline(vm, index, Modifier.matchParentSize())
                }
                PdfEditorViewModel.AnnotateMode.Note -> NoteTapLayer(vm, index, Modifier.matchParentSize())
                PdfEditorViewModel.AnnotateMode.Text -> TextBlocksLayer(vm, index, Modifier.matchParentSize())
                PdfEditorViewModel.AnnotateMode.Markup -> MarkupLayer(vm, index, lines, Modifier.matchParentSize())
                PdfEditorViewModel.AnnotateMode.Ink -> InkLayer(vm, index, Modifier.matchParentSize())
            }
            }
        }
    } else {
        // The placeholder takes the page's own shape, so the list keeps its place when the picture comes.
        Box(
            modifier = Modifier.fillMaxWidth().height(widthDp * vm.pageShape(index)),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = colors.accent)
        }
    }
}
