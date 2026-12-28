// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.i18n.asString
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.slidesbridge.DeckMacros
import dev.kern.slidesbridge.Macro
import dev.kern.slidesbridge.MacroAnswer
import dev.kern.slidesbridge.MacroEvent
import dev.kern.slidesbridge.MacroNotice
import dev.kern.slidesbridge.NoticeKind

internal const val MACRO_CODE_TAG = "macroCode"
internal const val MACRO_CANCEL_TAG = "macroCancel"
internal const val MACRO_RUNNING_TAG = "macroRunning"
internal const val MACRO_INPUT_TAG = "macroInput"

/** The `vb` values a message box answers with. */
private const val VB_OK = 1
private const val VB_CANCEL = 2
private const val VB_ABORT = 3
private const val VB_RETRY = 4
private const val VB_IGNORE = 5
private const val VB_YES = 6
private const val VB_NO = 7

/** The low bits of a message box's `buttons` say which buttons it has. */
private const val BUTTON_SET = 0x0F

/** The `vbDefaultButton` bits: which button has the focus, from 0. */
private const val DEFAULT_BUTTON_SHIFT = 8
private const val DEFAULT_BUTTON_MASK = 0x03

/** The deck's macros, to pick one from. */
@Composable
internal fun MacroListSheet(found: DeckMacros, onPick: (Macro) -> Unit, onDismiss: () -> Unit) {
    ScrollingSheet(stringResource(R.string.slides_macros), onDismiss) {
        found.problem?.let { MacroLine(stringResource(R.string.slides_macros_problem, it.message), danger = true) }
        val pickable = found.macros.filterNot { it.takesShape }
        for (macro in pickable) {
            SheetActionRow(KernIcons.Play, macro.name, {
                onDismiss()
                onPick(macro)
            })
        }
        if (pickable.isEmpty() && found.problem == null) MacroLine(stringResource(R.string.slides_macros_none))
        for (macro in found.macros.filter { it.takesShape }) {
            SheetLabel(macro.name)
            MacroLine(stringResource(R.string.slides_macros_needs_shape))
        }
    }
}

/** What the macros ask on screen: whether to run, a box of the running one, its Stop and how it failed. */
@Composable
internal fun MacroOverlay(macros: SlideMacros) {
    macros.pending?.let { RunQuestion(macros, it) }
    if (macros.running != null) Running(macros)
    macros.box?.let { MacroBoxDialog(macros, it) }
    macros.failure?.let { failure ->
        val colors = KernTheme.colors
        AlertDialog(
            onDismissRequest = { macros.failure = null },
            containerColor = colors.surface,
            title = { Text(stringResource(R.string.slides_macro_failed_title), style = KernType.sectionTitle, color = colors.text) },
            text = { Text(failure.asString(), style = KernType.body, color = colors.textMid) },
            confirmButton = {
                TextButton(onClick = { macros.failure = null }) { Text(stringResource(R.string.common_ok), color = colors.accent) }
            },
        )
    }
}

/** The code and what to look at in it, before anything runs. Cancel has the focus. */
@Composable
private fun RunQuestion(macros: SlideMacros, pending: PendingMacro) {
    val found = macros.found ?: return
    val colors = KernTheme.colors
    val cancel = remember { FocusRequester() }
    val lines = remember(found) {
        found.modules.flatMap { module -> listOf(true to module.name) + module.source.lines().map { false to it } }
    }
    AlertDialog(
        onDismissRequest = macros::cancel,
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.slides_macros_run_title), style = KernType.sectionTitle, color = colors.text) },
        text = {
            Column {
                val problem = found.problem
                if (problem != null) {
                    Text(stringResource(R.string.slides_macros_problem, problem.message), style = KernType.body, color = colors.danger)
                } else {
                    Text(stringResource(R.string.slides_macros_run_body, pending.name), style = KernType.body, color = colors.textMid)
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).padding(top = 8.dp).testTag(MACRO_CODE_TAG)) {
                    items(found.notices) { Notice(it) }
                    items(lines) { (heading, text) ->
                        Text(
                            text,
                            style = if (heading) KernType.sectionLabel else KernType.meta,
                            color = if (heading) colors.textMid else colors.text,
                            modifier = if (heading) Modifier.padding(top = 10.dp, bottom = 4.dp) else Modifier,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (found.problem == null) {
                TextButton(onClick = macros::confirm) { Text(stringResource(R.string.slides_macros_run), color = colors.accent) }
            }
        },
        dismissButton = {
            TextButton(onClick = macros::cancel, modifier = Modifier.startsFocused(cancel).testTag(MACRO_CANCEL_TAG)) {
                Text(stringResource(R.string.common_cancel), color = colors.textMid)
            }
            Focus(cancel)
        },
    )
}

/** Gives [requester] the focus once its button is on screen. */
@Composable
private fun Focus(requester: FocusRequester) {
    LaunchedEffect(requester) { requester.requestFocus() }
}

/** Takes the focus from [requester], in touch mode too, where a button would otherwise refuse it. */
private fun Modifier.startsFocused(requester: FocusRequester) = focusRequester(requester).focusProperties { canFocus = true }

@Composable
private fun Notice(notice: MacroNotice) {
    val text = when (notice.kind) {
        NoticeKind.AUTOMATIC -> R.string.slides_macro_notice_automatic
        NoticeKind.REFUSED -> R.string.slides_macro_notice_refused
        NoticeKind.HIDDEN_TEXT -> R.string.slides_macro_notice_hidden
        NoticeKind.UNREADABLE -> R.string.slides_macro_notice_unreadable
    }
    Text(
        stringResource(text, notice.name, notice.module, notice.line),
        style = KernType.body,
        color = KernTheme.colors.danger,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

/**
 * Stands over the editor or the show while a macro runs, taking every touch, with Stop and Back to end it. A box of the
 * macro stands above it.
 */
@Composable
private fun Running(macros: SlideMacros) {
    val colors = KernTheme.colors
    BackHandler { macros.stop() }
    Box(
        Modifier
            .fillMaxSize()
            .testTag(MACRO_RUNNING_TAG)
            .pointerInput(Unit) { awaitEachGesture { do awaitPointerEvent().changes.forEach { it.consume() } while (true) } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            Modifier
                .navigationBarsPadding()
                .padding(16.dp)
                .background(colors.surface, RoundedCornerShape(12.dp))
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.slides_macro_running, macros.running.orEmpty()), style = KernType.body, color = colors.text)
            TextButton(onClick = macros::stop) { Text(stringResource(R.string.slides_macro_stop), color = colors.accent) }
        }
    }
}

@Composable
private fun MacroBoxDialog(macros: SlideMacros, box: MacroBox) {
    when (val event = box.event) {
        is MacroEvent.Message -> MessageBox(macros, event, box)
        is MacroEvent.Input -> InputBox(macros, event, box)
        is MacroEvent.Keep -> KeepBox(event, box)
        else -> Unit
    }
}

/** The buttons of a message box, by the set its `buttons` names, as their `vb` value and label. */
private fun boxButtons(buttons: Int): List<Pair<Int, Int>> = when (buttons and BUTTON_SET) {
    1 -> listOf(VB_OK to R.string.common_ok, VB_CANCEL to R.string.common_cancel)
    2 -> listOf(VB_ABORT to R.string.slides_macro_abort, VB_RETRY to R.string.slides_macro_retry, VB_IGNORE to R.string.slides_macro_ignore)
    3 -> listOf(VB_YES to R.string.slides_macro_yes, VB_NO to R.string.slides_macro_no, VB_CANCEL to R.string.common_cancel)
    4 -> listOf(VB_YES to R.string.slides_macro_yes, VB_NO to R.string.slides_macro_no)
    5 -> listOf(VB_RETRY to R.string.slides_macro_retry, VB_CANCEL to R.string.common_cancel)
    else -> listOf(VB_OK to R.string.common_ok)
}

/** The macro's words as PowerPoint shows them: plain text, with any kind of line end. */
private fun boxText(text: String) = text.replace("\r\n", "\n").replace('\r', '\n')

/** A `MsgBox`. Back answers Cancel where there is one, OK where that is all there is, and nothing otherwise. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageBox(macros: SlideMacros, event: MacroEvent.Message, box: MacroBox) {
    val colors = KernTheme.colors
    val buttons = boxButtons(event.buttons)
    val focused = ((event.buttons shr DEFAULT_BUTTON_SHIFT) and DEFAULT_BUTTON_MASK).coerceAtMost(buttons.lastIndex)
    val focus = remember(box) { FocusRequester() }
    val escape = buttons.firstOrNull { it.first == VB_CANCEL } ?: buttons.singleOrNull()
    AlertDialog(
        onDismissRequest = { escape?.let { box.answer(MacroAnswer.Button(it.first)) } },
        containerColor = colors.surface,
        title = event.title.takeIf { it.isNotEmpty() }?.let {
            { Text(it, style = KernType.sectionTitle, color = colors.text) }
        },
        text = {
            Text(
                boxText(event.prompt),
                style = KernType.body,
                color = colors.text,
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                StopButton(macros)
                buttons.forEachIndexed { index, (value, label) ->
                    TextButton(
                        onClick = { box.answer(MacroAnswer.Button(value)) },
                        modifier = if (index == focused) Modifier.startsFocused(focus) else Modifier,
                    ) { Text(stringResource(label), color = colors.accent) }
                }
            }
            Focus(focus)
        },
    )
}

/** An `InputBox`: a sheet, as other entry is. Closing it answers nothing typed, as Cancel does. */
@Composable
private fun InputBox(macros: SlideMacros, event: MacroEvent.Input, box: MacroBox) {
    val colors = KernTheme.colors
    var text by remember(box) { mutableStateOf(event.default) }
    ScrollingSheet(event.title, { box.answer(MacroAnswer.Text("")) }) {
        MacroLine(boxText(event.prompt))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            textStyle = KernType.body.copy(color = colors.text),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp).testTag(MACRO_INPUT_TAG),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.End) {
            StopButton(macros)
            TextButton(onClick = { box.answer(MacroAnswer.Text("")) }) {
                Text(stringResource(R.string.common_cancel), color = colors.textMid)
            }
            TextButton(onClick = { box.answer(MacroAnswer.Text(text)) }) {
                Text(stringResource(R.string.common_ok), color = colors.accent)
            }
        }
    }
}

/** A macro that failed or was stopped after changing the deck: whether what it did stays. Closing keeps it. */
@Composable
private fun KeepBox(event: MacroEvent.Keep, box: MacroBox) {
    val colors = KernTheme.colors
    AlertDialog(
        onDismissRequest = { box.answer(MacroAnswer.Keep(true)) },
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.slides_macro_keep_title), style = KernType.sectionTitle, color = colors.text) },
        text = {
            Text(
                stringResource(R.string.slides_macro_keep_body, event.error.message),
                style = KernType.body,
                color = colors.textMid,
            )
        },
        confirmButton = {
            TextButton(onClick = { box.answer(MacroAnswer.Keep(true)) }) {
                Text(stringResource(R.string.slides_macro_keep), color = colors.accent)
            }
        },
        dismissButton = {
            TextButton(onClick = { box.answer(MacroAnswer.Keep(false)) }) {
                Text(stringResource(R.string.common_undo), color = colors.textMid)
            }
        },
    )
}

@Composable
private fun StopButton(macros: SlideMacros) {
    TextButton(onClick = macros::stop) {
        Text(stringResource(R.string.slides_macro_stop), color = KernTheme.colors.danger)
    }
}

@Composable
private fun MacroLine(text: String, danger: Boolean = false) {
    val colors = KernTheme.colors
    Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp)) {
        Text(text, style = KernType.body, color = if (danger) colors.danger else colors.textMid)
    }
}
