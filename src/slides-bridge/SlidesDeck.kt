// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer

/** The names the engine gives its refusals and its reasons for painting without the GPU. */
object EngineNames {
    const val OUTDATED = "Outdated"
    const val CANCELLED = "Cancelled"
    const val BAD_POSITION = "BadPosition"
    const val BAD_VALUE = "BadValue"
    const val NO_TEXT = "NoText"
    const val UNREADABLE = "Unreadable"
    const val AFTER_CRASH = "AfterCrash"
    const val SOFTWARE_GPU = "SoftwareGpu"
    const val LOST = "Lost"
    const val PASSWORD_NEEDED = "PasswordNeeded"
    const val WRONG_PASSWORD = "WrongPassword"
    const val ALTERED = "Altered"
    const val UNSUPPORTED_ENCRYPTION = "UnsupportedEncryption"
    const val NOTHING_TO_EXPORT = "NothingToExport"
}

/**
 * A failure the engine answered with. [kind] is its error name, such as `Outdated`, `NoText` or `Cancelled`, and the
 * message says in words what happened.
 */
class SlidesException(val kind: String, message: String) : IOException(message)

/** What draws the slides: the graphics chip, or the processor and why. */
data class Backend(
    val gpu: Boolean,
    val api: String? = null,
    val chip: String? = null,
    /** `NoGpu`, `SoftwareGpu`, `AfterCrash` or `Lost`, when [gpu] is false. */
    val reason: String? = null,
    val detail: String? = null,
)

data class SlideRef(val id: Int, val name: String, val hidden: Boolean)

/** A named run of slides, as the deck's sections have them. */
data class SectionRef(val name: String, val slides: List<Int>)

/** Something in the file Kern does not draw as PowerPoint would, on [slide] or in the whole deck. */
data class Problem(val slide: Int?, val what: String)

data class ReplacedFont(val family: String, val by: String)

/** A rectangle in slide points. */
data class Box(val x: Float, val y: Float, val width: Float, val height: Float)

enum class LayerOrigin { BACKGROUND, MASTER, LAYOUT, SLIDE }

/** One object of a slide as a picture of its own: where it stands, how it is turned and which drawing of it is current. */
data class LayerInfo(
    val id: Long,
    val origin: LayerOrigin,
    /** The object's id on its slide, layout or master. */
    val shape: Int,
    val revision: Long,
    /** The object's own box, which it is turned and mirrored about. */
    val rect: Box,
    /** What it draws, effects included, before turning. */
    val bounds: Box,
    val rotation: Float,
    val flipHorizontal: Boolean,
    val flipVertical: Boolean,
    val kind: String,
    val name: String,
    val alt: String,
)

data class SlideLayers(
    val background: LayerInfo?,
    /** Bottom first. */
    val layers: List<LayerInfo>,
    val replacedFonts: List<ReplacedFont>,
    val problems: List<Problem>,
    /** The slide's notes, a line for each paragraph. */
    val notes: String = "",
    /** The slide's labels, command buttons and text boxes, as they are stored. */
    val controls: List<SlideControl> = emptyList(),
)

enum class ControlKind(val wire: String) { LABEL("label"), COMMAND_BUTTON("commandButton"), TEXT_BOX("textBox") }

enum class ControlAlign(val wire: String) { LEFT("left"), RIGHT("right"), CENTRE("centre") }

/** A control's font; [size] in points. */
data class ControlFont(val name: String, val size: Float, val bold: Boolean, val italic: Boolean, val underline: Boolean)

/**
 * A label, command button or text box of a slide. The engine draws it; [text] is what a text box holds and [caption]
 * what the others say. The colours are ARGB, and [backColour] is painted only where [opaque].
 */
data class SlideControl(
    val shape: Int,
    val name: String,
    val kind: ControlKind,
    val caption: String,
    val text: String,
    val foreColour: Int,
    val backColour: Int,
    val opaque: Boolean,
    val wraps: Boolean,
    val multiLine: Boolean,
    /** In slide points, turned by [rotation] degrees about its middle. */
    val box: Box,
    val rotation: Float,
    val align: ControlAlign,
    val font: ControlFont,
)

/** An object of a slide, hidden ones and those inside groups included. */
data class ObjectEntry(val shape: Int, val kind: String, val name: String, val hidden: Boolean, val group: Int?)

data class Colour(val rgb: Int, val theme: String?, val transparency: Float)

/** What fills an object or draws its line: [kind] is `none`, `solid`, `gradient`, `pattern`, `picture` or `group`. */
data class PaintDetails(val kind: String, val colour: Colour? = null)

data class LineDetails(val paint: PaintDetails, val width: Float, val dash: String, val start: String, val end: String)

data class ShadowDetails(val colour: Colour, val blur: Float, val distance: Float, val direction: Float)

data class EffectDetails(
    val shadow: ShadowDetails?,
    val glow: Pair<Colour, Float>?,
    val softEdge: Float?,
    val reflection: Boolean,
    /** The radius of a blur over the whole object, in points. */
    val blur: Float? = null,
)

/** A shape's 3-D settings as the file says them; [own] where the shape says them itself. */
data class ThreeDDetails(
    val own: Boolean,
    val bevel: BevelChange.Preset?,
    val depth: Double,
    val depthColour: Colour?,
    val material: String?,
    val camera: CameraChange?,
    val light: String?,
)

data class TextBoxDetails(
    val anchor: TextAnchor,
    val wrap: Boolean,
    val direction: TextDirection,
    val columns: Int,
    val fit: TextFit,
    /** The WordArt shape the text follows, such as `textArchUp`; null where it is straight. */
    val warp: String? = null,
)

data class MergedCell(val row: Int, val column: Int, val rows: Int, val columns: Int)

data class TableDetails(
    val rows: Int,
    val columns: Int,
    val merged: List<MergedCell>,
    /** In points; a row's height is the least it stands. */
    val columnWidths: List<Float> = emptyList(),
    val rowHeights: List<Float> = emptyList(),
)

/** What one object shows. [handles] are its yellow handles, in points from its box's top left corner before turning. */
data class ObjectDetails(
    val shape: Int,
    val kind: String,
    val name: String,
    val title: String,
    val description: String,
    val fill: PaintDetails?,
    val line: LineDetails?,
    val effects: EffectDetails?,
    val textBox: TextBoxDetails?,
    val handles: List<Pair<Float, Float>>,
    val table: TableDetails?,
    /** Null where the shape has no 3-D settings. */
    val threeD: ThreeDDetails? = null,
    /** The points of a custom outline that can be moved. */
    val points: List<OutlinePoint> = emptyList(),
    /** Where a connector can attach, in points from the box's top left corner before turning, in the order the sites are numbered. */
    val connections: List<Pair<Float, Float>> = emptyList(),
    /** Null where the object is not a connector. */
    val connector: ConnectorDetails? = null,
)

/** A connector's two ends on the slide, the first then the last, and the sites each is joined to. */
data class ConnectorDetails(val ends: List<Pair<Float, Float>>, val from: Joint?, val to: Joint?)

/** A point of a custom outline: where it stands in the file's paths, and in points from the box's top left corner. */
data class OutlinePoint(val path: Int, val command: Int, val point: Int, val x: Float, val y: Float)

/** A layout a slide can have; [kind] is its type, such as `title` or `obj`. */
data class Layout(val id: String, val name: String, val kind: String)

/** A theme a new deck can have, with its colours as `RRGGBB`. */
data class DeckTheme(val name: String, val dark: Boolean, val colours: List<String>, val fonts: List<String>)

/** A line an object dragged can snap to: upright at x when [vertical], level at y otherwise. */
data class Guide(val vertical: Boolean, val at: Float)

data class DeckOpened(
    val slides: List<SlideRef>,
    /** The slide size in points. */
    val width: Float,
    val height: Float,
    val readOnly: Boolean,
    val replacedFonts: List<ReplacedFont>,
    val problems: List<Problem>,
    val backend: Backend,
    /** Whether the deck is saved protected with a password. */
    val protected: Boolean = false,
    /** Read from an old `.ppt`, `.pps` or `.pot` file, which is never written. */
    val converted: Boolean = false,
    /** What an old presentation held that the deck does not. */
    val notCarried: List<Problem> = emptyList(),
    val sections: List<SectionRef> = emptyList(),
)

/** What an export puts on a page. */
enum class PrintLayout(val wire: String) { SLIDES("slides"), HANDOUTS("handouts"), NOTES("notes"), OUTLINE("outline") }

/** The paper of handouts, notes pages and the outline; a slide's page is the slide's size. */
enum class Paper(val wire: String) { A4("a4"), LETTER("letter") }

/** How a deck is written as a PDF. */
data class PdfOptions(
    val layout: PrintLayout = PrintLayout.SLIDES,
    /** Slides to a sheet of handouts: 1, 2, 3, 4, 6 or 9. */
    val perPage: Int = 6,
    /** The ids of the slides wanted, all where null. */
    val slides: List<Int>? = null,
    val hidden: Boolean = false,
    val frames: Boolean = false,
    val grey: Boolean = false,
    val paper: Paper = Paper.A4,
)

/** How a deck stands after its password was set or removed. */
data class Protection(val protected: Boolean, val modified: Boolean)

/** A text body: a shape, or a cell of a table. */
data class Target(val slide: Int, val shape: Int, val cell: Pair<Int, Int>? = null)

/** A word no dictionary has, in the text of [target]. */
data class SlideWord(val target: Target, val from: Position, val to: Position, val word: String)

/** A place in a text body: a paragraph and an offset in UTF-16 units. */
data class Position(val paragraph: Int, val offset: Int)

/** The caret as a segment, in slide points before the object is turned. */
data class Caret(
    val layer: Long,
    val topX: Float,
    val topY: Float,
    val bottomX: Float,
    val bottomY: Float,
    /** The column kept while moving up and down. */
    val column: Double,
)

/** A box of a selection: four corners, x then y, before the object is turned. */
class Quad(val corners: FloatArray)

data class Hit(val target: Target, val at: Position, val upstream: Boolean)

data class LayerRevision(val slide: Int, val layer: Long, val revision: Long)

/** What a change, an undo or a redo did. */
data class Changes(
    /** Slides to fetch again whole. */
    val redrawn: List<Int>,
    val layers: List<LayerRevision>,
    val caretTarget: Target?,
    val caret: Position?,
    /** The list of slides, where it now reads differently. */
    val slides: List<SlideRef>?,
    val modified: Boolean,
    val canUndo: Boolean,
    val canRedo: Boolean,
    /** The objects the change made or left selected. */
    val shapes: List<Int> = emptyList(),
    /** The slide size where the change gave a new one. */
    val size: Pair<Float, Float>? = null,
    /** Whether the masters, layouts and themes are to be read again. */
    val design: Boolean = false,
    /** The slides whose comments are to be read again. */
    val comments: List<Int> = emptyList(),
    /** The deck's sections after the change, or null where it did not say. */
    val sections: List<SectionRef>? = null,
)

data class Composed(val from: Position, val to: Position, val changes: Changes)

enum class Toggle { OFF, ON, MIXED }

enum class Align(val wire: String) { LEFT("left"), CENTER("center"), RIGHT("right"), JUSTIFY("justify"), DISTRIBUTED("distributed") }

/** The look of the selected text; at a caret, of the text typing there takes. */
data class TextStyle(
    val bold: Toggle = Toggle.OFF,
    val italic: Toggle = Toggle.OFF,
    val underline: Toggle = Toggle.OFF,
    /** In points; null where it differs. */
    val size: Float? = null,
    val align: Align? = null,
    val strike: Toggle = Toggle.OFF,
    /** The indent level of the first paragraph, from 0. */
    val level: Int = 0,
    /** The font's name, or `+mj-lt` or `+mn-lt` for the theme's; null where it differs. */
    val typeface: String? = null,
    /** How far above the line, as a percentage of the size; null where it differs. */
    val baseline: Double? = null,
    /** How the underline is drawn, such as `dbl` or `wavy`; null where it differs. */
    val underlineStyle: String? = null,
    /** `single`, `double` or `none`; null where it differs. */
    val strikeStyle: String? = null,
    /** The tab stops of the first paragraph. */
    val tabs: List<TabStop> = emptyList(),
    /** Null where it differs, or is a theme colour. */
    val highlight: TextHighlight? = null,
    val caps: TextCaps? = null,
    /** Between letters, in points; null where it differs. */
    val spacing: Double? = null,
    val rtl: Toggle = Toggle.OFF,
    val line: Spacing? = null,
    val before: Spacing? = null,
    val after: Spacing? = null,
)

/** How text stands against a tab stop. */
enum class TabAlign(val wire: String) { LEFT("left"), CENTRE("center"), RIGHT("right"), DECIMAL("decimal") }

/** A tab stop, [position] in points from the box's inner left edge. */
data class TabStop(val position: Double, val align: TabAlign)

/** Which letters stand as capitals. */
enum class TextCaps(val wire: String) { NONE("none"), SMALL("small"), ALL("all") }

/** What a highlight is changed to. */
sealed interface TextHighlight {
    data object None : TextHighlight

    /** `RRGGBB`. */
    data class Of(val colour: String) : TextHighlight
}

/** The room a line or a gap between paragraphs takes. */
sealed interface Spacing {
    /** A percentage of single spacing. */
    data class Percent(val value: Double) : Spacing

    data class Points(val value: Double) : Spacing
}

/** A change to how paragraphs are set; a null leaves that part as it is. */
data class ParagraphChange(
    val rtl: Boolean? = null,
    val line: Spacing? = null,
    val before: Spacing? = null,
    val after: Spacing? = null,
    /** Tab stops in place of the paragraph's. */
    val tabs: List<TabStop>? = null,
)

/** A change to the look of text; a null leaves that part as it is. */
data class RunChange(
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val underline: Boolean? = null,
    val size: Float? = null,
    /** `RRGGBB`. */
    val colour: String? = null,
    val typeface: String? = null,
    val highlight: TextHighlight? = null,
    /** Percent of the size above the line: 30 is superscript, -25 subscript, 0 neither. */
    val baseline: Double? = null,
    val caps: TextCaps? = null,
    /** Between letters, in points. */
    val spacing: Double? = null,
    /** An underline such as `dbl` or `dotted`; `none` takes it away. */
    val underlineStyle: String? = null,
    /** [TextHighlight.None] gives the underline the text's colour. */
    val underlineColour: TextHighlight? = null,
    /** Struck twice, or not at all. */
    val doubleStrike: Boolean? = null,
    /** A line around each letter; [TextHighlight.None] takes it away. */
    val outline: TextHighlight? = null,
    /** The letters' own shadow, glow and reflection, in place of those they have. */
    val effects: NewEffects? = null,
) {
    /** This change with [later] made on top of it. */
    fun then(later: RunChange) = RunChange(
        bold = later.bold ?: bold,
        italic = later.italic ?: italic,
        underline = later.underline ?: underline,
        size = later.size ?: size,
        colour = later.colour ?: colour,
        typeface = later.typeface ?: typeface,
        highlight = later.highlight ?: highlight,
        baseline = later.baseline ?: baseline,
        caps = later.caps ?: caps,
        spacing = later.spacing ?: spacing,
        underlineStyle = later.underlineStyle ?: underlineStyle,
        underlineColour = later.underlineColour ?: underlineColour,
        doubleStrike = later.doubleStrike ?: doubleStrike,
        outline = later.outline ?: outline,
        effects = later.effects ?: effects,
    )
}

sealed interface Movement {
    data object ClusterBack : Movement
    data object ClusterForward : Movement
    data object WordBack : Movement
    data object WordForward : Movement
    data object LineStart : Movement
    data object LineEnd : Movement
    data class LineUp(val column: Double) : Movement
    data class LineDown(val column: Double) : Movement
}

/** A painted picture in the caller's buffer: its size, and where it goes in pixels of the slide at the asked scale. */
/** A reply to a comment; [created] is UTC, written without a zone mark. */
data class CommentReply(val id: String, val author: String, val created: String, val text: String)

data class SlideComment(
    val id: String,
    val author: String,
    val created: String,
    val text: String,
    val resolved: Boolean,
    val replies: List<CommentReply>,
)

/** The comments of a slide. A [classic] deck cannot mark a comment resolved. */
data class CommentThreads(val classic: Boolean, val comments: List<SlideComment>)

data class DiagramLayout(val id: String, val name: String, val category: String)

/** A colour set or quick style. */
data class DiagramLook(val id: String, val name: String)

data class DiagramGallery(val layouts: List<DiagramLayout>, val colours: List<DiagramLook>, val styles: List<DiagramLook>)

/** One line of the text pane; [text] has `\n` between paragraphs and U+000B for a line break. */
data class DiagramItem(val id: String, val text: String, val children: List<DiagramItem>)

data class DiagramData(val layout: String, val colours: String?, val style: String?, val items: List<DiagramItem>)

/** The chart's first sheet from A1, row by row: each cell a number, a text or nothing. */
data class ChartData(val sheet: String, val cells: List<List<Any?>>)

/** The block from A1 to the cell at [column] and [row], as the engine reads a range. */
fun ChartData.rangeFromStart(column: String, row: Int): String = "$sheet!A1:$column$row"

/** An equation in a paragraph, at [offset] in UTF-16, as UnicodeMath. */
data class Equation(val paragraph: Int, val offset: Int, val linear: String, val display: Boolean)

/** A layout in master view: [page] is drawn and edited like a slide, [layout] is what a slide is given. */
data class LayoutPage(val page: Int, val layout: String, val name: String)

data class MasterPage(
    val page: Int,
    val name: String,
    /** The theme's colours as `RRGGBB`, by their names (`dk1` to `folHlink`). */
    val colours: List<Pair<String, String>>,
    val heading: String,
    val body: String,
    val layouts: List<LayoutPage>,
)

/** A date that follows the day it is shown on, in one of PowerPoint's forms, or one written once. */
sealed interface DateText {
    data class Auto(val format: String) : DateText

    data class Fixed(val text: String) : DateText
}

/** What a slide or the notes pages show besides their content; [header] is only for notes pages. */
data class HeaderFooter(
    val date: DateText? = null,
    val number: Boolean = false,
    val footer: String? = null,
    val header: String? = null,
    val hideOnTitle: Boolean = false,
)

data class HeaderFooterState(val slide: HeaderFooter, val notes: HeaderFooter)

data class Picture(val width: Int, val height: Int, val left: Int, val top: Int, val backend: Backend)

/** An animation a 3-D model carries, and its length. */
data class ModelAnimation(val name: String, val ms: Double)

/** The [turns] about x, y and z a 3-D model stands at, in degrees, and the animations in its file. */
data class ModelInfo(val turns: List<Double>, val animations: List<ModelAnimation>)

/**
 * A view of a 3-D model other than the stored one: turned by [drag] degrees about the screen's vertical and horizontal,
 * or [ms] into the animation at [animation]. A [moving] one is painted small.
 */
data class ModelLook(
    val drag: Pair<Double, Double>? = null,
    val animation: Int? = null,
    val ms: Double? = null,
    val moving: Boolean = false,
)

/** A model painted alone: [width] by [height] slide points about the middle of its shape, before the shape is turned. */
data class ModelShot(val picture: Picture, val width: Float, val height: Float)

/** [asks] holds the questions (`removesSignature`, `dropsMacros`) the user must agree to before anything is written. */
data class SaveOutcome(val saved: Boolean, val asks: List<String>)

/** One open deck. Every call may throw [SlidesException]; the engine takes calls from any thread. */
interface SlidesDeck : Closeable, ShowDeck {
    val opened: DeckOpened

    fun slide(slide: Int): SlideLayers

    /**
     * Paints the layer at [scale] pixels to the point into [buffer], a direct buffer of at least
     * `4 * (ceil(w * scale) + 1) * (ceil(h * scale) + 1)` bytes for the `w` by `h` of the layer's bounds, or of
     * [area] when one is given. [job] names the request for [cancel].
     */
    fun render(slide: Int, layer: Long, revision: Long, scale: Double, area: Box?, job: Long, buffer: ByteBuffer): Picture

    /** The whole slide, [width] pixels wide. */
    fun thumbnail(slide: Int, width: Int, job: Long, buffer: ByteBuffer): Picture

    fun cancel(job: Long)

    fun tryGpuAgain(): Backend

    /** Writes the deck as a PDF over [path], a file of Kern's own; [job] names the request for [cancel]. */
    fun exportPdf(path: String, options: PdfOptions, job: Long)

    /** Writes the slide as a picture [width] pixels across over [path], a PNG or JPEG by its ending. */
    fun exportPicture(slide: Int, path: String, width: Int, job: Long)

    /** The password the deck is saved with from the next save on, null for none. It is no step of undo. */
    fun setPassword(password: String?): Protection

    fun paragraphs(target: Target): List<String>

    /** The place in the body nearest a point of its layer. */
    fun hit(target: Target, x: Float, y: Float): Hit

    /** The body and place nearest a point among the bodies of a layer: a table's cells or a group's shapes. */
    fun hitLayer(slide: Int, layer: Long, x: Float, y: Float): Hit

    fun caret(target: Target, at: Position, upstream: Boolean): Caret

    fun selection(target: Target, from: Position, to: Position): List<Quad>

    /** The words of the slide no dictionary has; [language] is for text that names none. */
    fun spelling(slide: Int, language: String): List<SlideWord>

    /** Where the caret goes from [at], and whether it keeps to the text before the place. */
    fun move(target: Target, at: Position, upstream: Boolean, movement: Movement): Pair<Position, Boolean>

    fun style(target: Target, from: Position, to: Position): TextStyle

    /** An input method's text over the range; what it now composes is in the answer. */
    fun compose(target: Target, from: Position, to: Position, text: String): Composed

    /** Ends composing: what is composed stays. */
    fun commit()

    /** Types [text] over the range; `\n` ends a paragraph and U+000B breaks a line. */
    fun insertText(target: Target, from: Position, to: Position, text: String): Changes

    fun deleteText(target: Target, from: Position, to: Position): Changes

    fun setRunStyle(target: Target, from: Position, to: Position, change: RunChange): Changes

    fun setAlignment(target: Target, from: Position, to: Position, align: Align): Changes

    fun undo(): Changes

    fun redo(): Changes

    /** Every object of the slide, in the order they are drawn, a group before what it holds. */
    fun objects(slide: Int): List<ObjectEntry>

    fun details(slide: Int, shape: Int): ObjectDetails

    /** Makes [edits] in order; more than one, or a [name], is one step of undo, and all or none are made. */
    fun edit(edits: List<SlideEdit>, name: String? = null): Changes

    /** Keeps objects of [slide] for [SlideEdit.Paste]. */
    fun copyObjects(slide: Int, shapes: List<Int>)

    /** Keeps whole slides for [SlideEdit.PasteSlides]. */
    fun copySlides(slides: List<Int>)

    /** Keeps the style of the range for [SlideEdit.PasteStyle]. */
    fun copyStyle(target: Target, from: Position, to: Position)

    fun guides(slide: Int, moving: List<Int>): List<Guide>

    /** Puts the picture in the file at [path] on the slide, its box [at]. */
    fun insertPicture(slide: Int, path: String, at: Box): Changes

    /** Puts the model in the binary glTF file at [path] on the slide, fitted into [at]. */
    /** Embeds the audio or video file at [path], with [poster] shown while it does not play. */
    fun insertMedia(slide: Int, path: String, poster: String?, at: Box): Changes

    fun setPoster(slide: Int, shape: Int, path: String): Changes

    /** Fills [shapes], or with none the slide's background, with the picture file at [path]. */
    fun pictureFill(slide: Int, shapes: List<Int>, path: String, tile: Boolean): Changes

    /** Gives each paragraph of the range a bullet drawn from the picture file at [path]. */
    fun pictureBullet(target: Target, from: Position, to: Position, path: String): Changes

    /** The name to offer for the file [shape] embeds. */
    fun embeddedName(slide: Int, shape: Int): String

    /** Writes the file [shape] embeds to [path]; nothing of it is opened or run. */
    fun saveEmbedded(slide: Int, shape: Int, path: String)

    fun insertModel(slide: Int, path: String, at: Box): Changes

    fun modelInfo(slide: Int, shape: Int): ModelInfo

    /** Paints the model [shape] alone into [buffer] as [look] says; the slide is not changed. */
    fun modelPicture(slide: Int, shape: Int, look: ModelLook, job: Long, buffer: ByteBuffer): ModelShot

    /** Adds the WebVTT file at [path] to [shape]'s clip as a caption track named [label]. */
    fun addCaption(slide: Int, shape: Int, path: String, label: String): Changes

    fun comments(slide: Int): CommentThreads

    fun diagramGallery(): DiagramGallery

    fun diagram(slide: Int, shape: Int): DiagramData

    fun chartData(slide: Int, shape: Int): ChartData

    fun equations(target: Target): List<Equation>

    fun design(): List<MasterPage>

    fun deckThemes(): List<DeckTheme>

    fun headerFooter(slide: Int): HeaderFooterState

    fun layouts(): List<Layout>

    /** The deck's macros, their code and what to look at in it. Nothing is run. */
    fun macros(): DeckMacros

    /**
     * Runs the macro [name] (`Name` or `Module.Name`), giving it [shape] where it takes one; [slide] is the one the
     * editor shows. Returns when the macro ends; its questions and changes go to [screen] meanwhile, on this thread.
     * While it runs, the deck takes no other change.
     */
    fun runMacro(name: String, shape: MacroShape?, slide: Int?, screen: MacroScreen): MacroRun

    /** Stops the running macro at its next statement; a box it waits on still has to be answered. */
    fun stopMacro()

    /**
     * Writes the deck to its own file, to [path], or, with [copy], to a copy at [path] while staying with its own file.
     * A file already at [path] is kept unless [replace].
     */
    fun save(path: String?, copy: Boolean, replace: Boolean, accepted: List<String>): SaveOutcome
}
