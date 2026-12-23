package dev.kern.editors.text

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import dev.kern.shared.theme.KernRadius
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kern.editors.markdown.MarkdownPreview
import dev.kern.shared.DocumentFormat
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.ui.AutoHide
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.ui.EditorChrome
import dev.kern.shared.ui.cutoutSide
import dev.kern.shared.ui.marginPastCutout
import dev.kern.shared.ui.EditorToolbar
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.KernSegmented
import dev.kern.shared.ui.SegmentItem
import dev.kern.shared.ui.ToolbarButton
import dev.kern.shared.ui.ToolbarSeparator
import dev.kern.shared.ui.rememberAutoHide
import dev.kern.editors.text.MarkdownFormatting.Inline
import dev.kern.editors.text.MarkdownFormatting.LineMark
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.theme.KernType
import dev.kern.i18n.asString
import dev.kern.i18n.uiText
import dev.kern.editors.markdown.MarkdownProblems
import androidx.compose.material3.Text
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import dev.kern.i18n.UiText

/**
 * Editor for Markdown and plain text files. Both edit the raw source; Markdown
 * also has a Preview mode that shows the rendered document, and a toolbar of
 * Markdown edits. Plain text and code get the same editor with undo and redo only;
 * code is coloured by its language, and its syntax errors are listed above the text.
 */
@Composable
fun TextEditorScreen(
    filePath: String?,
    format: DocumentFormat,
    vm: TextEditorViewModel = viewModel(),
) {
    LaunchedEffect(filePath) { vm.start(filePath, format) }
    ResizeForKeyboard()
    val hue = KernTheme.formatColor(if (vm.markdown) DocumentFormat.MARKDOWN else format)
    val exportName = vm.fileName.ifBlank { if (vm.markdown) "export.md" else "export.txt" }
    val editing = vm.mode == TextEditorViewModel.Mode.EDIT

    EditorChrome(
        title = vm.fileName.ifBlank { stringResource(format.labelRes) },
        file = DocumentIo.fromRouteArgument(filePath),
        dirty = vm.dirty,
        loading = vm.loading,
        error = vm.error,
        hue = hue,
        onSave = vm::save,
        exportMimeType = SaveAsType.of(exportName),
        exportFileName = exportName,
        onExportToUri = vm::exportTo,
        picked = if (editing) ({ SourceToolbar(vm) }) else null,
        find = vm,
    ) {
        val switch = rememberAutoHide(SWITCH_HIDE_DELAY_MS)
        Box(Modifier.fillMaxSize().background(KernTheme.colors.bg).revealOnTouch(switch)) {
            // Kept behind the editor once it has been shown, so switching back does not load
            // the page again; it takes the edited text when it is shown.
            var previewOpened by remember { mutableStateOf(false) }
            if (!editing && !previewOpened) previewOpened = true
            if (previewOpened) {
                PreviewPane(vm, hue, hidden = editing, onScroll = switch::reveal)
            }
            if (editing) {
                Column(Modifier.fillMaxSize()) {
                    val format = vm.syntaxFormat
                    val problems: List<Pair<UiText, (() -> Unit)?>> = if (format != null) {
                        vm.syntaxErrors.zip(vm.syntaxErrorLines) { error, line ->
                            SyntaxProblems.line(format, error, line) to { vm.goToOffset(error.from) }
                        }
                    } else {
                        vm.codeErrors.zip(vm.syntaxErrorLines) { error, line ->
                            SyntaxProblems.codeLine(error, line) to { vm.goToOffset(error.from) }
                        }
                    }
                    val incomplete = if (vm.checkIncomplete) listOf(uiText(R.string.text_check_incomplete) to null) else emptyList()
                    if (problems.isNotEmpty() || incomplete.isNotEmpty()) ProblemNotice(problems + incomplete)
                    Box(Modifier.weight(1f).fillMaxWidth()) { SourceEditor(vm, hue, onScroll = switch::reveal) }
                }
            }
            if (vm.markdown) {
                AnimatedVisibility(
                    visible = switch.visible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = maxOf(12.dp, cutoutSide())),
                ) {
                    ModeSwitch(vm, onSwitch = switch::reveal)
                }
            }
        }
    }
}

/**
 * The Edit / Preview switch. It floats over the top corner of the document rather
 * than taking a row of its own, and fades out once the document has been still
 * for [SWITCH_HIDE_DELAY_MS]; scrolling or touching the document brings it back.
 */
@Composable
private fun ModeSwitch(vm: TextEditorViewModel, onSwitch: () -> Unit) {
    KernSegmented(
        items = listOf(SegmentItem(stringResource(R.string.text_mode_edit), KernIcons.Pen), SegmentItem(stringResource(R.string.text_mode_preview), KernIcons.Preview)),
        selectedIndex = if (vm.mode == TextEditorViewModel.Mode.EDIT) 0 else 1,
        onSelect = {
            if (it == 0) vm.showEditor() else vm.showPreview()
            onSwitch()
        },
        modifier = Modifier.shadow(SWITCH_ELEVATION, RoundedCornerShape(KernRadius.segmentTrack)),
    )
}

/** How long the switch stays after the last scroll or touch. */
private const val SWITCH_HIDE_DELAY_MS = 2_500L
private val SWITCH_ELEVATION = 6.dp

/** Reveals [autoHide] on every touch inside, without taking the touch from the content. */
private fun Modifier.revealOnTouch(autoHide: AutoHide): Modifier = pointerInput(autoHide) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        autoHide.reveal()
    }
}

@Composable
private fun SourceEditor(vm: TextEditorViewModel, hue: Color, onScroll: () -> Unit) = SourceTextBox(vm, hue, onScroll)

@Composable
private fun PreviewPane(vm: TextEditorViewModel, hue: Color, hidden: Boolean, onScroll: () -> Unit) {
    val rendered = vm.preview
    if (rendered == null) {
        Box(Modifier.fillMaxSize().unplacedIf(hidden)) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = KernTheme.colors.accent)
        }
    } else {
        Column(Modifier.fillMaxSize().unplacedIf(hidden)) {
            if (vm.problems.isNotEmpty()) {
                ProblemNotice(vm.problems.map { problem -> MarkdownProblems.line(problem) to { vm.goToLine(problem.lines.first) } })
            }
            MarkdownPreview(
                rendered,
                KernTheme.colors,
                hue,
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = marginPastCutout(cutoutSide(), own = 0.dp, inner = PREVIEW_PAGE_SIDE)),
                hidden = hidden,
                textScale = LocalKernSettings.current.textScale,
                onScroll = onScroll,
                findQuery = vm.previewQuery,
                findCurrent = vm.find.currentIn(vm.matchCount),
                onFindResult = { _, total -> vm.onPreviewFindResult(total) },
                onPageProblems = vm::onPageProblems,
                place = vm.places[PlaceKeeper.PREVIEW],
                onPlace = { vm.places.note(PlaceKeeper.PREVIEW to it) },
            )
        }
    }
}

/** Measures the content but does not place it while [unplaced]: it is not drawn, touched or read aloud. */
private fun Modifier.unplacedIf(unplaced: Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { if (!unplaced) placeable.place(0, 0) }
}

/**
 * The problems of the document, above the preview or the editor, one line each, as the
 * PDF view's notice of left-out text looks. A long list scrolls; tapping a line runs its
 * action, which opens the editor at the problem. A line about the whole file has none.
 */
@Composable
private fun ProblemNotice(lines: List<Pair<UiText, (() -> Unit)?>>) {
    val colors = KernTheme.colors
    val side = cutoutSide()
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.surface)
            .heightIn(max = PROBLEM_NOTICE_MAX_HEIGHT)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
    ) {
        for ((line, onTap) in lines) {
            Text(
                text = line.asString(),
                style = KernType.meta,
                color = colors.textMid,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
                    .padding(horizontal = maxOf(16.dp, side), vertical = 4.dp),
            )
        }
    }
}

private val PROBLEM_NOTICE_MAX_HEIGHT = 96.dp

/** The side margin of the text in the preview page itself (`.markdown-body` in its stylesheet). */
private val PREVIEW_PAGE_SIDE = 18.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SourceToolbar(vm: TextEditorViewModel) {
    EditorToolbar(Modifier.imePadding()) {
        ToolbarButton(KernIcons.Undo, stringResource(R.string.common_undo), vm::undo, enabled = vm.canUndo)
        ToolbarButton(KernIcons.Redo, stringResource(R.string.common_redo), vm::redo, enabled = vm.canRedo)
        if (!vm.markdown) return@EditorToolbar
        ToolbarSeparator()
        ToolbarButton(KernIcons.Bold, stringResource(R.string.fmt_bold), { vm.apply { t, s, e -> MarkdownFormatting.inline(t, s, e, Inline.BOLD) } })
        ToolbarButton(KernIcons.Italic, stringResource(R.string.fmt_italic), { vm.apply { t, s, e -> MarkdownFormatting.inline(t, s, e, Inline.ITALIC) } })
        ToolbarButton(KernIcons.Strikethrough, stringResource(R.string.fmt_strikethrough), {
            vm.apply { t, s, e -> MarkdownFormatting.inline(t, s, e, Inline.STRIKETHROUGH) }
        })
        ToolbarButton(KernIcons.Code, stringResource(R.string.md_inline_code), { vm.apply { t, s, e -> MarkdownFormatting.inline(t, s, e, Inline.CODE) } })
        ToolbarSeparator()
        ToolbarButton(KernIcons.Heading, stringResource(R.string.md_heading), { vm.apply(MarkdownFormatting::heading) })
        ToolbarButton(KernIcons.Bullet, stringResource(R.string.md_bulleted_list), { vm.apply { t, s, e -> MarkdownFormatting.lineMark(t, s, e, LineMark.BULLET) } })
        ToolbarButton(KernIcons.NumberedList, stringResource(R.string.md_numbered_list), {
            vm.apply { t, s, e -> MarkdownFormatting.lineMark(t, s, e, LineMark.NUMBERED) }
        })
        ToolbarButton(KernIcons.Checklist, stringResource(R.string.md_task_list), { vm.apply { t, s, e -> MarkdownFormatting.lineMark(t, s, e, LineMark.TASK) } })
        ToolbarButton(KernIcons.Quote, stringResource(R.string.md_quote), { vm.apply { t, s, e -> MarkdownFormatting.lineMark(t, s, e, LineMark.QUOTE) } })
        ToolbarSeparator()
        ToolbarButton(KernIcons.Link, stringResource(R.string.md_link), { vm.apply(MarkdownFormatting::link) })
        ToolbarButton(KernIcons.Image, stringResource(R.string.md_image), { vm.apply(MarkdownFormatting::image) })
        ToolbarButton(KernIcons.CodeBlock, stringResource(R.string.md_code_block), { vm.apply(MarkdownFormatting::codeBlock) })
        ToolbarButton(KernIcons.Table, stringResource(R.string.md_table), { vm.apply(MarkdownFormatting::table) })
        ToolbarButton(KernIcons.Rule, stringResource(R.string.md_rule), { vm.apply(MarkdownFormatting::horizontalRule) })
    }
}


/**
 * Resizes the window for the keyboard while this editor is open, so the toolbar
 * and the caret stay above it; the window's previous mode is restored on leaving.
 */
@Composable
private fun ResizeForKeyboard() {
    val activity = LocalContext.current as? Activity ?: return
    DisposableEffect(activity) {
        val window = activity.window
        val previous = window.attributes.softInputMode
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { window.setSoftInputMode(previous) }
    }
}
