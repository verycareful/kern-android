// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.Cells
import dev.kern.slidesbridge.ChartOp
import dev.kern.slidesbridge.ColourRef
import dev.kern.slidesbridge.Depth
import dev.kern.slidesbridge.DiagramOp
import dev.kern.slidesbridge.Edge
import dev.kern.slidesbridge.MergeKind
import dev.kern.slidesbridge.NewFill
import dev.kern.slidesbridge.NewLine
import dev.kern.slidesbridge.NewShadow
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.PictureChange
import dev.kern.slidesbridge.Recolour
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.TableDetails
import dev.kern.slidesbridge.TableOp
import dev.kern.slidesbridge.TableStyleOptions
import dev.kern.slidesbridge.Target
import dev.kern.slidesbridge.TextAnchor
import dev.kern.slidesbridge.TextBoxChange
import dev.kern.slidesbridge.TextDirection
import dev.kern.slidesbridge.TextFit
import kotlin.math.roundToInt

/** The sheets of the slide's objects. */
enum class ObjectSheet { INSERT, TABLE_SIZE, FILL, LINE, EFFECTS, ARRANGE, PICTURE, TABLE, TEXT_BOX, ALT_TEXT, OBJECTS, SMARTART, SMARTART_INSERT, SMARTART_CHANGE, SMARTART_FROM_TEXT, CHART, CHART_INSERT, CHART_KIND, CHART_DATA, EQUATION, CAPTIONS, PLAYBACK, MODEL, THREE_D, EMBEDDED }

/** The colours offered for fills, lines, text and backgrounds. */
internal val PALETTE = listOf(
    "000000" to R.string.slides_colour_black,
    "FFFFFF" to R.string.slides_colour_white,
    "E53935" to R.string.slides_colour_red,
    "D81B60" to R.string.slides_colour_pink,
    "8E24AA" to R.string.slides_colour_purple,
    "5E35B1" to R.string.slides_colour_violet,
    "3949AB" to R.string.slides_colour_indigo,
    "1E88E5" to R.string.slides_colour_blue,
    "00ACC1" to R.string.slides_colour_cyan,
    "00897B" to R.string.slides_colour_teal,
    "43A047" to R.string.slides_colour_green,
    "7CB342" to R.string.slides_colour_light_green,
    "FDD835" to R.string.slides_colour_yellow,
    "FB8C00" to R.string.slides_colour_orange,
    "F4511E" to R.string.slides_colour_dark_orange,
    "6D4C41" to R.string.slides_colour_brown,
)

private val SHAPE_PRESETS = listOf(
    "rect" to R.string.slides_shape_rectangle,
    "roundRect" to R.string.slides_shape_rounded,
    "ellipse" to R.string.slides_shape_ellipse,
    "triangle" to R.string.slides_shape_triangle,
    "rtTriangle" to R.string.slides_shape_right_triangle,
    "diamond" to R.string.slides_shape_diamond,
    "parallelogram" to R.string.slides_shape_parallelogram,
    "pentagon" to R.string.slides_shape_pentagon,
    "hexagon" to R.string.slides_shape_hexagon,
    "star5" to R.string.slides_shape_star,
    "heart" to R.string.slides_shape_heart,
    "cloud" to R.string.slides_shape_cloud,
    "wedgeRectCallout" to R.string.slides_shape_callout,
    "rightArrow" to R.string.slides_shape_arrow_right,
    "leftArrow" to R.string.slides_shape_arrow_left,
    "upArrow" to R.string.slides_shape_arrow_up,
    "downArrow" to R.string.slides_shape_arrow_down,
)

private val LINE_WIDTHS = listOf(0.75, 1.0, 1.5, 2.25, 3.0, 4.5, 6.0)

private val DASHES = listOf(
    "solid" to R.string.slides_dash_solid,
    "dash" to R.string.slides_dash_dash,
    "sysDot" to R.string.slides_dash_dot,
    "dashDot" to R.string.slides_dash_dash_dot,
    "lgDash" to R.string.slides_dash_long,
)

private val LINE_ENDS = listOf(
    "none" to R.string.slides_end_none,
    "triangle" to R.string.slides_end_arrow,
    "stealth" to R.string.slides_end_stealth,
    "oval" to R.string.slides_end_oval,
)

private val TRANSPARENCIES = listOf(0.0, 0.25, 0.5, 0.75)

private const val MOST_ROWS = 20
private const val MOST_COLUMNS = 12

private val PICTURE_DPI = listOf(96, 150, 220)

private const val NO_WARP = "textNoShape"

/** An embedded file is handed over as bytes: nothing but its name says what it is. */
private const val EMBEDDED_MIME = "application/octet-stream"

/** The WordArt shapes offered, by their names in the file. */
private val TEXT_SHAPES = listOf(
    "textArchUp" to R.string.slides_warp_arch_up,
    "textArchDown" to R.string.slides_warp_arch_down,
    "textCircle" to R.string.slides_warp_circle,
    "textWave1" to R.string.slides_warp_wave,
    "textInflate" to R.string.slides_warp_inflate,
    "textDeflate" to R.string.slides_warp_deflate,
    "textSlantUp" to R.string.slides_warp_slant_up,
    "textSlantDown" to R.string.slides_warp_slant_down,
    "textChevron" to R.string.slides_warp_chevron,
    "textTriangle" to R.string.slides_warp_triangle,
)

/** A sheet of rows and controls that scrolls when it is taller than the screen. */
@Composable
internal fun ScrollingSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    KernBottomSheet(onDismiss = onDismiss, title = title) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp), content = content)
    }
}

@Composable
internal fun SheetLabel(text: String) {
    Text(text, style = KernType.meta, color = KernTheme.colors.textMid, modifier = Modifier.padding(start = 22.dp, top = 10.dp, bottom = 4.dp))
}

/** The palette in a row; a tap picks the colour as `RRGGBB`. */
@Composable
internal fun Swatches(onPick: (String) -> Unit) {
    val colors = KernTheme.colors
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PALETTE.forEach { (hex, name) ->
            val spoken = stringResource(name)
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(android.graphics.Color.parseColor("#$hex")))
                    .border(1.dp, colors.borderSoft, CircleShape)
                    .semantics { contentDescription = spoken }
                    .clickable { onPick(hex) },
            )
        }
    }
}

/** A row of choices a finger picks one of. */
@Composable
internal fun Choices(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val colors = KernTheme.colors
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        labels.forEachIndexed { index, label ->
            TextButton(onClick = { onPick(index) }) {
                Text(label, style = KernType.chip, color = if (index == selected) colors.accent else colors.textMid)
            }
        }
    }
}

/** A sheet action that closes the sheet once it is done. */
@Composable
private fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, danger: Boolean = false, onClick: () -> Unit) {
    SheetActionRow(icon, stringResource(label), onClick, danger = danger)
}

@Composable
internal fun ObjectSheets(
    vm: SlidesEditorViewModel,
    sheet: ObjectSheet?,
    onSheet: (ObjectSheet?) -> Unit,
    onPicture: () -> Unit,
    onModel: () -> Unit,
    onMedia: () -> Unit,
) {
    val close = { onSheet(null) }
    when (sheet) {
        ObjectSheet.INSERT -> InsertSheet(vm, close, onPicture, onModel, onMedia, onSheet)
        ObjectSheet.PLAYBACK -> PlaybackSheet(vm, close)
        ObjectSheet.EMBEDDED -> EmbeddedSheet(vm, close)
        ObjectSheet.TABLE_SIZE -> TableSizeSheet(vm, close)
        ObjectSheet.FILL -> FillSheet(vm, close)
        ObjectSheet.LINE -> LineSheet(vm, close)
        ObjectSheet.EFFECTS -> EffectsSheet(vm, close) { onSheet(ObjectSheet.THREE_D) }
        ObjectSheet.THREE_D -> ThreeDSheet(vm, close)
        ObjectSheet.ARRANGE -> ArrangeSheet(vm, close, onSheet)
        ObjectSheet.PICTURE -> PictureSheet(vm, close)
        ObjectSheet.TABLE -> TableSheet(vm, close)
        ObjectSheet.TEXT_BOX -> TextBoxSheet(vm, close)
        ObjectSheet.ALT_TEXT -> AltTextSheet(vm, close)
        ObjectSheet.OBJECTS -> ObjectListSheet(vm, close)
        ObjectSheet.SMARTART -> DiagramSheet(vm, close, onSheet)
        ObjectSheet.SMARTART_INSERT -> DiagramGallerySheet(vm, close) { vm.endEditing(); vm.objects.insertDiagram(it) }
        ObjectSheet.SMARTART_CHANGE -> DiagramGallerySheet(vm, close) { vm.diagrams.apply(DiagramOp.SetLayout(it)) }
        ObjectSheet.SMARTART_FROM_TEXT -> DiagramGallerySheet(vm, close) { vm.endEditing(); vm.diagrams.apply(DiagramOp.FromText(it)) }
        ObjectSheet.CHART -> ChartSheet(vm, close, onSheet)
        ObjectSheet.CAPTIONS -> CaptionSheet(vm, close)
        ObjectSheet.MODEL -> ModelSheet(vm, close)
        ObjectSheet.CHART_INSERT -> ChartKindSheet(INSERT_KINDS, close) { kind, stacking -> vm.endEditing(); vm.objects.insertChart(kind, stacking) }
        ObjectSheet.CHART_KIND -> ChartKindSheet(CHANGE_KINDS, close) { kind, stacking -> vm.charts.apply(ChartOp.SetKind(kind, stacking)) }
        ObjectSheet.CHART_DATA -> ChartDataSheet(vm, close)
        ObjectSheet.EQUATION -> EquationSheet(vm, close)
        null -> Unit
    }
}

/** Opens the picker for a picture file, and puts what is picked on the slide. */
/** Every picture, and the types a phone may give an EMF or WMF, which are not under `image/`. */
internal val INSERT_PICTURES = arrayOf(
    "image/*", "application/emf", "application/x-emf", "application/x-msmetafile", "application/wmf", "application/x-wmf",
)

@Composable
internal fun rememberPicturePicker(types: Array<String> = arrayOf("image/*"), onPicked: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onPicked) }
    return { launcher.launch(types) }
}

@Composable
private fun InsertSheet(
    vm: SlidesEditorViewModel,
    onDismiss: () -> Unit,
    onPicture: () -> Unit,
    onModel: () -> Unit,
    onMedia: () -> Unit,
    onSheet: (ObjectSheet) -> Unit,
) {
    ScrollingSheet(stringResource(R.string.slides_insert), onDismiss) {
        Action(KernIcons.Play, R.string.slides_insert_media) {
            onMedia()
            onDismiss()
        }
        Action(KernIcons.Image, R.string.slides_insert_picture) {
            onPicture()
            onDismiss()
        }
        Action(KernIcons.RotateRight, R.string.slides_model) {
            onModel()
            onDismiss()
        }
        Action(KernIcons.Table, R.string.slides_insert_table) { onSheet(ObjectSheet.TABLE_SIZE) }
        Action(KernIcons.LineStyle, R.string.slides_insert_line) {
            vm.endEditing()
            vm.objects.insertLine()
            onDismiss()
        }
        Action(KernIcons.Equation, R.string.slides_equation) {
            vm.equations.open()
            onSheet(ObjectSheet.EQUATION)
        }
        Action(KernIcons.Chart, R.string.slides_chart) { onSheet(ObjectSheet.CHART_INSERT) }
        Action(KernIcons.SmartArt, R.string.slides_smartart) { onSheet(ObjectSheet.SMARTART_INSERT) }
        if (vm.objects.details?.textBox != null) {
            Action(KernIcons.SmartArt, R.string.slides_smartart_from_text) { onSheet(ObjectSheet.SMARTART_FROM_TEXT) }
        }
        Action(KernIcons.Arrange, R.string.slides_objects) { onSheet(ObjectSheet.OBJECTS) }
        SheetLabel(stringResource(R.string.slides_insert_shape))
        SHAPE_PRESETS.forEach { (preset, name) ->
            OptionRow(stringResource(name), selected = false) {
                vm.endEditing()
                vm.objects.insertShape(preset)
                onDismiss()
            }
        }
    }
}

/** The preset shapes under [title], picked for the selected object. */
@Composable
private fun ShapeChoices(title: Int, onPick: (String) -> Unit) {
    SheetLabel(stringResource(title))
    SHAPE_PRESETS.forEach { (preset, name) ->
        OptionRow(stringResource(name), selected = false) { onPick(preset) }
    }
}

@Composable
internal fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    val colors = KernTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = KernType.body, color = colors.text, modifier = Modifier.weight(1f))
        val less = stringResource(R.string.slides_fewer, label)
        val more = stringResource(R.string.slides_more, label)
        TextButton(onClick = { onChange(value - 1) }, enabled = value > range.first, modifier = Modifier.semantics { contentDescription = less }) {
            Text("-", style = KernType.sectionTitle)
        }
        Text("$value", style = KernType.body, color = colors.text)
        TextButton(onClick = { onChange(value + 1) }, enabled = value < range.last, modifier = Modifier.semantics { contentDescription = more }) {
            Text("+", style = KernType.sectionTitle)
        }
    }
}

@Composable
private fun TableSizeSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    var rows by rememberSaveable { mutableIntStateOf(3) }
    var columns by rememberSaveable { mutableIntStateOf(3) }
    ScrollingSheet(stringResource(R.string.slides_insert_table), onDismiss) {
        Stepper(stringResource(R.string.slides_rows), rows, 1..MOST_ROWS) { rows = it }
        Stepper(stringResource(R.string.slides_columns), columns, 1..MOST_COLUMNS) { columns = it }
        Action(KernIcons.Table, R.string.slides_insert) {
            vm.endEditing()
            vm.objects.insertTable(rows, columns)
            onDismiss()
        }
    }
}

@Composable
private fun FillSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    var transparency by rememberSaveable { mutableFloatStateOf(0f) }
    fun fill(fill: NewFill) {
        vm.objects.apply(ObjectOp.SetFill(vm.objects.selected, fill))
        onDismiss()
    }
    val current = vm.objects.details?.fill?.colour
    ScrollingSheet(stringResource(R.string.slides_fill), onDismiss) {
        SheetLabel(stringResource(R.string.slides_transparency))
        Choices(
            TRANSPARENCIES.map { "${(it * 100).roundToInt()}%" },
            TRANSPARENCIES.indexOf(transparency.toDouble()),
        ) { transparency = TRANSPARENCIES[it].toFloat() }
        Swatches { fill(NewFill.Solid(ColourRef.Rgb(it), transparency.toDouble())) }
        SheetLabel(stringResource(R.string.slides_gradient))
        Swatches { fill(NewFill.Gradient(listOf(0.0 to ColourRef.Rgb(it), 1.0 to ColourRef.Rgb("FFFFFF")), 90.0)) }
        SheetLabel(stringResource(R.string.slides_pattern))
        Swatches { fill(NewFill.Pattern("wdUpDiag", ColourRef.Rgb(it), ColourRef.Rgb("FFFFFF"))) }
        PictureFills(vm, vm.objects.selected, onDismiss)
        if (current != null) {
            OptionRow(stringResource(R.string.slides_keep_colour), selected = false) {
                fill(NewFill.Solid(current.asRef(), transparency.toDouble()))
            }
        }
        OptionRow(stringResource(R.string.slides_no_fill), selected = vm.objects.details?.fill?.kind == "none") { fill(NewFill.None) }
        OptionRow(stringResource(R.string.slides_automatic), selected = false) { fill(NewFill.Inherited) }
    }
}

/** A picture stretched or tiled over [shapes], or with none behind the slide. */
@Composable
internal fun EmbeddedSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val shape = vm.objects.selected.singleOrNull() ?: return
    val name = remember(shape, vm.content) { vm.embeddedName(shape) } ?: return
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(EMBEDDED_MIME)) { uri ->
        uri?.let { vm.saveEmbedded(shape, it) }
        onDismiss()
    }
    ScrollingSheet(name, onDismiss) {
        SheetActionRow(KernIcons.Save, stringResource(R.string.slides_save_embedded), { save.launch(name) })
    }
}

@Composable
internal fun PictureFills(vm: SlidesEditorViewModel, shapes: List<Int>, onDismiss: () -> Unit) {
    var tile by remember { mutableStateOf(false) }
    val pick = rememberPicturePicker {
        vm.pictureFill(shapes, it, tile)
        onDismiss()
    }
    SheetActionRow(KernIcons.Image, stringResource(R.string.slides_picture_fill), {
        tile = false
        pick()
    })
    SheetActionRow(KernIcons.Image, stringResource(R.string.slides_picture_tiled), {
        tile = true
        pick()
    })
}

@Composable
private fun LineSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    fun line(line: NewLine) {
        vm.objects.apply(ObjectOp.SetLine(vm.objects.selected, line))
    }
    val now = vm.objects.details?.line
    ScrollingSheet(stringResource(R.string.slides_line), onDismiss) {
        Swatches { line(NewLine(fill = NewFill.Solid(ColourRef.Rgb(it)))) }
        SheetLabel(stringResource(R.string.slides_line_width))
        Choices(LINE_WIDTHS.map { stringResource(R.string.slides_points, trimmed(it)) }, LINE_WIDTHS.indexOfFirst { it.toFloat() == now?.width }) {
            line(NewLine(width = LINE_WIDTHS[it]))
        }
        SheetLabel(stringResource(R.string.slides_line_dash))
        Choices(DASHES.map { stringResource(it.second) }, DASHES.indexOfFirst { it.first == now?.dash }) {
            line(NewLine(dash = DASHES[it].first))
        }
        if (vm.objects.single?.kind == "connector") {
            SheetLabel(stringResource(R.string.slides_line_start))
            Choices(LINE_ENDS.map { stringResource(it.second) }, LINE_ENDS.indexOfFirst { it.first == now?.start }) {
                line(NewLine(start = LINE_ENDS[it].first))
            }
            SheetLabel(stringResource(R.string.slides_line_end))
            Choices(LINE_ENDS.map { stringResource(it.second) }, LINE_ENDS.indexOfFirst { it.first == now?.end }) {
                line(NewLine(end = LINE_ENDS[it].first))
            }
        }
        OptionRow(stringResource(R.string.slides_no_line), selected = now?.paint?.kind == "none") { line(NewLine(fill = NewFill.None)) }
        OptionRow(stringResource(R.string.slides_automatic), selected = false) { line(NewLine(fill = NewFill.Inherited)) }
    }
}

private fun trimmed(value: Double) = if (value == value.toInt().toDouble()) value.toInt().toString() else value.toString()

internal val SHADOW = NewShadow(ColourRef.Rgb("000000"), transparency = 0.6, blur = 4.0, distance = 3.0, direction = 45.0)
internal const val GLOW_RADIUS = 8.0
private const val SOFT_EDGE = 5.0

@Composable
private fun EffectsSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit, onThreeD: () -> Unit) {
    val now = vm.objects.details?.effects
    ScrollingSheet(stringResource(R.string.slides_effects), onDismiss) {
        OptionRow(stringResource(R.string.slides_shadow), selected = now?.shadow != null) {
            vm.objects.effects { it.copy(shadow = if (it.shadow == null) SHADOW else null) }
        }
        OptionRow(stringResource(R.string.slides_blur), selected = now?.blur != null) {
            vm.objects.effects { it.copy(blur = if (it.blur == null) SOFT_EDGE else null) }
        }
        OptionRow(stringResource(R.string.slides_soft_edges), selected = now?.softEdge != null) {
            vm.objects.effects { it.copy(softEdge = if (it.softEdge == null) SOFT_EDGE else null) }
        }
        OptionRow(stringResource(R.string.slides_reflection), selected = now?.reflection == true) {
            vm.objects.effects { it.copy(reflection = !it.reflection) }
        }
        SheetLabel(stringResource(R.string.slides_glow))
        Swatches { hex -> vm.objects.effects { it.copy(glow = ColourRef.Rgb(hex) to GLOW_RADIUS) } }
        if (now?.glow != null) {
            OptionRow(stringResource(R.string.slides_no_glow), selected = false) { vm.objects.effects { it.copy(glow = null) } }
        }
        Action(KernIcons.Effects, R.string.slides_3d, onClick = onThreeD)
    }
}

@Composable
private fun ArrangeSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit, onSheet: (ObjectSheet?) -> Unit) {
    val objects = vm.objects
    val shapes = objects.selected
    val several = shapes.size > 1
    fun apply(op: ObjectOp) {
        objects.apply(op)
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.slides_arrange), onDismiss) {
        val kind = objects.details?.kind
        val shape = objects.selected.singleOrNull()
        var changingShape by remember { mutableStateOf(false) }
        if (kind == "shape" && shape != null) {
            if (changingShape) {
                ShapeChoices(R.string.slides_change_shape) { apply(ObjectOp.SetShape(shape, it)) }
                return@ScrollingSheet
            }
            OptionRow(stringResource(R.string.slides_change_shape), selected = false) { changingShape = true }
        }
        val picked = objects.pickedPoint?.takeIf { objects.editingPoints }
        if (picked != null && shape != null) {
            SheetActionRow(KernIcons.Plus, stringResource(R.string.slides_add_point), {
                apply(ObjectOp.AddPoint(shape, picked.path, picked.command))
            })
            SheetActionRow(KernIcons.Trash, stringResource(R.string.slides_remove_point), {
                apply(ObjectOp.RemovePoint(shape, picked.path, picked.command))
            })
        }
        if (objects.details?.points?.isNotEmpty() == true) {
            OptionRow(stringResource(R.string.slides_edit_points), selected = objects.editingPoints) {
                objects.editingPoints = !objects.editingPoints
                onDismiss()
            }
        }
        if (objects.details?.points?.isEmpty() == true && kind == "shape" && shape != null) {
            OptionRow(stringResource(R.string.slides_edit_points), selected = false) {
                objects.apply(ObjectOp.MakeFreeform(shape))
                objects.editingPoints = true
                onDismiss()
            }
        }
        val join = remember(shapes) { objects.joining() }
        if (join != null) Action(KernIcons.LineStyle, R.string.slides_connect) { apply(join) }
        OptionRow(stringResource(R.string.slides_select_more), selected = objects.picking) {
            objects.picking = !objects.picking
            onDismiss()
        }
        Action(KernIcons.ArrowUp, R.string.slides_bring_front) { apply(ObjectOp.Order(shapes, Depth.FRONT)) }
        Action(KernIcons.ArrowUp, R.string.slides_bring_forward) { apply(ObjectOp.Order(shapes, Depth.FORWARD)) }
        Action(KernIcons.ArrowDown, R.string.slides_send_backward) { apply(ObjectOp.Order(shapes, Depth.BACKWARD)) }
        Action(KernIcons.ArrowDown, R.string.slides_send_back) { apply(ObjectOp.Order(shapes, Depth.BACK)) }
        if (several) {
            Action(KernIcons.Arrange, R.string.slides_group) { apply(ObjectOp.Group(shapes)) }
        }
        if (objects.single?.kind == "group") {
            Action(KernIcons.Arrange, R.string.slides_ungroup) { apply(ObjectOp.Ungroup(shapes.single())) }
        }
        SheetLabel(stringResource(if (several) R.string.slides_align_together else R.string.slides_align_to_slide))
        val edges = listOf(
            Edge.LEFT to R.string.ppt_align_left,
            Edge.CENTRE to R.string.ppt_align_center,
            Edge.RIGHT to R.string.ppt_align_right,
            Edge.TOP to R.string.ppt_align_top,
            Edge.MIDDLE to R.string.ppt_align_middle,
            Edge.BOTTOM to R.string.ppt_align_bottom,
        )
        Choices(edges.map { stringResource(it.second) }, -1) { apply(ObjectOp.Align(shapes, edges[it].first, toSlide = !several)) }
        if (shapes.size > 2) {
            Action(KernIcons.AlignJustify, R.string.slides_distribute_across) { apply(ObjectOp.Distribute(shapes, across = true, toSlide = false)) }
            Action(KernIcons.AlignJustify, R.string.slides_distribute_down) { apply(ObjectOp.Distribute(shapes, across = false, toSlide = false)) }
        }
        Action(KernIcons.RotateRight, R.string.slides_turn_right) { apply(ObjectOp.Rotate(shapes, 90f)) }
        Action(KernIcons.RotateLeft, R.string.slides_turn_left) { apply(ObjectOp.Rotate(shapes, -90f)) }
        Action(KernIcons.Move, R.string.slides_flip_across) { apply(ObjectOp.Flip(shapes, horizontal = true)) }
        Action(KernIcons.Move, R.string.slides_flip_down) { apply(ObjectOp.Flip(shapes, horizontal = false)) }
        if (several) {
            SheetLabel(stringResource(R.string.slides_merge_shapes))
            val merges = listOf(
                MergeKind.UNION to R.string.slides_merge_union,
                MergeKind.COMBINE to R.string.slides_merge_combine,
                MergeKind.FRAGMENT to R.string.slides_merge_fragment,
                MergeKind.INTERSECT to R.string.slides_merge_intersect,
                MergeKind.SUBTRACT to R.string.slides_merge_subtract,
            )
            Choices(merges.map { stringResource(it.second) }, -1) { apply(ObjectOp.Merge(shapes, merges[it].first)) }
        }
        Action(KernIcons.Copy, R.string.slides_duplicate) {
            objects.duplicate()
            onDismiss()
        }
        Action(KernIcons.Copy, R.string.slides_copy_object) {
            objects.copy()
            onDismiss()
        }
        Action(KernIcons.Paste, R.string.slides_paste_object) {
            objects.paste()
            onDismiss()
        }
        Action(KernIcons.Preview, R.string.slides_hide_object) { apply(ObjectOp.SetHidden(shapes, hidden = true)) }
        Action(KernIcons.List, R.string.slides_objects) { onSheet(ObjectSheet.OBJECTS) }
    }
}

/** Every object of the slide: a tap selects a shown one, and shows a hidden one. */
@Composable
private fun ObjectListSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    var entries by remember { mutableStateOf(vm.objects.all()) }
    ScrollingSheet(stringResource(R.string.slides_objects), onDismiss) {
        entries.forEach { entry ->
            val name = if (entry.hidden) stringResource(R.string.slides_hidden_object, entry.name) else entry.name
            OptionRow(name, selected = entry.shape in vm.objects.selected) {
                if (entry.hidden) {
                    vm.objects.apply(ObjectOp.SetHidden(listOf(entry.shape), hidden = false))
                    entries = vm.objects.all()
                } else {
                    vm.endEditing()
                    vm.objects.select(listOf(entry.group ?: entry.shape))
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun PictureSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, onDone: () -> Unit) {
    SheetLabel("$label ${(value * 100).roundToInt()}%")
    Slider(
        value = value,
        onValueChange = onChange,
        onValueChangeFinished = onDone,
        valueRange = range,
        modifier = Modifier.padding(horizontal = 22.dp).semantics { contentDescription = label },
    )
}

@Composable
private fun PictureSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val shape = vm.objects.selected.singleOrNull() ?: return
    fun change(change: PictureChange) {
        vm.objects.apply(ObjectOp.SetPicture(shape, change))
    }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(0f) }
    var transparency by remember { mutableFloatStateOf(0f) }
    var left by remember { mutableFloatStateOf(0f) }
    var top by remember { mutableFloatStateOf(0f) }
    var right by remember { mutableFloatStateOf(0f) }
    var bottom by remember { mutableFloatStateOf(0f) }
    fun crop() = change(PictureChange.Crop(left.toDouble(), top.toDouble(), right.toDouble(), bottom.toDouble()))
    fun light() = change(PictureChange.Light(brightness.toDouble(), contrast.toDouble()))
    ScrollingSheet(stringResource(R.string.slides_picture), onDismiss) {
        SheetLabel(stringResource(R.string.slides_crop))
        PictureSlider(stringResource(R.string.ppt_align_left), left, 0f..0.45f, { left = it }, ::crop)
        PictureSlider(stringResource(R.string.ppt_align_top), top, 0f..0.45f, { top = it }, ::crop)
        PictureSlider(stringResource(R.string.ppt_align_right), right, 0f..0.45f, { right = it }, ::crop)
        PictureSlider(stringResource(R.string.ppt_align_bottom), bottom, 0f..0.45f, { bottom = it }, ::crop)
        PictureSlider(stringResource(R.string.slides_brightness), brightness, -1f..1f, { brightness = it }, ::light)
        PictureSlider(stringResource(R.string.slides_contrast), contrast, -1f..1f, { contrast = it }, ::light)
        PictureSlider(stringResource(R.string.slides_transparency), transparency, 0f..1f, { transparency = it }) {
            change(PictureChange.Transparency(transparency.toDouble()))
        }
        SheetLabel(stringResource(R.string.slides_recolour))
        val tones = listOf(
            Recolour.NONE to R.string.slides_recolour_none,
            Recolour.GRAYSCALE to R.string.slides_recolour_gray,
            Recolour.WASHOUT to R.string.slides_recolour_washout,
        )
        Choices(tones.map { stringResource(it.second) }, -1) { change(PictureChange.Colours(tones[it].first)) }
        SheetLabel(stringResource(R.string.slides_compress))
        Choices(PICTURE_DPI.map { stringResource(R.string.slides_dpi, it) }, -1) {
            vm.objects.apply(ObjectOp.CompressPictures(listOf(shape), PICTURE_DPI[it]))
            onDismiss()
        }
        ShapeChoices(R.string.slides_crop_shape) { preset ->
            vm.objects.apply(ObjectOp.SetShape(shape, preset))
            onDismiss()
        }
    }
}

@Composable
private fun TableSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val table = vm.objects.details?.table ?: return
    val cell = vm.editor?.target?.cell
    fun apply(op: TableOp) {
        vm.endEditing()
        vm.objects.table(op)
        onDismiss()
    }
    var style by remember { mutableStateOf(TableStyleOptions(firstRow = true, bandedRows = true)) }
    ScrollingSheet(stringResource(R.string.slides_table), onDismiss) {
        val row = cell?.first
        val column = cell?.second
        Action(KernIcons.Plus, R.string.slides_row_above) { apply(TableOp.InsertRows(row ?: 0)) }
        Action(KernIcons.Plus, R.string.slides_row_below) { apply(TableOp.InsertRows(row?.plus(1) ?: table.rows)) }
        Action(KernIcons.Plus, R.string.slides_column_left) { apply(TableOp.InsertColumns(column ?: 0)) }
        Action(KernIcons.Plus, R.string.slides_column_right) { apply(TableOp.InsertColumns(column?.plus(1) ?: table.columns)) }
        if (row != null && column != null) {
            if (table.rows > 1) Action(KernIcons.Trash, R.string.slides_delete_row, danger = true) { apply(TableOp.DeleteRows(row)) }
            if (table.columns > 1) Action(KernIcons.Trash, R.string.slides_delete_column, danger = true) { apply(TableOp.DeleteColumns(column)) }
            val merged = table.merged.firstOrNull { it.row == row && it.column == column }
            val rows = merged?.rows ?: 1
            val columns = merged?.columns ?: 1
            if (column + columns < table.columns) {
                Action(KernIcons.Merge, R.string.slides_merge_right) { apply(TableOp.Merge(Cells(row, column, rows, columns + 1))) }
            }
            if (row + rows < table.rows) {
                Action(KernIcons.Merge, R.string.slides_merge_down) { apply(TableOp.Merge(Cells(row, column, rows + 1, columns))) }
            }
            Action(KernIcons.Split, R.string.slides_split_cell) {
                apply(if (merged != null) TableOp.Split(row, column, 1, 1) else TableOp.Split(row, column, 1, 2))
            }
        }
        val cells = if (row != null && column != null) Cells(row, column) else Cells(0, 0, table.rows, table.columns)
        SheetLabel(stringResource(R.string.slides_cell_fill))
        Swatches { apply(TableOp.CellFill(cells, NewFill.Solid(ColourRef.Rgb(it)))) }
        OptionRow(stringResource(R.string.slides_no_fill), selected = false) { apply(TableOp.CellFill(cells, NewFill.None)) }
        SheetLabel(stringResource(R.string.slides_borders))
        Choices(listOf(stringResource(R.string.slides_all_borders), stringResource(R.string.slides_no_borders)), -1) {
            val line = if (it == 0) NewLine(NewFill.Solid(ColourRef.Rgb("000000")), width = 1.0) else NewLine(NewFill.None)
            apply(TableOp.Borders(Cells(0, 0, table.rows, table.columns), line))
        }
        TableSizes(table, row, column) { ops ->
            vm.endEditing()
            vm.change(ops.map { SlideEdit.Objects(vm.slideId ?: return@TableSizes, ObjectOp.Table(vm.objects.selected.single(), it)) })
            onDismiss()
        }
        CellText(cells, ::apply)
        val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
        Action(KernIcons.Paste, R.string.slides_paste_cells) {
            val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            if (!text.isNullOrEmpty()) apply(TableOp.Paste(row ?: 0, column ?: 0, text))
        }
        SheetLabel(stringResource(R.string.slides_table_style))
        fun set(options: TableStyleOptions) {
            style = options
            vm.objects.table(TableOp.Style(DEFAULT_TABLE_STYLE, options))
        }
        OptionRow(stringResource(R.string.slides_header_row), style.firstRow) { set(style.copy(firstRow = !style.firstRow)) }
        OptionRow(stringResource(R.string.slides_total_row), style.lastRow) { set(style.copy(lastRow = !style.lastRow)) }
        OptionRow(stringResource(R.string.slides_banded_rows), style.bandedRows) { set(style.copy(bandedRows = !style.bandedRows)) }
        OptionRow(stringResource(R.string.slides_first_column), style.firstColumn) { set(style.copy(firstColumn = !style.firstColumn)) }
        OptionRow(stringResource(R.string.slides_banded_columns), style.bandedColumns) { set(style.copy(bandedColumns = !style.bandedColumns)) }
        Action(KernIcons.Trash, R.string.slides_delete_table, danger = true) {
            vm.endEditing()
            vm.objects.delete()
            onDismiss()
        }
    }
}

/** The width of the typed cell's column and the height of its row, or of every column and row with no cell typed in. */
@Composable
private fun TableSizes(table: TableDetails, row: Int?, column: Int?, onApply: (List<TableOp>) -> Unit) {
    @Composable
    fun size(label: Int, ops: (Double) -> List<TableOp>) {
        var typed by remember { mutableStateOf("") }
        SheetField(stringResource(label), typed, singleLine = true) { typed = it }
        val points = typed.trim().replace(',', '.').toDoubleOrNull()
        if (points != null && points > 0) {
            SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), { onApply(ops(points)) })
        }
    }
    size(R.string.slides_column_width) { width ->
        (column?.let { listOf(it) } ?: (0 until table.columns).toList()).map { TableOp.ResizeColumn(it, width) }
    }
    size(R.string.slides_row_height) { height ->
        (row?.let { listOf(it) } ?: (0 until table.rows).toList()).map { TableOp.ResizeRow(it, height) }
    }
}

/** The margins of the cells' text, where it stands and which way it runs. */
@Composable
private fun CellText(cells: Cells, apply: (TableOp) -> Unit) {
    var typed by remember { mutableStateOf("") }
    SheetField(stringResource(R.string.slides_cell_margins), typed, singleLine = true) { typed = it }
    val points = typed.trim().replace(',', '.').toDoubleOrNull()
    if (points != null && points >= 0) {
        SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), { apply(TableOp.CellText(cells, margin = points)) })
    }
    SheetLabel(stringResource(R.string.ppt_align_text_in_box))
    AnchorChoices(null) { apply(TableOp.CellText(cells, anchor = it)) }
    SheetLabel(stringResource(R.string.slides_text_direction))
    val directions = listOf(
        TextDirection.HORIZONTAL to R.string.slides_direction_horizontal,
        TextDirection.VERTICAL to R.string.slides_direction_down,
        TextDirection.VERTICAL_270 to R.string.slides_direction_up,
        TextDirection.STACKED to R.string.slides_direction_stacked,
    )
    Choices(directions.map { stringResource(it.second) }, -1) { apply(TableOp.CellText(cells, direction = directions[it].first)) }
}

/** PowerPoint's Medium Style 2, Accent 1, which the engine gives a new table. */
private const val DEFAULT_TABLE_STYLE = "{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}"

/** Where text stands in its box, and how the box and text fit each other. */
@Composable
private fun TextBoxSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    fun change(change: TextBoxChange) {
        vm.objects.apply(ObjectOp.SetTextBox(vm.objects.selected, change))
    }
    val now = vm.objects.details?.textBox
    ScrollingSheet(stringResource(R.string.slides_text_box), onDismiss) {
        SheetLabel(stringResource(R.string.ppt_align_text_in_box))
        AnchorChoices(now?.anchor) { change(TextBoxChange(anchor = it)) }
        SheetLabel(stringResource(R.string.slides_autofit))
        val fits = listOf(TextFit.NONE to R.string.slides_fit_none, TextFit.SHRINK to R.string.slides_fit_shrink, TextFit.GROW to R.string.slides_fit_grow)
        Choices(fits.map { stringResource(it.second) }, fits.indexOfFirst { it.first == now?.fit }) { change(TextBoxChange(fit = fits[it].first)) }
        SheetLabel(stringResource(R.string.slides_text_direction))
        val directions = listOf(
            TextDirection.HORIZONTAL to R.string.slides_direction_horizontal,
            TextDirection.VERTICAL to R.string.slides_direction_down,
            TextDirection.VERTICAL_270 to R.string.slides_direction_up,
            TextDirection.STACKED to R.string.slides_direction_stacked,
        )
        Choices(directions.map { stringResource(it.second) }, directions.indexOfFirst { it.first == now?.direction }) {
            change(TextBoxChange(direction = directions[it].first))
        }
        SheetLabel(stringResource(R.string.slides_columns))
        Choices(listOf("1", "2", "3"), (now?.columns ?: 1) - 1) { change(TextBoxChange(columns = it + 1)) }
        OptionRow(stringResource(R.string.slides_wrap), selected = now?.wrap != false) { change(TextBoxChange(wrap = now?.wrap == false)) }
        SheetLabel(stringResource(R.string.slides_text_shape))
        val straight = now?.warp == null || now.warp == NO_WARP
        OptionRow(stringResource(R.string.slides_end_none), selected = straight) { change(TextBoxChange(warp = NO_WARP)) }
        TEXT_SHAPES.forEach { (warp, label) ->
            OptionRow(stringResource(label), selected = now?.warp == warp) { change(TextBoxChange(warp = warp)) }
        }
    }
}

@Composable
internal fun AnchorChoices(selected: TextAnchor?, onPick: (TextAnchor) -> Unit) {
    val anchors = listOf(TextAnchor.TOP to R.string.ppt_align_top, TextAnchor.MIDDLE to R.string.ppt_align_middle, TextAnchor.BOTTOM to R.string.ppt_align_bottom)
    Choices(anchors.map { stringResource(it.second) }, anchors.indexOfFirst { it.first == selected }) { onPick(anchors[it].first) }
}

/** The title and description a screen reader says for the object. */
@Composable
private fun AltTextSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val details = vm.objects.details ?: return
    var title by rememberSaveable { mutableStateOf(details.title) }
    var description by rememberSaveable { mutableStateOf(details.description) }
    ScrollingSheet(stringResource(R.string.slides_alt_text), onDismiss) {
        SheetField(stringResource(R.string.slides_alt_title), title, singleLine = true) { title = it }
        SheetField(stringResource(R.string.slides_alt_description), description, singleLine = false) { description = it }
        Action(KernIcons.Check, R.string.common_ok) {
            vm.objects.apply(ObjectOp.SetAlt(details.shape, title, description))
            onDismiss()
        }
    }
}

/** A text field of a sheet, labelled. */
@Composable
internal fun SheetField(label: String, value: String, singleLine: Boolean, onChange: (String) -> Unit) {
    val colors = KernTheme.colors
    SheetLabel(label)
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        textStyle = KernType.body.copy(color = colors.text),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).semantics { contentDescription = label },
    )
}

/** The cell or the whole body being typed into, for text changes. */
internal fun SlidesEditorViewModel.typedRange(): Triple<Target, dev.kern.slidesbridge.Position, dev.kern.slidesbridge.Position>? {
    val typing = editor ?: return null
    val state = typing.state
    return Triple(typing.target, state.position(state.start), state.position(state.end))
}
