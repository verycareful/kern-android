// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.View
import android.widget.Magnifier
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kern.R
import dev.kern.i18n.asString
import dev.kern.shared.DocumentFormat
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.DocumentGeometry
import dev.kern.shared.ui.EditorChrome
import dev.kern.shared.ui.GoToPageDialog
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.PageUnit
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.shared.ui.layout.Pager
import dev.kern.shared.ui.layout.TabAction
import dev.kern.shared.ui.layout.Tool
import dev.kern.slidesbridge.Align
import dev.kern.slidesbridge.Backend
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Caret
import dev.kern.slidesbridge.EngineNames
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.RunChange
import dev.kern.slidesbridge.Toggle
import kotlin.math.min
import kotlin.math.roundToInt

private const val PPTX_MIME = "application/vnd.openxmlformats-officedocument.presentationml.presentation"

internal const val SLIDE_CANVAS_TAG = "slideCanvas"

private val CANVAS_PADDING = 16.dp
private val HANDLE_SIZE = 22.dp

/** How far from a handle's middle, in radii, a finger still takes hold of it. */
private const val TOUCH_REACH = 2.2f
private val CARET_WIDTH = 2.dp
private val OUTLINE_WIDTH = 1.dp

/** One blink of the caret, on and off. */
private const val BLINK_MS = 1000

private val FONT_SIZES = listOf(12f, 14f, 16f, 18f, 20f, 24f, 28f, 32f, 36f, 40f, 44f, 48f, 54f, 60f, 72f)

private val PALETTE = listOf(
    "000000", "FFFFFF", "E53935", "D81B60",
    "8E24AA", "5E35B1", "3949AB", "1E88E5",
    "00ACC1", "00897B", "43A047", "7CB342",
    "FDD835", "FB8C00", "F4511E", "6D4C41",
)

private enum class PickSheet { SIZE, COLOUR, ALIGN }

/** A presentation: the slide drawn by the engine, its text typed into in place, the slides along the bottom. */
@Composable
fun SlidesEditorScreen(filePath: String?, vm: SlidesEditorViewModel = viewModel()) {
    LaunchedEffect(filePath) { vm.start(filePath) }
    val hue = KernTheme.formatColor(DocumentFormat.POWERPOINT)
    var sheet by rememberSaveable { mutableStateOf<PickSheet?>(null) }
    var slidesOpen by rememberSaveable { mutableStateOf(false) }
    var goToOpen by rememberSaveable { mutableStateOf(false) }
    var problemsOpen by rememberSaveable { mutableStateOf(false) }
    var input by remember { mutableStateOf<SlideInputView?>(null) }

    BackHandler(enabled = vm.editor != null) {
        vm.endEditing()
        input?.hideKeyboard()
    }

    val count = vm.slides.size
    EditorChrome(
        title = vm.fileName.ifBlank { stringResource(R.string.ppt_default_title) },
        file = DocumentIo.fromRouteArgument(filePath),
        dirty = vm.dirty,
        loading = vm.loading,
        error = vm.error,
        hue = hue,
        onSave = vm::save,
        exportMimeType = PPTX_MIME,
        exportFileName = vm.fileName.ifBlank { "export.pptx" },
        onExportToUri = vm::exportTo,
        notices = { Notices(vm, onProblems = { problemsOpen = true }) },
        tools = slideTools(vm, onSheet = { sheet = it }),
        tabs = if (count == 0) {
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
                contents = TabAction(KernIcons.Slides, stringResource(R.string.ppt_all_slides)) { slidesOpen = true },
            )
        },
    ) {
        SlideSurface(vm, input, { input = it }, Modifier.fillMaxSize())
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
    if (slidesOpen) {
        SlideList(vm, onDismiss = { slidesOpen = false })
    }
    if (problemsOpen) {
        ProblemSheet(vm, onDismiss = { problemsOpen = false })
    }
    when (sheet) {
        PickSheet.SIZE -> SizeSheet(vm, onDismiss = { sheet = null })
        PickSheet.COLOUR -> ColourSheet(vm, onDismiss = { sheet = null })
        PickSheet.ALIGN -> AlignSheet(vm, onDismiss = { sheet = null })
        null -> Unit
    }
    vm.saveQuestion?.let { SaveQuestionDialog(it) }
}

@Composable
private fun slideTools(vm: SlidesEditorViewModel, onSheet: (PickSheet) -> Unit): List<List<Tool>> {
    val style = vm.overlay.style
    val typing = vm.editor != null
    val editable = !vm.readOnly
    fun tool(icon: ImageVector, label: String, action: () -> Unit, active: Boolean = false, enabled: Boolean = typing) =
        Tool(icon, label, action.takeIf { editable }, active = active, enabled = enabled)
    return listOf(
        listOf(
            tool(KernIcons.Undo, stringResource(R.string.common_undo), vm::undo, enabled = vm.canUndo),
            tool(KernIcons.Redo, stringResource(R.string.common_redo), vm::redo, enabled = vm.canRedo),
        ),
        listOf(
            tool(KernIcons.Bold, stringResource(R.string.fmt_bold), vm::toggleBold, active = style.bold == Toggle.ON),
            tool(KernIcons.Italic, stringResource(R.string.fmt_italic), vm::toggleItalic, active = style.italic == Toggle.ON),
            tool(
                KernIcons.Underline,
                stringResource(R.string.fmt_underline),
                vm::toggleUnderline,
                active = style.underline == Toggle.ON,
            ),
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
    vm.message?.let { line(it.asString(), stringResource(R.string.common_ok)) { vm.message = null } }
    if (vm.readOnly) line(stringResource(R.string.slides_read_only))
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
            itemsIndexed(problems) { _, problem ->
                val number = problem.slide?.let { id -> vm.slides.indexOfFirst { it.id == id } }?.takeIf { it >= 0 }
                val what = if (number == null) {
                    problem.what
                } else {
                    stringResource(R.string.slides_problem_on_slide, number + 1, problem.what)
                }
                Text(what, style = KernType.body, color = colors.text, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
    }
}

/** Every slide as a small picture; a tap goes to it. */
@Composable
private fun SlideList(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val colors = KernTheme.colors
    val size = vm.opened ?: return
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ppt_slides_title)) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            itemsIndexed(vm.slides) { index, slide ->
                val selected = index == vm.currentSlide
                val number = stringResource(R.string.slides_slide_number, index + 1)
                val label = if (slide.hidden) stringResource(R.string.slides_hidden_slide, number) else number
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            vm.goToSlide(index)
                            onDismiss()
                        }
                        .semantics { contentDescription = label }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "${index + 1}",
                        style = KernType.meta.copy(fontWeight = FontWeight.SemiBold),
                        color = if (selected) colors.accent else colors.textDim,
                        modifier = Modifier.width(32.dp),
                    )
                    LaunchedEffect(slide.id, slide.id in vm.pictures.thumbnails) { vm.thumbnail(slide.id) }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(size.width / size.height)
                            .background(Color.White)
                            .border(if (selected) 2.dp else 1.dp, if (selected) colors.accent else colors.borderSoft),
                    ) {
                        vm.pictures.thumbnails[slide.id]?.let {
                            Image(
                                it.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                alpha = if (slide.hidden) 0.4f else 1f,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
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
    val colors = KernTheme.colors
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ppt_font_color_title)) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .padding(bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PALETTE.forEach { hex ->
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(android.graphics.Color.parseColor("#$hex")))
                        .border(1.dp, colors.borderSoft, CircleShape)
                        .semantics { contentDescription = "#$hex" }
                        .clickable {
                            vm.style(RunChange(colour = hex))
                            onDismiss()
                        },
                )
            }
        }
    }
}

@Composable
private fun AlignSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val choices = listOf(
        Align.LEFT to stringResource(R.string.ppt_align_left),
        Align.CENTER to stringResource(R.string.ppt_align_center),
        Align.RIGHT to stringResource(R.string.ppt_align_right),
        Align.JUSTIFY to stringResource(R.string.ppt_align_justify),
    )
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ppt_align_title)) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            choices.forEach { (align, label) ->
                OptionRow(label, selected = vm.overlay.style.align == align) {
                    vm.align(align)
                    onDismiss()
                }
            }
        }
    }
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

/** Where the slide stands on the screen: [origin] in pixels of the canvas and [scale] in pixels to the point. */
private data class Placing(val origin: Offset, val scale: Float) {
    fun toSlide(at: Offset): Offset = (at - origin) / scale

    fun toScreen(x: Float, y: Float): Offset = origin + Offset(x * scale, y * scale)

    /** A point of [layer]'s own space on screen. */
    fun toScreen(layer: LayerInfo, x: Float, y: Float): Offset = layer.turned(x, y).let { toScreen(it.first, it.second) }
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
                    .semantics { contentDescription = vm.slideDescription() }
                    .slideTransform(viewport, { view }, { fitted })
                    .pointerInput(placing) {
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
                    // Last, so a finger on a selection handle drags it rather than tapping what is under it.
                    .pointerInput(vm) {
                        dragHandles(vm, { latest.value }) { finger ->
                            if (finger == null) magnifier?.dismissIfShown() else magnifier?.showOver(canvasInRoot + finger)
                        }
                    },
            ) {
                drawSlide(vm, placing, opened.width, opened.height)
                drawTyping(vm, placing, colors.accent)
            }

            AndroidView(
                factory = { context -> SlideInputView(context).also { onInput(it) } },
                update = { it.input = vm },
                modifier = Modifier.size(1.dp),
            )

            BlinkingCaret(vm, placing)
            SelectionMenu(vm, placing, canvasInRoot)
        }
    }

    val editor = vm.editor
    LaunchedEffect(editor, editor?.state) { input?.reportSelection() }
}

private fun SlidesEditorViewModel.slideDescription(): String {
    val content = content ?: return ""
    return content.layers.filter { it.alt.isNotBlank() }.joinToString(". ") { it.alt }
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
        for (layer in listOfNotNull(content.background) + content.layers) {
            val key = PictureKey(slide, layer.id)
            val pivot = Offset(layer.rect.x + layer.rect.width / 2, layer.rect.y + layer.rect.height / 2)
            withTransform({
                rotate(layer.rotation, pivot)
                scale(if (layer.flipHorizontal) -1f else 1f, if (layer.flipVertical) -1f else 1f, pivot)
            }) {
                val whole = vm.pictures.whole[key] ?: return@withTransform
                val sharp = vm.pictures.detail[key]?.takeIf { it.revision == whole.revision && it.bitmap != null }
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
private fun LayerPicture.target(): RectF {
    val scale = scale.toFloat()
    val width = bitmap?.width ?: 0
    val height = bitmap?.height ?: 0
    return RectF(left / scale, top / scale, (left + width) / scale, (top + height) / scale)
}

private fun DrawScope.drawPicture(picture: LayerPicture, paint: Paint) {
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
