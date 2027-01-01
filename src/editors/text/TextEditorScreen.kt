package dev.kern.editors.text

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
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
import dev.kern.shared.spell.SpellBar
import dev.kern.editors.markdown.MarkdownPreview
import dev.kern.shared.DocumentFormat
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.ui.EditorChrome
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.layout.Tool
import dev.kern.shared.ui.layout.rememberHidingBars
import dev.kern.shared.ui.cutoutSide
import dev.kern.shared.ui.marginPastCutout
import dev.kern.shared.ui.KernIcons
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

    // Only the preview's bars hide on a tap, and not while its text is selected.
    var selected by remember { mutableStateOf(false) }
    val hiding = rememberHidingBars(held = selected)
    // While finding the bar takes its own room, so that it covers no match.
    val bars = hiding.takeUnless { editing || vm.find.isOpen }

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
        find = vm,
        actions = if (vm.markdown) ({ ModeSwitch(vm) }) else null,
        notices = { Problems(vm) },
        tools = if (editing) sourceTools(vm) else emptyList(),
        picked = vm.spell.picked?.takeIf { editing }?.let { word -> { SpellBar(vm.spell, word, vm::replaceWord) } },
        bars = bars,
    ) { padding ->
        Box(Modifier.fillMaxSize().background(KernTheme.colors.bg)) {
            // Kept behind the editor once it has been shown, so switching back does not load
            // the page again; it takes the edited text when it is shown.
            var previewOpened by remember { mutableStateOf(false) }
            if (!editing && !previewOpened) previewOpened = true
            if (previewOpened) {
                PreviewPane(
                    vm,
                    hue,
                    hidden = editing,
                    padding = padding,
                    onTap = hiding::pageTapped,
                    onSelection = { selected = it },
                )
            }
            if (editing) SourceTextBox(vm, hue)
        }
    }
}

/** The Edit / Preview switch in the top bar: the eye shows the rendered page, the pen goes back to editing. */
@Composable
private fun ModeSwitch(vm: TextEditorViewModel) {
    val editing = vm.mode == TextEditorViewModel.Mode.EDIT
    KernIconButton(
        if (editing) KernIcons.Preview else KernIcons.Pen,
        stringResource(if (editing) R.string.text_mode_preview else R.string.text_mode_edit),
        onClick = { if (editing) vm.showPreview() else vm.showEditor() },
    )
}

/**
 * The problems that stay under the top bar: the syntax errors of the text being edited, or
 * what the rendered page could not show.
 */
@Composable
private fun Problems(vm: TextEditorViewModel) {
    if (vm.mode != TextEditorViewModel.Mode.EDIT) {
        if (vm.preview != null && vm.problems.isNotEmpty()) {
            ProblemNotice(vm.problems.map { problem -> MarkdownProblems.line(problem) to { vm.goToLine(problem.lines.first) } })
        }
        return
    }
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
}

@Composable
private fun PreviewPane(
    vm: TextEditorViewModel,
    hue: Color,
    hidden: Boolean,
    padding: PaddingValues,
    onTap: () -> Unit,
    onSelection: (Boolean) -> Unit,
) {
    val rendered = vm.preview
    if (rendered == null) {
        Box(Modifier.fillMaxSize().unplacedIf(hidden)) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = KernTheme.colors.accent)
        }
    } else {
        MarkdownPreview(
            rendered,
            KernTheme.colors,
            hue,
            Modifier
                .fillMaxSize()
                .unplacedIf(hidden)
                .padding(horizontal = marginPastCutout(cutoutSide(), own = 0.dp, inner = PREVIEW_PAGE_SIDE)),
            hidden = hidden,
            padding = padding,
            onTap = onTap,
            onSelection = onSelection,
            textScale = LocalKernSettings.current.textScale,
            findQuery = vm.previewQuery,
            findCurrent = vm.find.currentIn(vm.matchCount),
            onFindResult = { _, total -> vm.onPreviewFindResult(total) },
            onPageProblems = vm::onPageProblems,
            place = vm.places[PlaceKeeper.PREVIEW],
            onPlace = { vm.places.note(PlaceKeeper.PREVIEW to it) },
        )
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

/** Undo and redo; Markdown also has its edits. Plain text and code have only the two. */
@Composable
private fun sourceTools(vm: TextEditorViewModel): List<List<Tool>> {
    val history = listOf(
        Tool(KernIcons.Undo, stringResource(R.string.common_undo), vm::undo, enabled = vm.canUndo),
        Tool(KernIcons.Redo, stringResource(R.string.common_redo), vm::redo, enabled = vm.canRedo),
    )
    if (!vm.markdown) return listOf(history)
    fun inline(mark: Inline) = { vm.apply { t, s, e -> MarkdownFormatting.inline(t, s, e, mark) } }
    fun line(mark: LineMark) = { vm.apply { t, s, e -> MarkdownFormatting.lineMark(t, s, e, mark) } }
    return listOf(
        history,
        listOf(
            Tool(KernIcons.Bold, stringResource(R.string.fmt_bold), inline(Inline.BOLD)),
            Tool(KernIcons.Italic, stringResource(R.string.fmt_italic), inline(Inline.ITALIC)),
            Tool(KernIcons.Strikethrough, stringResource(R.string.fmt_strikethrough), inline(Inline.STRIKETHROUGH)),
            Tool(KernIcons.Code, stringResource(R.string.md_inline_code), inline(Inline.CODE)),
        ),
        listOf(
            Tool(KernIcons.Heading, stringResource(R.string.md_heading), { vm.apply(MarkdownFormatting::heading) }),
            Tool(KernIcons.Bullet, stringResource(R.string.md_bulleted_list), line(LineMark.BULLET)),
            Tool(KernIcons.NumberedList, stringResource(R.string.md_numbered_list), line(LineMark.NUMBERED)),
            Tool(KernIcons.Checklist, stringResource(R.string.md_task_list), line(LineMark.TASK)),
            Tool(KernIcons.Quote, stringResource(R.string.md_quote), line(LineMark.QUOTE)),
        ),
        listOf(
            Tool(KernIcons.Link, stringResource(R.string.md_link), { vm.apply(MarkdownFormatting::link) }),
            Tool(KernIcons.Image, stringResource(R.string.md_image), { vm.apply(MarkdownFormatting::image) }),
            Tool(KernIcons.CodeBlock, stringResource(R.string.md_code_block), { vm.apply(MarkdownFormatting::codeBlock) }),
            Tool(KernIcons.Table, stringResource(R.string.md_table), { vm.apply(MarkdownFormatting::table) }),
            Tool(KernIcons.Rule, stringResource(R.string.md_rule), { vm.apply(MarkdownFormatting::horizontalRule) }),
        ),
    )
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
