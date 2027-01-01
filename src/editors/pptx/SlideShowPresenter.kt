// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.text.format.DateUtils
import android.view.Display
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.layout.OptionRow
import kotlinx.coroutines.delay

internal const val PRESENTER_TAG = "presenterView"

private const val NOTES_MIN_SP = 12f
private const val NOTES_MAX_SP = 32f
private const val NOTES_STEP_SP = 2f
private const val SECOND_MS = 1000L

/** The second screen an audience can watch, or null; it follows screens being plugged in and pulled out. */
@Composable
internal fun rememberAudienceDisplay(): Display? {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager }
    fun find() = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()
    var display by remember { mutableStateOf(find()) }
    DisposableEffect(manager) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                display = find()
            }

            override fun onDisplayRemoved(displayId: Int) {
                display = find()
            }

            override fun onDisplayChanged(displayId: Int) {
                display = find()
            }
        }
        manager.registerDisplayListener(listener, null)
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    return display
}

/** Draws [content] over the whole of [display], until it leaves the composition or the screen goes. */
@Composable
private fun OnDisplay(display: Display, content: @Composable () -> Unit) {
    val view = LocalView.current
    val context = LocalContext.current
    val parent = rememberCompositionContext()
    val latest = rememberUpdatedState(content)
    DisposableEffect(display) {
        val presentation = Presentation(context, display)
        val host = ComposeView(presentation.context)
        presentation.window?.decorView?.let { root ->
            root.setViewTreeLifecycleOwner(view.findViewTreeLifecycleOwner())
            root.setViewTreeSavedStateRegistryOwner(view.findViewTreeSavedStateRegistryOwner())
        }
        host.setParentCompositionContext(parent)
        host.setContent { latest.value() }
        presentation.setContentView(host)
        val shown = try {
            presentation.show()
            true
        } catch (e: WindowManager.InvalidDisplayException) {
            // The screen went between being listed and being drawn on: the show stays on the phone.
            false
        }
        onDispose {
            if (shown) presentation.dismiss()
            host.disposeComposition()
        }
    }
}

/**
 * The presenter's side: the current and next slide, the notes, the time, and the pen, pointer and blank pages. The
 * audience's slide goes to [display] while there is one.
 */
@Composable
internal fun PresenterView(vm: SlidesEditorViewModel, display: Display?, width: Float, height: Float) {
    val show = vm.show
    val colors = KernTheme.colors
    BackHandler { show.stop() }
    if (display != null) OnDisplay(display) { ShowSurface(show, width, height, Modifier.fillMaxSize()) }

    var started by rememberSaveable { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(SECOND_MS)
        }
    }
    var notesSize by rememberSaveable { mutableFloatStateOf(16f) }
    var listOpen by rememberSaveable { mutableStateOf(false) }
    val index = vm.slides.indexOfFirst { it.id == show.standing?.slide }

    Column(
        Modifier.fillMaxSize().background(colors.bg).safeDrawingPadding().padding(12.dp).testTag(PRESENTER_TAG),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val seconds = ((now - started) / SECOND_MS).coerceAtLeast(0)
            TextButton(onClick = { started = SystemClock.elapsedRealtime() }) {
                Text(DateUtils.formatElapsedTime(seconds))
            }
            TextButton(onClick = { listOpen = true }) {
                Text(stringResource(R.string.ppt_slide_counter, index + 1, vm.slides.size))
            }
            TextButton(onClick = { show.stop() }) { Text(stringResource(R.string.slides_show_end)) }
        }

        Box(Modifier.fillMaxWidth().aspectRatio(width / height)) {
            ShowSurface(
                show,
                width,
                height,
                Modifier
                    .fillMaxSize()
                    // With no second screen, this picture is the one the slide is painted for.
                    .showSize(display == null, show, width, height)
                    .showPointer(show, width, height)
                    .spokenShow(show, vm.slides.map { it.id }),
            )
            ShowTyping(show, width, height)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = show::previous) { Text(stringResource(R.string.ppt_prev_slide)) }
            TextButton(onClick = show::next) { Text(stringResource(R.string.ppt_next_slide)) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ToolButton(R.string.slides_show_pen, show.tool == ShowTool.PEN) { show.choose(ShowTool.PEN) }
            ToolButton(R.string.slides_show_laser, show.tool == ShowTool.LASER) { show.choose(ShowTool.LASER) }
            ToolButton(R.string.slides_show_black, show.standing?.blank == false) { show.blank(white = false) }
            ToolButton(R.string.slides_show_white, show.standing?.blank == true) { show.blank(white = true) }
        }

        show.standing?.following?.let { next ->
            LaunchedEffect(next) { vm.thumbnail(next) }
            vm.pictures.thumbnails[next]?.let {
                Image(
                    it.asImageBitmap(),
                    contentDescription = stringResource(R.string.slides_show_next_slide),
                    modifier = Modifier.height(90.dp).clickable(onClick = show::next),
                )
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { notesSize = (notesSize - NOTES_STEP_SP).coerceAtLeast(NOTES_MIN_SP) }) { Text(stringResource(R.string.slides_show_notes_smaller)) }
            TextButton(onClick = { notesSize = (notesSize + NOTES_STEP_SP).coerceAtMost(NOTES_MAX_SP) }) { Text(stringResource(R.string.slides_show_notes_larger)) }
        }
        Text(
            show.scene?.content?.notes.orEmpty(),
            style = KernType.body.copy(fontSize = notesSize.sp, lineHeight = (notesSize * 1.4f).sp),
            color = colors.text,
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        )
    }

    if (listOpen) {
        KernBottomSheet(onDismiss = { listOpen = false }, title = stringResource(R.string.ppt_all_slides)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                vm.slides.forEachIndexed { at, slide ->
                    OptionRow(
                        label = "${at + 1}. ${slide.name}",
                        selected = at == index,
                        onClick = {
                            listOpen = false
                            show.goTo(slide.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolButton(label: Int, on: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(stringResource(label), color = if (on) KernTheme.colors.accent else KernTheme.colors.text)
    }
}

/** Tells the show the size the slide is drawn at, where [decides]. */
private fun Modifier.showSize(decides: Boolean, show: SlideShow, width: Float, height: Float): Modifier =
    if (!decides) this else onSizeChanged { show.resize(showPlacing(Size(it.width.toFloat(), it.height.toFloat()), width, height).scale) }

/** A tap moves the show on; with the pen or the pointer chosen, the finger draws or points instead. */
private fun Modifier.showPointer(show: SlideShow, width: Float, height: Float): Modifier = pointerInput(show, show.tool) {
    fun placing() = showPlacing(Size(size.width.toFloat(), size.height.toFloat()), width, height)
    fun slideX(x: Float) = (x - placing().origin.x) / placing().scale
    fun slideY(y: Float) = (y - placing().origin.y) / placing().scale
    if (show.tool == ShowTool.NONE) {
        detectTapGestures { show.press(slideX(it.x), slideY(it.y)) }
    } else {
        awaitEachGesture {
            val down = awaitFirstDown()
            show.mark(slideX(down.position.x), slideY(down.position.y), start = true)
            down.consume()
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                show.mark(slideX(change.position.x), slideY(change.position.y), start = false)
                change.consume()
            }
            show.lift()
        }
    }
}
