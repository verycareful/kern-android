// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

/** A colour a change asks for: written as it is, or one of the theme's. */
sealed interface ColourRef {
    /** `RRGGBB`. */
    data class Rgb(val hex: String) : ColourRef

    /** A theme colour name, such as `accent1`, `dk1` or `lt1`. */
    data class Theme(val name: String) : ColourRef
}

/** What a shape or a line is painted with. */
sealed interface NewFill {
    /** Nothing of the object's own: the theme's or the layout's. */
    data object Inherited : NewFill

    data object None : NewFill

    /** [transparency] is from 0, solid, to 1, unseen. */
    data class Solid(val colour: ColourRef, val transparency: Double = 0.0) : NewFill

    /** Stops from 0 to 1 along a line turned [angle] degrees. */
    data class Gradient(val stops: List<Pair<Double, ColourRef>>, val angle: Double) : NewFill

    data class Pattern(val preset: String, val foreground: ColourRef, val background: ColourRef) : NewFill
}

/** Changes to a line; a null leaves that part as it is. */
data class NewLine(
    val fill: NewFill? = null,
    /** In points. */
    val width: Double? = null,
    val dash: String? = null,
    /** An end type such as `triangle`, at the line's start. */
    val start: String? = null,
    val end: String? = null,
)

/** An outer shadow; lengths in points, [direction] in degrees. */
data class NewShadow(
    val colour: ColourRef,
    val transparency: Double,
    val blur: Double,
    val distance: Double,
    val direction: Double,
)

/** An object's effects, which replace those it has. */
data class NewEffects(
    val shadow: NewShadow? = null,
    val glow: Pair<ColourRef, Double>? = null,
    val softEdge: Double? = null,
    val reflection: Boolean = false,
    /** The radius of a blur over the whole object, in points. */
    val blur: Double? = null,
)

/** A top bevel: none, or a preset such as `circle` of a width and height in points. */
sealed interface BevelChange {
    data object None : BevelChange

    data class Preset(val preset: String, val width: Double, val height: Double) : BevelChange
}

/** The colour of a shape's walls: its outline's, or one of its own. */
sealed interface DepthColour {
    data object Automatic : DepthColour

    data class Of(val colour: ColourRef) : DepthColour
}

/**
 * How a shape is looked at: a preset such as `isometricTopUp`, a turn of [rotation] (latitude, longitude, revolution
 * in degrees) in place of the preset's, and a [fieldOfView] in degrees for a perspective. A change replaces all three.
 */
data class CameraChange(val preset: String, val rotation: List<Double>? = null, val fieldOfView: Double? = null)

/** A change to a shape's 3-D settings; what a [Set] leaves null stays as it is. */
sealed interface ThreeDChange {
    /** No 3-D at all. */
    data object Clear : ThreeDChange

    data class Set(
        val bevel: BevelChange? = null,
        /** Points from the front face to the back; 0 is none. */
        val depth: Double? = null,
        val depthColour: DepthColour? = null,
        /** A material preset such as `metal`. */
        val material: String? = null,
        val camera: CameraChange? = null,
        /** A light rig such as `balanced`. */
        val light: String? = null,
    ) : ThreeDChange
}

enum class Recolour { NONE, GRAYSCALE, WASHOUT }

sealed interface PictureChange {
    /** The shares of the whole picture cut from each side. */
    data class Crop(val left: Double, val top: Double, val right: Double, val bottom: Double) : PictureChange

    /** Both from -1 to 1. */
    data class Light(val brightness: Double, val contrast: Double) : PictureChange

    data class Transparency(val value: Double) : PictureChange

    data class Colours(val recolour: Recolour) : PictureChange
}

enum class TextAnchor(val wire: String) { TOP("top"), MIDDLE("middle"), BOTTOM("bottom") }

enum class TextDirection(val wire: String) {
    HORIZONTAL("horizontal"),
    VERTICAL("vertical"),
    VERTICAL_270("vertical270"),
    STACKED("stacked"),
}

enum class TextFit(val wire: String) { NONE("none"), SHRINK("shrink"), GROW("grow") }

/** Changes to a text box; a null leaves that setting as it is. */
data class TextBoxChange(
    val anchor: TextAnchor? = null,
    val wrap: Boolean? = null,
    val direction: TextDirection? = null,
    val columns: Int? = null,
    val fit: TextFit? = null,
    /** A WordArt shape such as `textArchUp`; `textNoShape` straightens the text. */
    val warp: String? = null,
)

/** A block of table cells. */
data class Cells(val row: Int, val column: Int, val rows: Int = 1, val columns: Int = 1)

data class TableStyleOptions(
    val firstRow: Boolean = false,
    val lastRow: Boolean = false,
    val firstColumn: Boolean = false,
    val lastColumn: Boolean = false,
    val bandedRows: Boolean = false,
    val bandedColumns: Boolean = false,
)

sealed interface TableOp {
    data class InsertRows(val at: Int, val count: Int = 1) : TableOp

    data class InsertColumns(val at: Int, val count: Int = 1) : TableOp

    data class DeleteRows(val at: Int, val count: Int = 1) : TableOp

    data class DeleteColumns(val at: Int, val count: Int = 1) : TableOp

    data class Merge(val cells: Cells) : TableOp

    data class Split(val row: Int, val column: Int, val rows: Int, val columns: Int) : TableOp

    /** In points. */
    data class ResizeRow(val row: Int, val height: Double) : TableOp

    data class ResizeColumn(val column: Int, val width: Double) : TableOp

    /** Fills cells from text as a spreadsheet puts it on the clipboard, from this cell on; the table grows to hold it. */
    data class Paste(val row: Int, val column: Int, val text: String) : TableOp

    /** How the text of [cells] stands in them; margins in points on every side, a null leaving a setting as it is. */
    data class CellText(
        val cells: Cells,
        val margin: Double? = null,
        val anchor: TextAnchor? = null,
        val direction: TextDirection? = null,
    ) : TableOp

    /** All borders of [cells] to [line]. */
    data class Borders(val cells: Cells, val line: NewLine) : TableOp

    data class CellFill(val cells: Cells, val fill: NewFill) : TableOp

    /** [id] is a style's GUID, or null for no style. */
    data class Style(val id: String?, val options: TableStyleOptions) : TableOp
}

enum class Depth(val wire: String) { FRONT("front"), BACK("back"), FORWARD("forward"), BACKWARD("backward") }

enum class Edge(val wire: String) {
    LEFT("left"),
    CENTRE("centre"),
    RIGHT("right"),
    TOP("top"),
    MIDDLE("middle"),
    BOTTOM("bottom"),
}

enum class MergeKind(val wire: String) {
    UNION("union"),
    COMBINE("combine"),
    FRAGMENT("fragment"),
    INTERSECT("intersect"),
    SUBTRACT("subtract"),
}

/** A change to how a clip plays; a null leaves that part as it is. Times are milliseconds. */
data class MediaChange(
    /** What is cut from the start and from the end. */
    val trim: Pair<Double, Double>? = null,
    /** How long the sound fades in and out. */
    val fade: Pair<Double, Double>? = null,
    /** From 0 to 1. */
    val volume: Double? = null,
    val mute: Boolean? = null,
    val start: ClipStart? = null,
    val loop: Boolean? = null,
    val hideWhenStopped: Boolean? = null,
    val fullScreen: Boolean? = null,
)

/** A connection site of an object: the object and the number of the site. */
data class Joint(val shape: Int, val site: Int)

/** Where a connector's end is put: a place on the slide, or on an object's site, which it then follows. */
sealed interface ConnectorEnd {
    data class At(val x: Float, val y: Float) : ConnectorEnd

    data class Site(val joint: Joint) : ConnectorEnd
}

/** A change to the objects of one slide; boxes and distances in slide points. */
sealed interface ObjectOp {
    data class InsertShape(val preset: String, val at: Box) : ObjectOp

    data class InsertTextBox(val at: Box) : ObjectOp

    /** Turns a 3-D model as a drag does: [aboutUp] degrees about the screen's vertical, then [aboutRight] about its horizontal. */
    data class RotateModel(val shape: Int, val aboutUp: Double, val aboutRight: Double) : ObjectOp

    /** Sets a 3-D model's turns about x, y and z, in degrees. */
    data class SetView(val shape: Int, val turns: List<Double>) : ObjectOp

    data class SetMedia(val shape: Int, val change: MediaChange) : ObjectOp

    /** Halves the segment that [command] of the path numbered [path] draws, without changing the outline. */
    data class AddPoint(val shape: Int, val path: Int, val command: Int) : ObjectOp

    /** Takes [command] and the point it ends at out of a custom outline. */
    data class RemovePoint(val shape: Int, val path: Int, val command: Int) : ObjectOp

    /** Moves a point of a custom outline to where [at] says. */
    data class MovePoint(val shape: Int, val at: OutlinePoint) : ObjectOp

    /** Gives a shape another preset outline; a picture is cropped to it. */
    data class SetShape(val shape: Int, val preset: String) : ObjectOp

    /** Takes every caption track off the clip of [shape]. */
    data class RemoveCaptions(val shape: Int) : ObjectOp

    data class InsertChart(val kind: String, val stacking: ChartStacking, val at: Box) : ObjectOp

    /** One stroke in slide points, each point with its pen pressure where the pen reports one. */
    data class AddStroke(val points: List<InkPoint>, val colour: String, val width: Float, val highlighter: Boolean) : ObjectOp

    /** Takes the eraser along [path]; [whole] removes every stroke touched, else only what is under it. */
    data class EraseStroke(val path: List<Pair<Float, Float>>, val radius: Float, val whole: Boolean) : ObjectOp

    data class InsertDiagram(val layout: String, val at: Box) : ObjectOp

    data class InsertTable(val rows: Int, val columns: Int, val at: Box) : ObjectOp

    data class InsertConnector(val preset: String, val from: Pair<Float, Float>, val to: Pair<Float, Float>) : ObjectOp

    /** A connector whose ends stay on the sites named, so it follows the two objects when they move. */
    data class InsertJoined(val preset: String, val from: Joint, val to: Joint) : ObjectOp

    /** Puts [text] into the text box control [shape]. */
    data class SetControl(val shape: Int, val text: String) : ObjectOp

    /** Moves the ends of the connector [shape]; a null end stays as it is. */
    data class SetConnectorEnds(val shape: Int, val from: ConnectorEnd?, val to: ConnectorEnd?) : ObjectOp

    /** Writes a preset shape's outline as a custom one, whose points can then be edited. */
    data class MakeFreeform(val shape: Int) : ObjectOp

    data class SetFill(val shapes: List<Int>, val fill: NewFill) : ObjectOp

    data class SetLine(val shapes: List<Int>, val line: NewLine) : ObjectOp

    data class SetEffects(val shapes: List<Int>, val effects: NewEffects) : ObjectOp

    data class SetThreeD(val shapes: List<Int>, val change: ThreeDChange) : ObjectOp

    data class SetPicture(val shape: Int, val change: PictureChange) : ObjectOp

    data class CompressPictures(val shapes: List<Int>, val dpi: Int) : ObjectOp

    data class SetTextBox(val shapes: List<Int>, val change: TextBoxChange) : ObjectOp

    data class SetHidden(val shapes: List<Int>, val hidden: Boolean) : ObjectOp

    data class Table(val shape: Int, val op: TableOp) : ObjectOp

    data class Merge(val shapes: List<Int>, val how: MergeKind) : ObjectOp

    data class Move(val shapes: List<Int>, val dx: Float, val dy: Float) : ObjectOp

    /** Puts the object's box, before it is turned, at [to]. */
    data class Resize(val shape: Int, val to: Box) : ObjectOp

    data class Rotate(val shapes: List<Int>, val by: Float) : ObjectOp

    data class Flip(val shapes: List<Int>, val horizontal: Boolean) : ObjectOp

    data class Order(val shapes: List<Int>, val to: Depth) : ObjectOp

    data class Align(val shapes: List<Int>, val edge: Edge, val toSlide: Boolean) : ObjectOp

    data class Distribute(val shapes: List<Int>, val across: Boolean, val toSlide: Boolean) : ObjectOp

    data class Group(val shapes: List<Int>) : ObjectOp

    data class Ungroup(val shape: Int) : ObjectOp

    data class Delete(val shapes: List<Int>) : ObjectOp

    data class SetAlt(val shape: Int, val title: String, val description: String) : ObjectOp

    /** Drags the adjustment handle numbered [handle] to a point of the box, before it is turned or mirrored. */
    data class DragHandle(val shape: Int, val handle: Int, val x: Float, val y: Float) : ObjectOp
}

/** A change to the list of slides, or to slides as a whole; slides are named by id. */
sealed interface SlideOp {
    /** A new slide with the placeholders of [layout], at place [at] in the list. */
    data class Add(val at: Int, val layout: String) : SlideOp

    data class Duplicate(val slides: List<Int>) : SlideOp

    data class Delete(val slides: List<Int>) : SlideOp

    /** Puts [slides] at place [to] among those that stay. */
    data class Move(val slides: List<Int>, val to: Int) : SlideOp

    data class Hide(val slides: List<Int>, val hidden: Boolean) : SlideOp

    data class ChangeLayout(val slides: List<Int>, val layout: String) : SlideOp

    data class Reset(val slides: List<Int>) : SlideOp

    /** Names the section starting at slide [at], starting one where none does; null puts its slides in the one before. */
    data class SetSection(val at: Int, val name: String?) : SlideOp

    data class SetSize(val width: Float, val height: Float, val scale: Boolean) : SlideOp

    /** A null [fill] follows the layout again. */
    data class SetBackground(val slides: List<Int>, val fill: NewFill?) : SlideOp

    data class SetNotes(val slide: Int, val text: String) : SlideOp

    /** No [slides] applies to all, masters and layouts with them. */
    data class SetHeaderFooter(val slides: List<Int>?, val settings: HeaderFooter) : SlideOp

    data class SetNotesHeaderFooter(val settings: HeaderFooter) : SlideOp
}

sealed interface ListChoice {
    data object None : ListChoice

    data class Bullet(val character: Char) : ListChoice

    data class Numbered(val scheme: String, val start: Int = 1) : ListChoice
}

sealed interface LinkChoice {
    data class Url(val url: String) : LinkChoice

    data class Slide(val id: Int) : LinkChoice
}

/** One change to a deck; a list of them made together is one step of undo. */
sealed interface CommentOp {
    data class Add(val author: String, val text: String) : CommentOp

    data class Reply(val comment: String, val author: String, val text: String) : CommentOp

    data class Edit(val comment: String, val text: String) : CommentOp

    data class Delete(val comment: String) : CommentOp

    data class Resolve(val comment: String, val resolved: Boolean) : CommentOp
}

enum class ItemPlace(val wire: String) { AFTER("after"), BELOW("below") }

sealed interface DiagramOp {
    data class Add(val near: String?, val place: ItemPlace, val text: String) : DiagramOp

    data class Remove(val point: String) : DiagramOp

    data class Promote(val point: String) : DiagramOp

    data class Demote(val point: String) : DiagramOp

    data class Move(val point: String, val by: Int) : DiagramOp

    data class SetText(val point: String, val text: String) : DiagramOp

    data class SetLayout(val layout: String) : DiagramOp

    data class SetColours(val colours: String) : DiagramOp

    data class SetStyle(val style: String) : DiagramOp

    data class FromText(val layout: String) : DiagramOp

    data object Reverse : DiagramOp

    data object ToShapes : DiagramOp
}

enum class ChartStacking(val wire: String) { NONE("none"), STACKED("stacked"), PERCENT("percent") }

enum class LegendPlace(val wire: String) { RIGHT("right"), LEFT("left"), TOP("top"), BOTTOM("bottom") }

sealed interface ChartOp {
    /** Writes one cell of the chart's sheet; [value] is a number, a text or null to empty it. */
    data class SetCell(val reference: String, val value: Any?) : ChartOp

    data class SetRange(val range: String) : ChartOp

    data class SetKind(val kind: String, val stacking: ChartStacking) : ChartOp

    data class SetStyle(val style: Int) : ChartOp

    data class Title(val text: String?) : ChartOp

    data class Legend(val at: LegendPlace?) : ChartOp

    data class DataLabels(val shown: Boolean) : ChartOp

    data class Gridlines(val shown: Boolean) : ChartOp

    data class AxisTitle(val valueAxis: Boolean, val text: String?) : ChartOp

    data object SwitchRowsColumns : ChartOp
}

data class InkPoint(val x: Float, val y: Float, val pressure: Float? = null)

sealed interface DesignOp {
    data class SetColour(val master: Int, val name: String, val colour: String) : DesignOp

    data class SetFonts(val master: Int, val heading: String, val body: String) : DesignOp

    data class ApplyTheme(val master: Int, val name: String) : DesignOp

    data class ApplyThemeFile(val master: Int, val path: String) : DesignOp

    data class AddLayout(val master: Int, val name: String) : DesignOp

    data class AddMaster(val like: Int) : DesignOp

    data class Delete(val page: Int) : DesignOp

    data class Rename(val page: Int, val name: String) : DesignOp

    data class AddPlaceholder(val page: Int, val kind: String, val at: Box) : DesignOp
}

/** A change to the deck's custom shows; slides are named by id. */
sealed interface CustomShowOp {
    data class Add(val name: String, val slides: List<Int>) : CustomShowOp

    data class Remove(val id: Int) : CustomShowOp

    data class Rename(val id: Int, val name: String) : CustomShowOp

    data class SetSlides(val id: Int, val slides: List<Int>) : CustomShowOp
}

sealed interface SlideEdit {
    data class CustomShows(val op: CustomShowOp) : SlideEdit

    /** Keeps the times of a rehearsal: each slide, in milliseconds, moves on after its own. */
    data class Rehearsed(val timings: List<Pair<Int, Double>>) : SlideEdit

    data class Design(val op: DesignOp) : SlideEdit

    /** Writes an equation at [at]: a new one, or in place of the one that starts there. */
    data class PutEquation(val target: Target, val at: Position, val linear: String, val display: Boolean, val new: Boolean) : SlideEdit

    data class Chart(val slide: Int, val shape: Int, val op: ChartOp) : SlideEdit

    data class Diagram(val slide: Int, val shape: Int, val op: DiagramOp) : SlideEdit

    data class Comment(val slide: Int, val op: CommentOp) : SlideEdit

    data class Objects(val slide: Int, val op: ObjectOp) : SlideEdit

    data class Timing(val slide: Int, val op: TimingOp) : SlideEdit

    data class Slides(val op: SlideOp) : SlideEdit

    /** Puts the objects last copied on [slide], [by] points from where they were, or clear of what stands there. */
    data class Paste(val slide: Int, val by: Pair<Float, Float>? = null) : SlideEdit

    /** Puts the slides last copied at place [at], with their own look where [keepLook]. */
    data class PasteSlides(val at: Int, val keepLook: Boolean) : SlideEdit

    data class ReplaceText(val target: Target, val from: Position, val to: Position, val text: String) : SlideEdit

    data class Bullets(val target: Target, val from: Position, val to: Position, val list: ListChoice) : SlideEdit

    /** Indent level, from 0 to 8. */
    data class Level(val target: Target, val from: Position, val to: Position, val level: Int) : SlideEdit

    data class Strike(val target: Target, val from: Position, val to: Position, val strike: Boolean) : SlideEdit

    /** A null [link] removes the link. */
    data class Link(val target: Target, val from: Position, val to: Position, val link: LinkChoice?) : SlideEdit

    data class Paragraph(val target: Target, val from: Position, val to: Position, val change: ParagraphChange) : SlideEdit

    /** Gives the range the style last copied. */
    data class PasteStyle(val target: Target, val from: Position, val to: Position) : SlideEdit
}
