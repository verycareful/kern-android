// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.KernIcons
import dev.kern.slidesbridge.ControlAlign
import dev.kern.slidesbridge.SlideControl
import kotlin.math.roundToInt

/** The layer kind of a label, command button or text box. */
internal const val CONTROL_KIND = "control"

/** A control's own inset, in points, as the engine draws its words. */
private const val INSET = 1.5f

private val DONE_SIZE = 48.dp

/** The text box control of slide [slide] being typed into. Nothing is changed in the deck until typing ends. */
class ControlTyping(val slide: Int, val control: SlideControl) {
    private val before = control.text.replace("\r\n", "\n").replace('\r', '\n')

    var text by mutableStateOf(before)

    val changed: Boolean get() = text != before

    /** The text as a Windows control holds it. */
    val stored: String get() = if (control.multiLine) text.replace("\n", "\r\n") else text.replace("\n", "")
}

/** The field over a text box of the shown slide, filling the box the show's picture is drawn in. */
@Composable
internal fun ShowTyping(show: SlideShow, width: Float, height: Float) {
    val typing = show.typing ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val area = with(LocalDensity.current) { Size(maxWidth.toPx(), maxHeight.toPx()) }
        key(typing) {
            ControlField(typing, showPlacing(area, width, height)) { if (show.typing === typing) show.endTyping() }
        }
    }
}

/**
 * A text field over the control typed into, where [placing] puts it. [onDone] is called when typing ends: by the
 * keyboard's key, by the button below it, or when the field loses the focus.
 */
@Composable
internal fun ControlField(typing: ControlTyping, placing: Placing, onDone: () -> Unit) {
    val control = typing.control
    val density = LocalDensity.current
    val from = placing.toScreen(control.box.x, control.box.y)
    val width = with(density) { (control.box.width * placing.scale).toDp() }
    val height = with(density) { (control.box.height * placing.scale).toDp() }
    val inset = with(density) { (INSET * placing.scale).toDp() }
    val done by rememberUpdatedState(onDone)
    val focus = remember(typing) { FocusRequester() }
    var value by remember(typing) { mutableStateOf(TextFieldValue(typing.text, TextRange(typing.text.length))) }
    var focused by remember(typing) { mutableStateOf(false) }
    LaunchedEffect(typing) { focus.requestFocus() }

    val style = with(density) {
        TextStyle(
            color = Color(control.foreColour),
            fontSize = (control.font.size * placing.scale).toSp(),
            fontWeight = FontWeight.Bold.takeIf { control.font.bold },
            fontStyle = FontStyle.Italic.takeIf { control.font.italic },
            textDecoration = TextDecoration.Underline.takeIf { control.font.underline },
            textAlign = when (control.align) {
                ControlAlign.LEFT -> TextAlign.Left
                ControlAlign.RIGHT -> TextAlign.Right
                ControlAlign.CENTRE -> TextAlign.Center
            },
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .offset { IntOffset(from.x.roundToInt(), from.y.roundToInt()) }
                .size(width, height)
                .graphicsLayer { rotationZ = control.rotation },
        ) {
            BasicTextField(
                value = value,
                onValueChange = {
                    value = it
                    typing.text = it.text
                },
                textStyle = style,
                cursorBrush = SolidColor(Color(control.foreColour)),
                singleLine = !control.multiLine,
                keyboardOptions = KeyboardOptions(imeAction = if (control.multiLine) ImeAction.Default else ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { done() }),
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(control.backColour))
                    .padding(inset)
                    .focusRequester(focus)
                    .onFocusChanged {
                        if (focused && !it.isFocused) done()
                        focused = it.isFocused
                    }
                    .semantics { contentDescription = control.name },
            )
        }
        // Below the box's end, or above it where there is no room: a box of several lines has no key that ends typing.
        val button = with(density) { DONE_SIZE.toPx() }
        val end = placing.toScreen(control.box.x + control.box.width, control.box.y + control.box.height)
        val below = end.y + button <= constraints.maxHeight
        val top = if (below) end.y else from.y - button
        KernIconButton(
            KernIcons.Check,
            stringResource(R.string.common_ok),
            onClick = { done() },
            modifier = Modifier
                .offset {
                    IntOffset(
                        (end.x - button).coerceIn(0f, maxOf(0f, constraints.maxWidth - button)).roundToInt(),
                        top.roundToInt(),
                    )
                }
                .size(DONE_SIZE)
                .background(Color.White),
        )
    }
}
