// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.View
import android.widget.Magnifier
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kern.R
import dev.kern.i18n.asString
import dev.kern.i18n.uiText
import dev.kern.shared.DocumentFormat
import dev.kern.shared.deckMimeType
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.spell.SpellBar
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.DocumentGeometry
import dev.kern.shared.ui.EditorChrome
import dev.kern.shared.ui.GoToPageDialog
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.PageUnit
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.shared.ui.layout.Pager
import dev.kern.shared.ui.layout.SheetItem
import dev.kern.shared.ui.layout.TabAction
import dev.kern.shared.ui.layout.Tool
import dev.kern.slidesbridge.Align
import dev.kern.slidesbridge.Backend
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Caret
import dev.kern.slidesbridge.EngineNames
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.LinkChoice
import dev.kern.slidesbridge.ListChoice
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.ParagraphChange
import dev.kern.slidesbridge.Position
import dev.kern.slidesbridge.Problem
import dev.kern.slidesbridge.RunChange
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.Target
import dev.kern.slidesbridge.TextBoxChange
import dev.kern.slidesbridge.Toggle
import kotlin.math.min
import kotlin.math.roundToInt

internal const val SLIDE_CANVAS_TAG = "slideCanvas"

private const val PDF_MIME = "application/pdf"

private val CANVAS_PADDING = 16.dp
private val HANDLE_SIZE = 22.dp

/** How far from a handle's middle, in radii, a finger still takes hold of it. */
private const val TOUCH_REACH = 2.2f
private val CARET_WIDTH = 2.dp
private val OUTLINE_WIDTH = 1.dp

/** One blink of the caret, on and off. */
private const val BLINK_MS = 1000

private val FONT_SIZES = listOf(12f, 14f, 16f, 18f, 20f, 24f, 28f, 32f, 36f, 40f, 44f, 48f, 54f, 60f, 72f)


private enum class PickSheet { FONT, SIZE, COLOUR, ALIGN, INK }

private enum class PasswordAction { SET, REMOVE }

private enum class OutSheet { EXPORT, PRINT }

/** A presentation: the slide drawn by the engine, its text typed into in place, the slides along the bottom. */
@Composable
fun SlidesEditorScreen(filePath: String?, vm: SlidesEditorViewModel = viewModel()) {
    LaunchedEffect(filePath) { vm.start(filePath) }
    val hue = KernTheme.formatColor(DocumentFormat.POWERPOINT)
    var sheet by rememberSaveable { mutableStateOf<PickSheet?>(null) }
    var slideSheet by rememberSaveable { mutableStateOf<SlideSheet?>(null) }
    var aboutSlide by rememberSaveable { mutableIntStateOf(0) }
    var goToOpen by rememberSaveable { mutableStateOf(false) }
    var problemsOpen by rememberSaveable { mutableStateOf(false) }
    var showOpen by rememberSaveable { mutableStateOf(false) }
    var animationsOpen by rememberSaveable { mutableStateOf(false) }
    var input by remember { mutableStateOf<SlideInputView?>(null) }
    var objectSheet by rememberSaveable { mutableStateOf<ObjectSheet?>(null) }
    var passwordAction by rememberSaveable { mutableStateOf<PasswordAction?>(null) }
    var outSheet by rememberSaveable { mutableStateOf<OutSheet?>(null) }
    var macrosOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PDF_MIME)) { uri ->
        if (uri != null) vm.export(uri) else vm.pendingExport = null
    }
    val exportPng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PictureKind.PNG.mimeType)) { uri ->
        if (uri != null) vm.export(uri) else vm.pendingExport = null
    }
    val exportJpeg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PictureKind.JPEG.mimeType)) { uri ->
        if (uri != null) vm.export(uri) else vm.pendingExport = null
    }
    val exportFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) vm.exportInto(TreeExportFolder(context, tree)) else vm.pendingExport = null
    }
    fun pickPlace(choice: ExportChoice) {
        vm.pendingExport = choice
        if (choice is ExportChoice.Pictures && choice.slides.isEmpty()) {
            // No place is asked for where there is nothing to put in it.
            vm.message = uiText(R.string.slides_export_nothing)
            return
        }
        val base = vm.fileName.substringBeforeLast('.')
        when {
            choice is ExportChoice.Pdf -> exportPdf.launch("$base.pdf")
            choice is ExportChoice.Pictures && choice.slides.size == 1 -> {
                val number = vm.slides.indexOfFirst { it.id == choice.slides.single() } + 1
                val name = "$base-$number.${choice.kind.extension}"
                if (choice.kind == PictureKind.PNG) exportPng.launch(name) else exportJpeg.launch(name)
            }
            else -> exportFolder.launch(null)
        }
    }
    val pickPicture = rememberPicturePicker(INSERT_PICTURES, vm::insertPicture)
    val pickModel = rememberModelPicker(vm::insertModel)
    val pickClip = rememberClipPicker(vm::insertMedia)

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, vm) {
        // A stopped app can be ended without a word, so unsaved changes are written as it goes.
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                vm.show.endTyping()
                vm.endControlTyping()
                vm.keepNow()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val finder = vm.finder
    LaunchedEffect(finder.find.isOpen) { finder.read() }
    LaunchedEffect(finder.find.isOpen, finder.find.revision, finder.currentMatch) { vm.revealMatch() }

    BackHandler(enabled = vm.editor != null || vm.controlTyping != null || vm.objects.selected.isNotEmpty()) {
        if (vm.editor != null || vm.controlTyping != null) {
            vm.endEditing()
            input?.hideKeyboard()
        } else {
            vm.objects.clear()
        }
    }

    val count = vm.slides.size
    EditorChrome(
        title = vm.fileName.ifBlank { stringResource(R.string.ppt_default_title) },
        file = vm.fileUri,
        dirty = vm.dirty || vm.controlTyping?.changed == true,
        loading = vm.loading,
        error = vm.error,
        hue = hue,
        onSave = vm::save,
        find = vm.finder,
        onDiscard = vm::discardChanges,
        sheetItems = outItems(vm) { outSheet = it } + passwordItems(vm) { passwordAction = it } + macroItems(vm) { macrosOpen = true },
        picked = vm.spell.picked?.takeIf { vm.editor != null }?.let { word -> { SpellBar(vm.spell, word, vm::replaceWord) } },
        exportMimeType = deckMimeType(vm.saveName),
        exportFileName = vm.saveName.ifBlank { "export.pptx" },
        fileMimeType = deckMimeType(vm.fileName),
        saveAsNew = vm.converted,
        onExportToUri = vm::exportTo,
        actions = {
            if (vm.slides.isNotEmpty()) {
                KernIconButton(KernIcons.Play, stringResource(R.string.slides_show_start), { showOpen = true })
            }
        },
        notices = { Notices(vm, onProblems = { problemsOpen = true }) },
        tools = slideTools(vm, onSheet = { sheet = it }, onObjectSheet = { objectSheet = it }, onAnimations = { animationsOpen = true }) { next ->
            aboutSlide = vm.currentSlide
            slideSheet = next
        },
        tabs = if (count == 0 || vm.masterPage != null) {
            null
        } else {
            Pager(
                counter = stringResource(R.string.ppt_slide_counter, vm.currentSlide + 1, count),
                index = vm.currentSlide,
                count = count,
                hue = hue,
                previousLabel = stringResource(R.string.ppt_prev_slide),
                nextLabel = stringResource(R.string.ppt_next_slide),
                goToLabel = stringResource(R.string.go_to_slide_title),
                onStep = vm::goToSlide,
                onGoTo = { goToOpen = true },
                contents = TabAction(KernIcons.Slides, stringResource(R.string.ppt_all_slides)) { slideSheet = SlideSheet.LIST },
            )
        },
    ) {
        SlideSurface(vm, input, { input = it }, Modifier.fillMaxSize())
    }

    if (showOpen) ShowStartSheet(vm, onDismiss = { showOpen = false })
    if (animationsOpen) AnimationSheet(vm, onDismiss = { animationsOpen = false })
    val size = vm.opened
    if (vm.show.running && size != null) {
        ShowOverlay(vm, size.width, size.height)
    }

    val macros = vm.macros.found
    if (macrosOpen && macros != null) {
        MacroListSheet(macros, onPick = { vm.macros.ask(it.name) }, onDismiss = { macrosOpen = false })
    }

    // Registered after the screen's own guard against unsaved changes: leaving drawing or master view loses nothing,
    // so it does not ask. What is typed or selected is left first.
    BackHandler(enabled = vm.ink.drawing || (vm.masterPage != null && !vm.finder.find.isOpen)) {
        when {
            vm.ink.drawing -> vm.ink.stop()
            vm.editor != null -> {
                vm.endEditing()
                input?.hideKeyboard()
            }
            vm.objects.selected.isNotEmpty() -> vm.objects.clear()
            else -> vm.closeMaster()
        }
    }

    if (goToOpen) {
        GoToPageDialog(
            unit = PageUnit.Slide,
            current = vm.currentSlide,
            total = count,
            onDismiss = { goToOpen = false },
            onGo = { index ->
                vm.goToSlide(index)
                goToOpen = false
            },
        )
    }
    SlideSheets(vm, slideSheet, aboutSlide) { next, about ->
        slideSheet = next
        aboutSlide = about
    }
    if (problemsOpen) {
        ProblemSheet(vm, onDismiss = { problemsOpen = false })
    }
    when (sheet) {
        PickSheet.FONT -> FontSheet(vm, onDismiss = { sheet = null })
        PickSheet.SIZE -> SizeSheet(vm, onDismiss = { sheet = null })
        PickSheet.COLOUR -> ColourSheet(vm, onDismiss = { sheet = null })
        PickSheet.ALIGN -> AlignSheet(vm, onDismiss = { sheet = null })
        PickSheet.INK -> InkSheet(vm.ink, onDismiss = { sheet = null })
        null -> Unit
    }
    ObjectSheets(vm, objectSheet, onSheet = { objectSheet = it }, onPicture = pickPicture, onModel = pickModel, onMedia = pickClip)
    vm.saveQuestion?.let { SaveQuestionDialog(it) }
    vm.recoveryOffer?.let { RecoveryDialog(it) }
    vm.passwordQuestion?.let { PasswordSheet(it) }
    vm.replaceQuestion?.let { ReplaceDialog(it) }
    when (outSheet) {
        OutSheet.EXPORT -> ExportSheet(
            vm,
            onChosen = {
                outSheet = null
                pickPlace(it)
            },
            onDismiss = { outSheet = null },
        )
        OutSheet.PRINT -> PrintSheet(
            vm,
            onPrint = {
                outSheet = null
                print(context, vm, it)
            },
            onDismiss = { outSheet = null },
        )
        null -> Unit
    }
    when (passwordAction) {
        PasswordAction.SET -> NewPasswordSheet(
            change = vm.protected,
            onSet = {
                vm.setPassword(it)
                passwordAction = null
            },
            onDismiss = { passwordAction = null },
        )
        PasswordAction.REMOVE -> RemovePasswordDialog(
            onRemove = {
                vm.setPassword(null)
                passwordAction = null
            },
            onDismiss = { passwordAction = null },
        )
        null -> Unit
    }
    // Last, so it stands over the editor and the show and its Back comes first.
    MacroOverlay(vm.macros)
}

/** The row of the name sheet that lists the deck's macros. */
@Composable
private fun macroItems(vm: SlidesEditorViewModel, onOpen: () -> Unit): List<SheetItem> {
    if (vm.macros.found?.present != true) return emptyList()
    return listOf(SheetItem(KernIcons.Code, stringResource(R.string.slides_macros), onOpen))
}

/** The rows of the name sheet that export and print the deck. */
@Composable
private fun outItems(vm: SlidesEditorViewModel, onSheet: (OutSheet) -> Unit): List<SheetItem> {
    if (vm.slides.isEmpty()) return emptyList()
    // One export at a time: the row is greyed while one is written.
    val export = { onSheet(OutSheet.EXPORT) }.takeUnless { vm.exporting }
    return listOf(
        SheetItem(KernIcons.Export, stringResource(R.string.slides_export), export),
        SheetItem(KernIcons.Print, stringResource(R.string.slides_print), { onSheet(OutSheet.PRINT) }),
    )
}

@Composable
private fun ReplaceDialog(question: ReplaceQuestion) {
    val colors = KernTheme.colors
    AlertDialog(
        onDismissRequest = { question.answer(false) },
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.slides_replace_title), style = KernType.sectionTitle, color = colors.text) },
        text = {
            Text(stringResource(R.string.slides_replace_body, question.count), style = KernType.body, color = colors.textMid)
        },
        confirmButton = {
            TextButton(onClick = { question.answer(true) }) {
                Text(stringResource(R.string.slides_replace), color = colors.accent)
            }
        },
        dismissButton = {
            TextButton(onClick = { question.answer(false) }) {
                Text(stringResource(R.string.common_cancel), color = colors.textMid)
            }
        },
    )
}

/** The rows of the name sheet that set, change and remove the deck's password. */
@Composable
private fun passwordItems(vm: SlidesEditorViewModel, onAction: (PasswordAction) -> Unit): List<SheetItem> {
    if (vm.opened == null || vm.readOnly) return emptyList()
    val set = SheetItem(
        KernIcons.Lock,
        stringResource(if (vm.protected) R.string.slides_password_change else R.string.slides_password_set),
        { onAction(PasswordAction.SET) },
        sublabel = stringResource(R.string.slides_password_on_save),
    )
    if (!vm.protected) return listOf(set)
    val remove = SheetItem(
        KernIcons.LockOpen,
        stringResource(R.string.slides_password_remove),
        { onAction(PasswordAction.REMOVE) },
        sublabel = stringResource(R.string.slides_password_on_save),
    )
    return listOf(set, remove)
}

@Composable
private fun inkTools(ink: SlideInk, onSheet: (PickSheet) -> Unit): List<List<Tool>> = listOf(
    listOf(
        Tool(KernIcons.Check, stringResource(R.string.slides_draw_done), ink::stop),
        Tool(KernIcons.Pen, stringResource(R.string.slides_draw_pen), { ink.use(InkTool.PEN) }, active = ink.tool == InkTool.PEN),
        Tool(
            KernIcons.Highlight,
            stringResource(R.string.slides_draw_highlighter),
            { ink.use(InkTool.HIGHLIGHTER) },
            active = ink.tool == InkTool.HIGHLIGHTER,
        ),
        Tool(KernIcons.Eraser, stringResource(R.string.slides_draw_eraser), { ink.use(InkTool.ERASER) }, active = ink.tool == InkTool.ERASER),
        Tool(KernIcons.FontColor, stringResource(R.string.slides_draw_colour), { onSheet(PickSheet.INK) }),
    ),
)

@Composable
private fun slideTools(
    vm: SlidesEditorViewModel,
    onSheet: (PickSheet) -> Unit,
    onObjectSheet: (ObjectSheet) -> Unit,
    onAnimations: () -> Unit,
    onSlideSheet: (SlideSheet) -> Unit,
): List<List<Tool>> {
    val style = vm.overlay.style
    val typing = vm.editor != null
    val editable = !vm.readOnly
    fun tool(icon: ImageVector, label: String, action: () -> Unit, active: Boolean = false, enabled: Boolean = typing) =
        Tool(icon, label, action.takeIf { editable }, active = active, enabled = enabled)
    if (vm.ink.drawing) return inkTools(vm.ink, onSheet)
    val masterTools = listOf(
        Tool(KernIcons.Layout, stringResource(R.string.slides_masters), { onSlideSheet(SlideSheet.MASTERS) }),
    )
    val slideTools = if (vm.masterPage != null) masterTools else listOf(
        Tool(KernIcons.Layout, stringResource(R.string.slides_slide), { onSlideSheet(SlideSheet.ACTIONS) }, enabled = vm.slides.isNotEmpty()),
        Tool(KernIcons.Note, stringResource(R.string.slides_notes), { onSlideSheet(SlideSheet.NOTES) }, enabled = vm.slides.isNotEmpty()),
        Tool(KernIcons.Comment, stringResource(R.string.slides_comments), { onSlideSheet(SlideSheet.COMMENTS) }, enabled = vm.slides.isNotEmpty()),
        Tool(KernIcons.Play, stringResource(R.string.slides_animations), onAnimations, enabled = vm.slides.isNotEmpty()),
    )
    val inserting = listOf(
        tool(KernIcons.Plus, stringResource(R.string.ppt_add_slide), { onSlideSheet(SlideSheet.ADD) }, enabled = vm.masterPage == null),
        tool(KernIcons.Pen, stringResource(R.string.slides_draw), vm::startDrawing, enabled = vm.slides.isNotEmpty()),
        tool(KernIcons.TextBox, stringResource(R.string.ppt_add_text), vm::addTextBox, enabled = vm.slides.isNotEmpty()),
        tool(KernIcons.Insert, stringResource(R.string.slides_insert), { onObjectSheet(ObjectSheet.INSERT) }, enabled = vm.slides.isNotEmpty()),
    )
    return listOf(
        listOf(
            tool(KernIcons.Undo, stringResource(R.string.common_undo), vm::undo, enabled = vm.canUndo),
            tool(KernIcons.Redo, stringResource(R.string.common_redo), vm::redo, enabled = vm.canRedo),
        ),
        objectTools(vm, editable, onObjectSheet),
        inserting,
        listOf(
            tool(KernIcons.Bold, stringResource(R.string.fmt_bold), vm::toggleBold, active = style.bold == Toggle.ON),
            tool(KernIcons.Italic, stringResource(R.string.fmt_italic), vm::toggleItalic, active = style.italic == Toggle.ON),
            tool(
                KernIcons.Underline,
                stringResource(R.string.fmt_underline),
                vm::toggleUnderline,
                active = style.underline == Toggle.ON,
            ),
            tool(KernIcons.Text, stringResource(R.string.slides_font), { onSheet(PickSheet.FONT) }),
            tool(KernIcons.FontSize, stringResource(R.string.ppt_font_size_desc), { onSheet(PickSheet.SIZE) })
                .copy(label = style.size?.let { it.roundToInt().toString() }),
            tool(KernIcons.FontColor, stringResource(R.string.ppt_font_color_desc), { onSheet(PickSheet.COLOUR) }),
            tool(
                when (style.align) {
                    Align.CENTER -> KernIcons.AlignCenter
                    Align.RIGHT -> KernIcons.AlignRight
                    Align.JUSTIFY, Align.DISTRIBUTED -> KernIcons.AlignJustify
                    Align.LEFT, null -> KernIcons.AlignLeft
                },
                stringResource(R.string.ppt_para_align),
                { onSheet(PickSheet.ALIGN) },
            ),
        ),
        slideTools,
    )
}

/** What the reader should know about this deck and how it is drawn, under the top bar. */
@Composable
private fun Notices(vm: SlidesEditorViewModel, onProblems: () -> Unit) {
    val colors = KernTheme.colors
    @Composable
    fun line(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        Row(
            Modifier.fillMaxWidth().background(colors.sunken).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text, style = KernType.meta, color = colors.textMid, modifier = Modifier.weight(1f))
            if (action != null && onAction != null) {
                TextButton(onClick = onAction) { Text(action, style = KernType.chip, color = colors.accent) }
            }
        }
    }
    if (vm.masterPage != null) {
        line(stringResource(R.string.slides_master_view), stringResource(R.string.slides_master_close), vm::closeMaster)
    }
    vm.message?.let { line(it.asString(), stringResource(R.string.common_ok)) { vm.message = null } }
    if (vm.exporting) line(stringResource(R.string.slides_exporting), stringResource(R.string.common_cancel), vm::cancelExport)
    if (vm.readOnly) line(stringResource(R.string.slides_read_only))
    if (vm.converted) line(stringResource(R.string.slides_old_file))
    if (vm.notCarried.isNotEmpty()) {
        line(stringResource(R.string.slides_not_carried_count, vm.notCarried.size), stringResource(R.string.slides_show), onProblems)
    }
    vm.backend?.takeUnless { it.gpu }?.let { backend ->
        val again = backend.reason == EngineNames.AFTER_CRASH
        line(
            cpuNotice(backend),
            stringResource(R.string.slides_try_gpu).takeIf { again },
            vm::tryGpuAgain.takeIf { again },
        )
    }
    val replaced = vm.content?.replacedFonts ?: vm.opened?.replacedFonts.orEmpty()
    val problems = vm.content?.problems ?: vm.opened?.problems.orEmpty()
    if (replaced.isNotEmpty() || problems.isNotEmpty()) {
        val count = replaced.size + problems.size
        line(pluralStringResource(R.plurals.slides_differences, count, count), stringResource(R.string.slides_show), onProblems)
    }
}

@Composable
private fun cpuNotice(backend: Backend): String = stringResource(
    when (backend.reason) {
        EngineNames.AFTER_CRASH -> R.string.slides_cpu_after_crash
        EngineNames.SOFTWARE_GPU -> R.string.slides_cpu_software
        EngineNames.LOST -> R.string.slides_cpu_lost
        else -> R.string.slides_cpu_no_gpu
    },
)

@Composable
private fun ProblemSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val colors = KernTheme.colors
    val replaced = vm.content?.replacedFonts ?: vm.opened?.replacedFonts.orEmpty()
    val problems = vm.content?.problems ?: vm.opened?.problems.orEmpty()
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.slides_differences_title)) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
            itemsIndexed(replaced) { _, font ->
                Text(
                    stringResource(R.string.slides_font_replaced, font.family, font.by),
                    style = KernType.body,
                    color = colors.text,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
            itemsIndexed(problems) { _, problem -> ProblemLine(vm, problem) }
            if (vm.notCarried.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.slides_not_carried),
                        style = KernType.meta,
                        color = colors.textMid,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                itemsIndexed(vm.notCarried) { _, lost -> ProblemLine(vm, lost) }
            }
        }
    }
}

/** One thing Kern does not draw or carry, with the number of its slide where it is on one. */
@Composable
private fun ProblemLine(vm: SlidesEditorViewModel, problem: Problem) {
    val number = problem.slide?.let { id -> vm.slides.indexOfFirst { it.id == id } }?.takeIf { it >= 0 }
    val what = if (number == null) problem.what else stringResource(R.string.slides_problem_on_slide, number + 1, problem.what)
    Text(what, style = KernType.body, color = KernTheme.colors.text, modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun SizeSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ppt_font_size_title)) {
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            itemsIndexed(FONT_SIZES) { _, size ->
                OptionRow(stringResource(R.string.fmt_font_size_pt, size.roundToInt()), selected = vm.overlay.style.size == size) {
                    vm.style(RunChange(size = size))
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun ColourSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ppt_font_color_title)) {
        Column(Modifier.padding(bottom = 20.dp)) {
            Swatches {
                vm.style(RunChange(colour = it))
                onDismiss()
            }
        }
    }
}

/** How the typed paragraphs sit: alignment, lists, indent, and where the text stands in its box. */
@Composable
private fun AlignSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val choices = listOf(
        Align.LEFT to stringResource(R.string.ppt_align_left),
        Align.CENTER to stringResource(R.string.ppt_align_center),
        Align.RIGHT to stringResource(R.string.ppt_align_right),
        Align.JUSTIFY to stringResource(R.string.ppt_align_justify),
    )
    val pickBullet = rememberPicturePicker {
        vm.pictureBullet(it)
        onDismiss()
    }
    fun paragraphs(edit: (Target, Position, Position) -> SlideEdit) {
        val (target, from, to) = vm.typedRange() ?: return
        vm.change(listOf(edit(target, from, to)))
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.ppt_align_title), onDismiss) {
        SheetLabel(stringResource(R.string.ppt_align_paragraph))
        choices.forEach { (align, label) ->
            OptionRow(label, selected = vm.overlay.style.align == align) {
                vm.align(align)
                onDismiss()
            }
        }
        SheetActionRow(KernIcons.Bullet, stringResource(R.string.slides_bullets), {
            paragraphs { t, f, to -> SlideEdit.Bullets(t, f, to, ListChoice.Bullet('\u2022')) }
        })
        SheetActionRow(KernIcons.Image, stringResource(R.string.slides_picture_bullet), pickBullet)
        SheetActionRow(KernIcons.NumberedList, stringResource(R.string.slides_numbering), {
            paragraphs { t, f, to -> SlideEdit.Bullets(t, f, to, ListChoice.Numbered("arabicPeriod")) }
        })
        SheetActionRow(KernIcons.Clear, stringResource(R.string.slides_no_list), {
            paragraphs { t, f, to -> SlideEdit.Bullets(t, f, to, ListChoice.None) }
        })
        SheetActionRow(KernIcons.IndentIncrease, stringResource(R.string.slides_indent_more), {
            paragraphs { t, f, to -> SlideEdit.Level(t, f, to, (vm.overlay.style.level + 1).coerceAtMost(8)) }
        })
        SheetActionRow(KernIcons.IndentDecrease, stringResource(R.string.slides_indent_less), {
            paragraphs { t, f, to -> SlideEdit.Level(t, f, to, (vm.overlay.style.level - 1).coerceAtLeast(0)) }
        })
        SheetActionRow(KernIcons.Strikethrough, stringResource(R.string.slides_strikethrough), {
            paragraphs { t, f, to -> SlideEdit.Strike(t, f, to, vm.overlay.style.strike != Toggle.ON) }
        })
        SheetActionRow(KernIcons.Copy, stringResource(R.string.slides_copy_format), {
            vm.copyStyle()
            onDismiss()
        })
        SheetActionRow(KernIcons.Paste, stringResource(R.string.slides_paste_format), {
            paragraphs { t, f, to -> SlideEdit.PasteStyle(t, f, to) }
        })
        LinkRows(vm, onDismiss)
        val target = vm.editor?.target
        ParagraphSpacing(vm.overlay.style) { change ->
            paragraphs { t, f, to -> SlideEdit.Paragraph(t, f, to, change) }
        }
        TabStops(vm.overlay.style.tabs) { stops ->
            paragraphs { t, f, to -> SlideEdit.Paragraph(t, f, to, ParagraphChange(tabs = stops)) }
        }
        if (target != null && target.cell == null) {
            SheetLabel(stringResource(R.string.ppt_align_text_in_box))
            AnchorChoices(vm.objects.details?.textBox?.anchor) {
                vm.objects.apply(ObjectOp.SetTextBox(listOf(target.shape), TextBoxChange(anchor = it)))
                onDismiss()
            }
        }
    }
}

/** A web link or a link to a slide on the selected text. */
@Composable
private fun LinkRows(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    fun link(choice: LinkChoice?) {
        val (target, from, to) = vm.typedRange() ?: return
        vm.change(listOf(SlideEdit.Link(target, from, to, choice)))
        onDismiss()
    }
    SheetField(stringResource(R.string.slides_link), url, singleLine = true) { url = it }
    if (url.isNotBlank()) {
        SheetActionRow(KernIcons.Link, stringResource(R.string.slides_add_link), { link(LinkChoice.Url(url.trim())) })
        url.trim().toIntOrNull()?.let { number ->
            vm.slides.getOrNull(number - 1)?.let { slide ->
                SheetActionRow(KernIcons.Link, stringResource(R.string.slides_link_to_slide, number), { link(LinkChoice.Slide(slide.id)) })
            }
        }
    }
    SheetActionRow(KernIcons.Clear, stringResource(R.string.slides_remove_link), { link(null) })
}

/** Changes left unsaved when the app was stopped: restore them, or give them up. */
@Composable
private fun RecoveryDialog(answer: (Boolean) -> Unit) {
    val colors = KernTheme.colors
    AlertDialog(
        onDismissRequest = {},
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.slides_recover_title), style = KernType.sectionTitle, color = colors.text) },
        text = { Text(stringResource(R.string.slides_recover_body), style = KernType.body, color = colors.textMid) },
        confirmButton = {
            TextButton(onClick = { answer(true) }) { Text(stringResource(R.string.slides_recover_restore), color = colors.accent) }
        },
        dismissButton = {
            TextButton(onClick = { answer(false) }) { Text(stringResource(R.string.slides_recover_discard), color = colors.textMid) }
        },
    )
}

@Composable
private fun SaveQuestionDialog(question: SaveQuestion) {
    val colors = KernTheme.colors
    val lines = question.asks.map {
        stringResource(if (it == "removesSignature") R.string.slides_save_signature else R.string.slides_save_macros)
    }
    AlertDialog(
        onDismissRequest = { question.answer(false) },
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.slides_save_title), style = KernType.sectionTitle, color = colors.text) },
        text = { Text(lines.joinToString("\n"), style = KernType.body, color = colors.textMid) },
        confirmButton = {
            TextButton(onClick = { question.answer(true) }) { Text(stringResource(R.string.editor_save), color = colors.accent) }
        },
        dismissButton = {
            TextButton(onClick = { question.answer(false) }) {
                Text(stringResource(R.string.common_cancel), color = colors.textMid)
            }
        },
    )
}

/** The slide, zoomed and panned with two fingers, with the caret and selection drawn over it. */
@Composable
private fun SlideSurface(
    vm: SlidesEditorViewModel,
    input: SlideInputView?,
    onInput: (SlideInputView) -> Unit,
    modifier: Modifier,
) {
    val colors = KernTheme.colors
    val viewport = remember { SlideViewport() }
    val opened = vm.opened ?: return
    if (vm.slides.isEmpty()) {
        Box(modifier.background(colors.sunken), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.slides_no_slides), style = KernType.body, color = colors.textMid)
        }
        return
    }
    DocumentGeometry {
        BoxWithConstraints(modifier.background(colors.sunken).clipToBounds()) {
            val density = LocalDensity.current
            val padding = with(density) { CANVAS_PADDING.toPx() }
            val view = with(density) { Size(maxWidth.toPx(), maxHeight.toPx()) }
            val fit = min((view.width - 2 * padding) / opened.width, (view.height - 2 * padding) / opened.height)
                .coerceAtLeast(0.01f)
            val fitted = Size(opened.width * fit, opened.height * fit)
            val scale = fit * viewport.zoom
            val origin = Offset(
                view.width / 2 - opened.width * scale / 2 + viewport.offset.x,
                view.height / 2 - opened.height * scale / 2 + viewport.offset.y,
            )
            val placing = Placing(origin, scale)

            LaunchedEffect(view, fitted) { viewport.clamp(view, fitted) }
            LaunchedEffect(placing, view) {
                val left = maxOf(0f, placing.toSlide(Offset.Zero).x)
                val top = maxOf(0f, placing.toSlide(Offset.Zero).y)
                val right = min(opened.width, placing.toSlide(Offset(view.width, view.height)).x)
                val bottom = min(opened.height, placing.toSlide(Offset(view.width, view.height)).y)
                vm.look(Looking(fit, scale, Box(left, top, maxOf(0f, right - left), maxOf(0f, bottom - top))))
            }

            val number = vm.slides.indexOfFirst { it.id == vm.slideId } + 1
            val slideLabel = if (number > 0) stringResource(R.string.slides_a11y_slide, number, vm.slides.size) else ""
            var spoken by remember { mutableStateOf<List<SpokenObject>>(emptyList()) }
            LaunchedEffect(vm.content) { spoken = vm.content?.let { vm.spoken(it) }.orEmpty() }

            val typed = rememberUpdatedState(input)
            var canvasInRoot by remember { mutableStateOf(Offset.Zero) }
            val latest = rememberUpdatedState(placing)
            val root = LocalView.current
            val magnifier = remember(root) { magnifierFor(root) }
            Canvas(
                Modifier
                    .fillMaxSize()
                    .testTag(SLIDE_CANVAS_TAG)
                    .onGloballyPositioned { canvasInRoot = it.positionInRoot() }
                    .semantics { contentDescription = slideLabel }
                    .slideTransform(viewport, { view }, { fitted })
                    .pointerInput(placing, vm.ink.drawing) {
                        if (vm.ink.drawing) return@pointerInput
                        detectTapGestures(
                            onTap = { at ->
                                val point = placing.toSlide(at)
                                val wasTyping = vm.editor?.target
                                if (vm.tap(point.x, point.y)) {
                                    typed.value?.showKeyboard(restart = wasTyping != vm.editor?.target)
                                } else {
                                    typed.value?.hideKeyboard()
                                }
                            },
                            onLongPress = { at ->
                                val point = placing.toSlide(at)
                                if (vm.longPress(point.x, point.y)) typed.value?.showKeyboard(restart = true)
                            },
                        )
                    }
                    // Last, so a finger on a handle drags it rather than tapping what is under it.
                    .pointerInput(vm) { dragObjects(vm) { latest.value } }
                    .pointerInput(vm) {
                        dragHandles(vm, { latest.value }) { finger ->
                            if (finger == null) magnifier?.dismissIfShown() else magnifier?.showOver(canvasInRoot + finger)
                        }
                    }
                    // Innermost, so while drawing it has each pointer before the handles and the pan do.
                    .pointerInput(vm.ink.drawing) { if (vm.ink.drawing) inkGestures(vm.ink) { latest.value } },
            ) {
                drawSlide(vm, placing, opened.width, opened.height)
                drawMisspelt(vm, placing, colors.danger)
                drawTyping(vm, placing, colors.accent)
                drawSelection(vm, placing, colors.accent)
                drawFound(vm, placing, colors.accent)
                drawStroke(vm.ink, placing)
            }

            AndroidView(
                factory = { context -> SlideInputView(context).also { onInput(it) } },
                update = { it.input = vm },
                modifier = Modifier.size(1.dp),
            )

            SpokenSlide(vm, placing, spoken)

            vm.controlTyping?.takeIf { it.slide == vm.slideId }?.let { typing ->
                // One field for each typing, so a field that goes never ends the typing that follows it.
                key(typing) { ControlField(typing, placing) { if (vm.controlTyping === typing) vm.endEditing() } }
            }

            BlinkingCaret(vm, placing)
            SelectionMenu(vm, placing, canvasInRoot)
        }
    }

    val editor = vm.editor
    LaunchedEffect(editor, editor?.state) { input?.reportSelection() }
}

/**
 * Each object of the slide where it stands, for a screen reader alone: they draw nothing and take no touch, and are
 * walked in reading order. Activating one selects it.
 */
@Composable
private fun SpokenSlide(vm: SlidesEditorViewModel, placing: Placing, spoken: List<SpokenObject>) {
    val select = stringResource(R.string.slides_a11y_select)
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().semantics { isTraversalGroup = true }) {
        spoken.forEachIndexed { order, heard ->
            val layer = heard.layer
            val from = placing.toScreen(layer.rect.x, layer.rect.y)
            val width = with(density) { (layer.rect.width * placing.scale).toDp() }
            val height = with(density) { (layer.rect.height * placing.scale).toDp() }
            val control = layer.kind == CONTROL_KIND
            val selectable = layer.origin == LayerOrigin.SLIDE && !vm.readOnly
            Box(
                Modifier
                    .offset { IntOffset(from.x.roundToInt(), from.y.roundToInt()) }
                    .size(width, height)
                    .semantics {
                        contentDescription = heard.words
                        traversalIndex = order.toFloat()
                        if (selectable && control) {
                            onClick(select) {
                                vm.typeInControl(layer.shape)
                                true
                            }
                        } else if (selectable) {
                            selected = layer.shape in vm.objects.selected
                            onClick(select) {
                                vm.objects.select(listOf(layer.shape))
                                true
                            }
                        }
                    },
            )
        }
    }
}

/** The slide's objects, each turned and mirrored where it stands. */
private fun DrawScope.drawSlide(vm: SlidesEditorViewModel, placing: Placing, width: Float, height: Float) {
    drawRect(
        Color.White,
        topLeft = placing.origin,
        size = Size(width * placing.scale, height * placing.scale),
    )
    val content = vm.content ?: return
    val slide = vm.slideId ?: return
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    withTransform({
        clipRect(
            placing.origin.x,
            placing.origin.y,
            placing.origin.x + width * placing.scale,
            placing.origin.y + height * placing.scale,
        )
        translate(placing.origin.x, placing.origin.y)
        scale(placing.scale, placing.scale, pivot = Offset.Zero)
    }) {
        val dragged = vm.objects.selected.toSet()
        for (layer in listOfNotNull(content.background) + content.layers) {
            val key = PictureKey(slide, layer.id)
            val drag = vm.objects.drag?.takeIf { layer.origin == LayerOrigin.SLIDE && layer.shape in dragged }
            val turned = vm.models.turned?.takeIf { it.slide == slide && it.layer == layer.id }?.picture
            withTransform({ place(layer, drag) }) {
                val whole = turned ?: vm.pictures.whole[key] ?: return@withTransform
                val sharp = vm.pictures.detail[key]?.takeIf { turned == null && it.revision == whole.revision && it.bitmap != null }
                if (sharp == null) {
                    drawPicture(whole, paint)
                } else {
                    // Where the sharp part stands, only it is drawn, so see-through fills are not laid twice.
                    drawIntoCanvas {
                        it.nativeCanvas.save()
                        it.nativeCanvas.clipOutRect(sharp.target())
                    }
                    drawPicture(whole, paint)
                    drawIntoCanvas { it.nativeCanvas.restore() }
                    drawPicture(sharp, paint)
                }
            }
        }
    }
}

/** Where a picture goes in slide points: it stands at its own scale in pixels of the slide. */
internal fun LayerPicture.target(): RectF {
    val scale = scale.toFloat()
    val width = bitmap?.width ?: 0
    val height = bitmap?.height ?: 0
    return RectF(left / scale, top / scale, (left + width) / scale, (top + height) / scale)
}

internal fun DrawScope.drawPicture(picture: LayerPicture, paint: Paint) {
    val bitmap = picture.bitmap ?: return
    drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap, null, picture.target(), paint) }
}

/** The box of the text being typed into, and the selection in it. */
private fun DrawScope.drawTyping(vm: SlidesEditorViewModel, placing: Placing, accent: Color) {
    val layer = vm.editedLayer() ?: return
    val rect = layer.rect
    val outline = Path().apply {
        val corners = listOf(
            placing.toScreen(layer, rect.x, rect.y),
            placing.toScreen(layer, rect.x + rect.width, rect.y),
            placing.toScreen(layer, rect.x + rect.width, rect.y + rect.height),
            placing.toScreen(layer, rect.x, rect.y + rect.height),
        )
        moveTo(corners[0].x, corners[0].y)
        corners.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(outline, accent, style = androidx.compose.ui.graphics.drawscope.Stroke(OUTLINE_WIDTH.toPx()))
    for (quad in vm.overlay.quads) {
        val path = Path().apply {
            val at = { i: Int -> placing.toScreen(layer, quad.corners[2 * i], quad.corners[2 * i + 1]) }
            moveTo(at(0).x, at(0).y)
            for (i in 1..3) lineTo(at(i).x, at(i).y)
            close()
        }
        drawPath(path, accent.copy(alpha = 0.35f))
    }
    val radius = HANDLE_SIZE.toPx() / 2
    listOfNotNull(vm.overlay.from?.let { true to it }, vm.overlay.to?.let { false to it }).forEach { (start, caret) ->
        val at = handleAt(placing, layer, caret, start, radius)
        drawCircle(accent, radius, at)
        // The corner that points at the end of the selection the handle moves.
        drawRect(accent, Offset(if (start) at.x else at.x - radius, at.y - radius), Size(radius, radius))
    }
}

/** A line under each marked word of the shown slide, along the bottom of its boxes. */
private fun DrawScope.drawMisspelt(vm: SlidesEditorViewModel, placing: Placing, colour: Color) {
    val layers = vm.content?.layers ?: return
    for ((word, quads) in vm.misspelt) {
        val layer = layers.lastOrNull { it.origin == LayerOrigin.SLIDE && it.shape == word.target.shape } ?: continue
        for (quad in quads) {
            // The corners go round from the top left: the third and fourth are the bottom edge.
            val at = { i: Int -> placing.toScreen(layer, quad.corners[2 * i], quad.corners[2 * i + 1]) }
            drawLine(colour, at(3), at(2), strokeWidth = MARK_WIDTH.toPx())
        }
    }
}

private val MARK_WIDTH = 1.5.dp

/** The blinking caret, a line from the top to the bottom of the letter it stands at. */
@Composable
private fun BlinkingCaret(vm: SlidesEditorViewModel, placing: Placing) {
    val typing = vm.editor ?: return
    val caret = vm.overlay.caret ?: return
    val layer = vm.editedLayer() ?: return
    if (!typing.state.collapsed) return
    val colors = KernTheme.colors
    val blink by rememberInfiniteTransition(label = "caret").animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = BLINK_MS
                1f at BLINK_MS / 2 - 1
                0f at BLINK_MS / 2
                0f at BLINK_MS - 1
            },
            RepeatMode.Restart,
        ),
        label = "caretAlpha",
    )
    Canvas(Modifier.fillMaxSize()) {
        drawLine(
            colors.accent.copy(alpha = blink),
            placing.toScreen(layer, caret.topX, caret.topY),
            placing.toScreen(layer, caret.bottomX, caret.bottomY),
            strokeWidth = CARET_WIDTH.toPx(),
        )
    }
}

/** Where the handle of one end of a selection hangs: below the line it moves along. */
private fun handleAt(placing: Placing, layer: LayerInfo, caret: Caret, start: Boolean, radius: Float): Offset {
    val bottom = placing.toScreen(layer, caret.bottomX, caret.bottomY)
    return Offset(bottom.x + if (start) -radius else radius, bottom.y + radius)
}

/**
 * Drags the handle a finger lands on. The finger is below the line it moves along, so the drag is measured from the line.
 * [magnify] is given where to show the magnifier, then null when the finger lifts.
 */
private suspend fun PointerInputScope.dragHandles(
    vm: SlidesEditorViewModel,
    placing: () -> Placing,
    magnify: (Offset?) -> Unit,
) {
    val radius = HANDLE_SIZE.toPx() / 2
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val layer = vm.editedLayer() ?: return@awaitEachGesture
        val ends = listOfNotNull(vm.overlay.from?.let { true to it }, vm.overlay.to?.let { false to it })
        val (start, caret) = ends
            .map { it to (handleAt(placing(), layer, it.second, it.first, radius) - down.position).getDistance() }
            .filter { it.second <= radius * TOUCH_REACH }
            .minByOrNull { it.second }
            ?.first ?: return@awaitEachGesture
        down.consume()
        val place = placing()
        val top = place.toScreen(layer, caret.topX, caret.topY)
        val bottom = place.toScreen(layer, caret.bottomX, caret.bottomY)
        val grab = (top + bottom) / 2f - down.position
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (change.pressed) {
                val finger = change.position + grab
                val point = placing().toSlide(finger)
                vm.dragSelection(start, point.x, point.y)
                magnify(finger)
            }
            change.consume()
        } while (change.pressed)
        magnify(null)
    }
}

private fun magnifierFor(view: View): Magnifier? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    @Suppress("DEPRECATION")
    return Magnifier(view)
}

private fun Magnifier.showOver(at: Offset) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) show(at.x, at.y)
}

private fun Magnifier.dismissIfShown() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) dismiss()
}

/** The system's cut, copy, paste and select all, over a selection. */
@Composable
private fun SelectionMenu(vm: SlidesEditorViewModel, placing: Placing, canvasInRoot: Offset) {
    val toolbar = LocalTextToolbar.current
    val layer = vm.editedLayer()
    val quads = vm.overlay.quads
    val selected = layer.takeIf { vm.editor != null && quads.isNotEmpty() }
    DisposableEffect(toolbar) {
        onDispose { toolbar.hide() }
    }
    LaunchedEffect(selected, quads, placing, canvasInRoot) {
        if (selected == null) {
            toolbar.hide()
            return@LaunchedEffect
        }
        val corners = quads.flatMap { quad ->
            (0 until 4).map { canvasInRoot + placing.toScreen(selected, quad.corners[2 * it], quad.corners[2 * it + 1]) }
        }
        toolbar.showMenu(
            rect = Rect(
                corners.minOf { it.x },
                corners.minOf { it.y },
                corners.maxOf { it.x },
                corners.maxOf { it.y },
            ),
            onCopyRequested = { vm.copy() },
            onPasteRequested = { vm.paste() },
            onCutRequested = { vm.cut() },
            onSelectAllRequested = { vm.perform { selectAll() } },
        )
    }
}

/** The tools of the selected objects, and of the table a cell of which is typed into. */
@Composable
private fun objectTools(vm: SlidesEditorViewModel, editable: Boolean, onSheet: (ObjectSheet) -> Unit): List<Tool> {
    val objects = vm.objects
    if (objects.selected.isEmpty()) return emptyList()
    val details = objects.details
    val clip = remember(vm.slideId, objects.selected, vm.content) { vm.selectedClip() }
    fun tool(icon: ImageVector, label: String, sheet: ObjectSheet) = Tool(icon, label, { onSheet(sheet) }.takeIf { editable })
    return buildList {
        if (clip != null) add(tool(KernIcons.Play, stringResource(R.string.slides_playback), ObjectSheet.PLAYBACK))
        if (clip != null) add(tool(KernIcons.Comment, stringResource(R.string.slides_captions), ObjectSheet.CAPTIONS))
        if (objects.single?.kind == MODEL_KIND) add(tool(KernIcons.RotateRight, stringResource(R.string.slides_model), ObjectSheet.MODEL))
        if (objects.single?.kind == "chart") add(tool(KernIcons.Chart, stringResource(R.string.slides_chart), ObjectSheet.CHART))
        if (objects.single?.kind == "diagram") add(tool(KernIcons.SmartArt, stringResource(R.string.slides_smartart), ObjectSheet.SMARTART))
        if (details?.table != null) add(tool(KernIcons.Table, stringResource(R.string.slides_table), ObjectSheet.TABLE))
        if (objects.single?.kind == "object") {
            add(Tool(KernIcons.Save, stringResource(R.string.slides_save_embedded), { onSheet(ObjectSheet.EMBEDDED) }))
        }
        if (objects.single?.kind == "picture") add(tool(KernIcons.Crop, stringResource(R.string.slides_picture), ObjectSheet.PICTURE))
        if (details == null || details.fill != null) add(tool(KernIcons.Fill, stringResource(R.string.slides_fill), ObjectSheet.FILL))
        if (details == null || details.line != null) add(tool(KernIcons.LineStyle, stringResource(R.string.slides_line), ObjectSheet.LINE))
        if (details == null || details.effects != null) add(tool(KernIcons.Effects, stringResource(R.string.slides_effects), ObjectSheet.EFFECTS))
        // A group has no effects of its own, but its shapes take 3-D.
        if (details?.kind == "group") add(tool(KernIcons.Effects, stringResource(R.string.slides_3d), ObjectSheet.THREE_D))
        if (details?.textBox != null) add(tool(KernIcons.AlignMiddle, stringResource(R.string.slides_text_box), ObjectSheet.TEXT_BOX))
        add(tool(KernIcons.Arrange, stringResource(R.string.slides_arrange), ObjectSheet.ARRANGE))
        if (details != null) add(tool(KernIcons.AltText, stringResource(R.string.slides_alt_text), ObjectSheet.ALT_TEXT))
        add(Tool(KernIcons.Trash, stringResource(R.string.slides_delete_object), { vm.endEditing(); objects.delete() }.takeIf { editable }))
    }
}

/** The match find is on, shaded on its object. */
private fun DrawScope.drawFound(vm: SlidesEditorViewModel, placing: Placing, accent: Color) {
    val found = vm.found?.takeIf { it.slide == vm.slideId } ?: return
    val layer = vm.content?.layers?.firstOrNull { it.id == found.layer } ?: return
    for (quad in found.quads) {
        val path = Path().apply {
            val at = { i: Int -> placing.toScreen(layer, quad.corners[2 * i], quad.corners[2 * i + 1]) }
            moveTo(at(0).x, at(0).y)
            for (i in 1..3) lineTo(at(i).x, at(i).y)
            close()
        }
        drawPath(path, accent.copy(alpha = 0.45f))
    }
}
