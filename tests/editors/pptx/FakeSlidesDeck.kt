// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.ChartData
import dev.kern.slidesbridge.ChartOp
import dev.kern.slidesbridge.CommentOp
import dev.kern.slidesbridge.DeckTheme
import dev.kern.slidesbridge.DesignOp
import dev.kern.slidesbridge.HeaderFooter
import dev.kern.slidesbridge.HeaderFooterState
import dev.kern.slidesbridge.LayoutPage
import dev.kern.slidesbridge.MasterPage
import dev.kern.slidesbridge.ModelAnimation
import dev.kern.slidesbridge.ModelInfo
import dev.kern.slidesbridge.ModelLook
import dev.kern.slidesbridge.ModelShot
import dev.kern.slidesbridge.EngineNames
import dev.kern.slidesbridge.Equation
import dev.kern.slidesbridge.DiagramData
import dev.kern.slidesbridge.DiagramGallery
import dev.kern.slidesbridge.DiagramItem
import dev.kern.slidesbridge.DiagramLayout
import dev.kern.slidesbridge.DiagramLook
import dev.kern.slidesbridge.DiagramOp
import dev.kern.slidesbridge.CommentReply
import dev.kern.slidesbridge.CommentThreads
import dev.kern.slidesbridge.SlideComment
import dev.kern.slidesbridge.SlideWord
import dev.kern.slidesbridge.Align
import dev.kern.slidesbridge.Backend
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Caret
import dev.kern.slidesbridge.Changes
import dev.kern.slidesbridge.SlideControl
import dev.kern.slidesbridge.ControlKind
import dev.kern.slidesbridge.ControlFont
import dev.kern.slidesbridge.ControlAlign
import dev.kern.slidesbridge.Composed
import dev.kern.slidesbridge.DeckOpened
import dev.kern.slidesbridge.Guide
import dev.kern.slidesbridge.Hit
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.LayerRevision
import dev.kern.slidesbridge.DeckMacros
import dev.kern.slidesbridge.MacroRun
import dev.kern.slidesbridge.MacroScreen
import dev.kern.slidesbridge.MacroShape
import dev.kern.slidesbridge.Layout
import dev.kern.slidesbridge.Movement
import dev.kern.slidesbridge.ObjectDetails
import dev.kern.slidesbridge.ObjectEntry
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.PaintDetails
import dev.kern.slidesbridge.Picture
import dev.kern.slidesbridge.PdfOptions
import dev.kern.slidesbridge.Position
import dev.kern.slidesbridge.Problem
import dev.kern.slidesbridge.Protection
import dev.kern.slidesbridge.Quad
import dev.kern.slidesbridge.RunChange
import dev.kern.slidesbridge.SaveOutcome
import dev.kern.slidesbridge.ShowDeck
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.SlideLayers
import dev.kern.slidesbridge.SlideOp
import dev.kern.slidesbridge.SectionRef
import dev.kern.slidesbridge.SlideRef
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import dev.kern.slidesbridge.Target
import dev.kern.slidesbridge.TextAnchor
import dev.kern.slidesbridge.TextBoxDetails
import dev.kern.slidesbridge.TextDirection
import dev.kern.slidesbridge.TextFit
import dev.kern.slidesbridge.TextStyle
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.ceil

/** The box of the one text shape on every slide of a [FakeSlidesDeck], in slide points. */
internal val TEXT_BOX = Box(100f, 100f, 400f, 200f)

internal const val TEXT_SHAPE = 2

/** The picture beside the text, on a deck made with one. */
internal const val PICTURE_SHAPE = 3
internal val PICTURE_BOX = Box(600f, 300f, 200f, 100f)
internal const val TEXT_LAYER = (3L shl 32) or TEXT_SHAPE.toLong()

/** Points to a character and to a line of the fake's text. */
internal const val CHAR_WIDTH = 10f
internal const val LINE_HEIGHT = 20f

/**
 * A deck in memory, standing in for the engine: each slide holds one text shape, edited as the engine edits it, with
 * characters set [CHAR_WIDTH] apart. Saving writes the slides' text to [file].
 */
/** The layer kind of a model, and the preset the fake puts one on a slide as. */
private const val MODEL = "model"
private const val MODEL_PIXELS = 1.5f

private const val MASTER_PAGE = 100_000
internal const val LAYOUT_PAGE = 100_001
private const val CREATED = "2026-03-04T12:00:00"

internal class FakeSlidesDeck(
    opened: File,
    texts: List<String> = listOf("Hello world"),
    val showing: FakeShow = FakeShow(),
    /** Puts a picture, [PICTURE_SHAPE], on every slide. */
    private val pictured: Boolean = false,
    private val protected: Boolean = false,
    private val converted: Boolean = false,
    private val notCarried: List<Problem> = emptyList(),
    private val lockedFile: Boolean = false,
) : SlidesDeck, ShowDeck by showing {
    /** The deck's own file, which a save as moves. */
    private var file = opened

    /** The file a converted deck was read from, which the engine refuses to write. */
    private val original = opened.takeIf { converted }

    private val bodies = texts.map { it.split('\n') }.toMutableList()
    private val ids = texts.indices.map { 256 + it }.toMutableList()
    private val hidden = mutableSetOf<Int>()
    private var nextId = 256 + texts.size
    private val notes = mutableMapOf<Int, String>()

    /** The objects besides the text shape on each slide, by id: kind and box. */
    private val extras = mutableMapOf<Int, MutableMap<Int, Pair<String, Box>>>()
    private var textBox = TEXT_BOX
    private var nextShape = 10
    private val textBoxes = mutableSetOf<Int>()

    /** Every list of edits made, in order. */
    val edits = mutableListOf<List<SlideEdit>>()
    val copied = mutableListOf<Int>()

    private fun extrasOn(slide: Int) = extras.getOrPut(slide) {
        if (pictured) mutableMapOf(PICTURE_SHAPE to ("picture" to PICTURE_BOX)) else mutableMapOf()
    }
    private val history = ArrayDeque<Pair<Int, List<String>>>()
    private val undone = ArrayDeque<Pair<Int, List<String>>>()
    private var composingKey: Triple<Int, Int, Int>? = null
    private var revision = 1L

    var composes = 0
        private set
    var commits = 0
        private set
    var closed = false
        private set
    val styles = mutableListOf<Triple<Position, Position, RunChange>>()
    val alignments = mutableListOf<Align>()
    var asks: List<String> = emptyList()
    var renders = 0
        private set

    /** What was asked to be written, and whether writing fails. */
    val pdfExports = mutableListOf<PdfOptions>()
    val pictureExports = mutableListOf<Pair<Int, Int>>()
    var exportFails = false

    override fun exportPdf(path: String, options: PdfOptions, job: Long) {
        pdfExports += options
        export(path, "PDF of ${options.slides ?: "all"}")
    }

    override fun exportPicture(slide: Int, path: String, width: Int, job: Long) {
        pictureExports += slide to width
        export(path, "picture of $slide at $width")
    }

    private fun export(path: String, content: String) {
        File(path).writeText(content)
        if (exportFails) throw SlidesException("Io", "the disk is full")
    }

    /** The password the deck is saved with, as last set. */
    var password: String? = null
        private set

    private val sectionNames = mutableMapOf<Int, String>()

    fun text(slide: Int = 0): String = bodies[slide].joinToString("\n")

    override val opened = DeckOpened(
        slides = texts.indices.map { SlideRef(256 + it, "Slide ${it + 1}", false) },
        width = 960f,
        height = 540f,
        readOnly = lockedFile,
        replacedFonts = emptyList(),
        problems = emptyList(),
        backend = Backend(gpu = true, api = "opengl", chip = "fake"),
        protected = protected,
        converted = converted,
        notCarried = notCarried,
    )

    private fun index(slide: Int) = ids.indexOf(slide)

    private fun slideRefs() = ids.mapIndexed { i, id -> SlideRef(id, "Slide ${i + 1}", id in hidden) }

    override fun slide(slide: Int): SlideLayers {
        val background = LayerInfo(
            0, LayerOrigin.BACKGROUND, 0, revision, Box(0f, 0f, 960f, 540f), Box(0f, 0f, 960f, 540f),
            0f, false, false, "background", "", "",
        )
        val text = LayerInfo(
            TEXT_LAYER, LayerOrigin.SLIDE, TEXT_SHAPE, revision, textBox, textBox,
            0f, false, false, "shape", "TextBox", "",
        )
        val others = extrasOn(slide).map { (shape, what) ->
            LayerInfo(100L + shape, LayerOrigin.SLIDE, shape, revision, what.second, what.second, 0f, false, false, what.first, what.first, "")
        }
        val held = controls.map {
            LayerInfo(200L + it.shape, LayerOrigin.SLIDE, it.shape, revision, it.box, it.box, 0f, false, false, "control", it.name, "")
        }
        return SlideLayers(background, listOf(text) + others + held, emptyList(), emptyList(), notes[slide].orEmpty(), controls)
    }

    override fun render(slide: Int, layer: Long, revision: Long, scale: Double, area: Box?, job: Long, buffer: ByteBuffer): Picture {
        if (revision != this.revision) throw SlidesException("Outdated", "outdated")
        renders++
        val box = area ?: if (layer == TEXT_LAYER) textBox else Box(0f, 0f, 960f, 540f)
        val width = ceil(box.width * scale).toInt()
        val height = ceil(box.height * scale).toInt()
        return Picture(width, height, (box.x * scale).toInt(), (box.y * scale).toInt(), opened.backend)
    }

    override fun thumbnail(slide: Int, width: Int, job: Long, buffer: ByteBuffer) =
        Picture(width, width * 9 / 16, 0, 0, opened.backend)

    override fun cancel(job: Long) = Unit

    override fun tryGpuAgain() = opened.backend

    private fun body(target: Target): List<String> {
        if (target.shape in textBoxes) return listOf("")
        // A master or layout page of the fake holds no written text.
        if (target.shape != TEXT_SHAPE || target.slide !in ids) throw SlidesException("NoText", "no text")
        return bodies[index(target.slide)]
    }

    override fun paragraphs(target: Target) = body(target)

    private fun caretPoint(at: Position): Pair<Float, Float> =
        TEXT_BOX.x + at.offset * CHAR_WIDTH to TEXT_BOX.y + at.paragraph * LINE_HEIGHT

    private fun nearest(target: Target, x: Float, y: Float): Position {
        val body = body(target)
        val paragraph = ((y - TEXT_BOX.y) / LINE_HEIGHT).toInt().coerceIn(0, body.lastIndex)
        val offset = Math.round((x - TEXT_BOX.x) / CHAR_WIDTH).coerceIn(0, body[paragraph].length)
        return Position(paragraph, offset)
    }

    override fun hit(target: Target, x: Float, y: Float) = Hit(target, nearest(target, x, y), false)

    override fun hitLayer(slide: Int, layer: Long, x: Float, y: Float): Hit {
        val target = Target(slide, TEXT_SHAPE)
        return Hit(target, nearest(target, x, y), false)
    }

    override fun caret(target: Target, at: Position, upstream: Boolean): Caret {
        val (x, y) = caretPoint(at)
        return Caret(TEXT_LAYER, x, y, x, y + LINE_HEIGHT, at.offset * CHAR_WIDTH.toDouble())
    }

    /** As the engine would for "teh" on any slide. */
    override fun spelling(slide: Int, language: String): List<SlideWord> =
        bodies.getOrNull(ids.indexOf(slide)).orEmpty().flatMapIndexed { paragraph, text ->
            Regex("teh").findAll(text).map {
                SlideWord(Target(slide, TEXT_SHAPE, null), Position(paragraph, it.range.first), Position(paragraph, it.range.last + 1), it.value)
            }.toList()
        }

    override fun selection(target: Target, from: Position, to: Position): List<Quad> {
        val (left, top) = caretPoint(from)
        val (right, bottom) = caretPoint(to)
        return listOf(Quad(floatArrayOf(left, top, right, top, right, bottom + LINE_HEIGHT, left, bottom + LINE_HEIGHT)))
    }

    private fun flat(body: List<String>, at: Position) = body.take(at.paragraph).sumOf { it.length + 1 } + at.offset

    private fun position(body: List<String>, offset: Int): Position {
        var left = offset
        var paragraph = 0
        while (paragraph < body.lastIndex && left > body[paragraph].length) left -= body[paragraph++].length + 1
        return Position(paragraph, left)
    }

    override fun move(target: Target, at: Position, upstream: Boolean, movement: Movement): Pair<Position, Boolean> {
        val body = body(target)
        val length = body.joinToString("\n").length
        val offset = flat(body, at)
        val line = body[at.paragraph]
        val to = when (movement) {
            Movement.ClusterBack -> position(body, (offset - 1).coerceAtLeast(0))
            Movement.ClusterForward -> position(body, (offset + 1).coerceAtMost(length))
            Movement.WordBack -> Position(at.paragraph, line.lastIndexOf(' ', (at.offset - 2).coerceAtLeast(0)) + 1)
            Movement.WordForward -> Position(at.paragraph, line.indexOf(' ', at.offset).let { if (it < 0) line.length else it + 1 })
            Movement.LineStart -> Position(at.paragraph, 0)
            Movement.LineEnd -> Position(at.paragraph, line.length)
            is Movement.LineUp -> nearest(target, TEXT_BOX.x + movement.column.toFloat(), TEXT_BOX.y + (at.paragraph - 1) * LINE_HEIGHT)
            is Movement.LineDown -> nearest(target, TEXT_BOX.x + movement.column.toFloat(), TEXT_BOX.y + (at.paragraph + 1) * LINE_HEIGHT)
        }
        return to to false
    }

    override fun style(target: Target, from: Position, to: Position) = TextStyle(size = 18f, align = Align.LEFT)

    private fun replace(target: Target, from: Position, to: Position, text: String, joins: Boolean): Changes {
        val index = index(target.slide)
        val body = body(target)
        val whole = body.joinToString("\n")
        val start = flat(body, from)
        val end = flat(body, to)
        val next = (whole.substring(0, start) + text + whole.substring(end)).split('\n')
        if (!joins) history.addLast(index to body)
        undone.clear()
        bodies[index] = next
        revision++
        return changes(target, position(next, start + text.length))
    }

    private fun changes(target: Target, caret: Position) = Changes(
        redrawn = emptyList(),
        layers = listOf(LayerRevision(target.slide, TEXT_LAYER, revision)),
        caretTarget = target,
        caret = caret,
        slides = null,
        modified = history.isNotEmpty(),
        canUndo = history.isNotEmpty(),
        canRedo = undone.isNotEmpty(),
    )

    override fun compose(target: Target, from: Position, to: Position, text: String): Composed {
        composes++
        val body = body(target)
        val start = flat(body, from)
        // Composing on over the range just composed is one step of undo, as in the engine.
        val goesOn = composingKey == Triple(target.slide, start, flat(body, to))
        val changes = replace(target, from, to, text, goesOn)
        val after = bodies[index(target.slide)]
        composingKey = Triple(target.slide, start, start + text.length)
        return Composed(position(after, start), position(after, start + text.length), changes)
    }

    override fun commit() {
        commits++
        composingKey = null
    }

    override fun insertText(target: Target, from: Position, to: Position, text: String) =
        replace(target, from, to, text, false)

    override fun deleteText(target: Target, from: Position, to: Position) = replace(target, from, to, "", false)

    override fun setRunStyle(target: Target, from: Position, to: Position, change: RunChange): Changes {
        styles += Triple(from, to, change)
        revision++
        return changes(target, to)
    }

    override fun setAlignment(target: Target, from: Position, to: Position, align: Align): Changes {
        alignments += align
        revision++
        return changes(target, to)
    }

    private fun step(from: ArrayDeque<Pair<Int, List<String>>>, onto: ArrayDeque<Pair<Int, List<String>>>): Changes {
        val (index, body) = from.removeLastOrNull()
            ?: return Changes(emptyList(), emptyList(), null, null, null, history.isNotEmpty(), history.isNotEmpty(), undone.isNotEmpty())
        onto.addLast(index to bodies[index])
        bodies[index] = body
        revision++
        val target = Target(256 + index, TEXT_SHAPE)
        return changes(target, position(body, body.joinToString("\n").length))
    }

    var classicComments = false
    private val threads = mutableMapOf<Int, MutableList<SlideComment>>()
    private var nextComment = 1

    /** The turns of every model put on a slide, by shape. */
    val modelTurns = mutableMapOf<Int, List<Double>>()
    var modelAnimations = emptyList<ModelAnimation>()

    /** Every frame of a model asked for. */
    val looks = mutableListOf<ModelLook>()

    /** What each model file put on a slide held. */
    val modelsInserted = mutableListOf<String>()

    val mediaInserted = mutableListOf<Pair<String, String?>>()

    override fun insertMedia(slide: Int, path: String, poster: String?, at: Box): Changes {
        mediaInserted += File(path).extension to File(path).readText()
        return edit(listOf(SlideEdit.Objects(slide, ObjectOp.InsertShape("media", at))))
    }

    override fun embeddedName(slide: Int, shape: Int) = "budget.xlsx"

    override fun saveEmbedded(slide: Int, shape: Int, path: String) = File(path).writeText("cells of $shape")

    val pictureFills = mutableListOf<Pair<List<Int>, Boolean>>()

    override fun pictureFill(slide: Int, shapes: List<Int>, path: String, tile: Boolean): Changes {
        pictureFills += shapes to tile
        return edit(emptyList(), null)
    }

    val pictureBullets = mutableListOf<Pair<Position, Position>>()

    override fun pictureBullet(target: Target, from: Position, to: Position, path: String): Changes {
        pictureBullets += from to to
        return edit(emptyList(), null)
    }

    val postersSet = mutableListOf<Int>()

    override fun setPoster(slide: Int, shape: Int, path: String): Changes {
        postersSet += shape
        return edit(emptyList(), null)
    }

    override fun insertModel(slide: Int, path: String, at: Box): Changes {
        modelsInserted += File(path).readText()
        val changes = edit(listOf(SlideEdit.Objects(slide, ObjectOp.InsertShape(MODEL, at))))
        modelTurns[changes.shapes.single()] = listOf(0.0, 0.0, 0.0)
        return changes
    }

    override fun modelInfo(slide: Int, shape: Int) = ModelInfo(modelTurns.getValue(shape), modelAnimations)

    override fun modelPicture(slide: Int, shape: Int, look: ModelLook, job: Long, buffer: ByteBuffer): ModelShot {
        looks += look
        val box = extrasOn(slide).getValue(shape).second
        val picture = Picture(ceil(box.width * MODEL_PIXELS).toInt(), ceil(box.height * MODEL_PIXELS).toInt(), 0, 0, opened.backend)
        return ModelShot(picture, box.width, box.height)
    }

    val captionsAdded = mutableListOf<Triple<Int, String, String>>()

    override fun addCaption(slide: Int, shape: Int, path: String, label: String): Changes {
        captionsAdded += Triple(shape, File(path).readText(), label)
        return edit(emptyList(), null)
    }

    override fun comments(slide: Int) = CommentThreads(classicComments, threads[slide].orEmpty().toList())

    private fun apply(slide: Int, op: CommentOp) {
        val list = threads.getOrPut(slide) { mutableListOf() }
        fun replies(change: (List<CommentReply>) -> List<CommentReply>) =
            list.replaceAll { it.copy(replies = change(it.replies)) }
        when (op) {
            is CommentOp.Add -> list += SlideComment("c${nextComment++}", op.author, CREATED, op.text, false, emptyList())
            is CommentOp.Reply -> list.replaceAll {
                if (it.id != op.comment) it else it.copy(replies = it.replies + CommentReply("c${nextComment++}", op.author, CREATED, op.text))
            }
            is CommentOp.Edit -> {
                list.replaceAll { if (it.id == op.comment) it.copy(text = op.text) else it }
                replies { all -> all.map { if (it.id == op.comment) it.copy(text = op.text) else it } }
            }
            is CommentOp.Delete -> {
                list.removeAll { it.id == op.comment }
                replies { all -> all.filter { it.id != op.comment } }
            }
            is CommentOp.Resolve -> list.replaceAll { if (it.id == op.comment) it.copy(resolved = op.resolved) else it }
        }
    }

    private var items = listOf(DiagramItem("p1", "One", emptyList()), DiagramItem("p2", "Two", emptyList()))
    private var diagramLayout = "list"

    override fun diagramGallery() = DiagramGallery(
        listOf(DiagramLayout("list", "Block list", "list"), DiagramLayout("steps", "Steps", "process")),
        listOf(DiagramLook("accent1", "Accent 1")),
        listOf(DiagramLook("simple", "Simple")),
    )

    override fun diagram(slide: Int, shape: Int) = DiagramData(diagramLayout, null, null, items)

    private fun apply(op: DiagramOp) {
        fun walk(list: List<DiagramItem>, change: (DiagramItem) -> DiagramItem): List<DiagramItem> =
            list.map { change(it.copy(children = walk(it.children, change))) }
        when (op) {
            is DiagramOp.SetText -> items = walk(items) { if (it.id == op.point) it.copy(text = op.text) else it }
            is DiagramOp.Add -> items = items + DiagramItem("p${items.size + 1}", op.text, emptyList())
            is DiagramOp.Remove -> items = items.filter { it.id != op.point }
            is DiagramOp.SetLayout -> diagramLayout = op.layout
            else -> Unit
        }
    }

    private val grid = mutableListOf<MutableList<Any?>>(mutableListOf(null, "Sales"), mutableListOf("North", 4.0))

    override fun chartData(slide: Int, shape: Int) = ChartData("Sheet1", grid.map { it.toList() })

    private fun apply(op: ChartOp) {
        if (op !is ChartOp.SetCell) return
        val column = op.reference.takeWhile { it.isLetter() }.fold(0) { sum, c -> sum * 26 + (c - 'A' + 1) } - 1
        val row = op.reference.dropWhile { it.isLetter() }.toInt() - 1
        while (grid.size <= row) grid.add(mutableListOf())
        while (grid[row].size <= column) grid[row].add(null)
        grid[row][column] = op.value
    }

    private val written = mutableListOf<Equation>()

    override fun equations(target: Target) = written.toList()

    private fun apply(edit: SlideEdit.PutEquation) {
        if (edit.linear.endsWith(")") && '(' !in edit.linear) throw SlidesException(EngineNames.BAD_VALUE, "a bracket closes that was not opened")
        written.removeAll { it.paragraph == edit.at.paragraph && it.offset == edit.at.offset }
        written += Equation(edit.at.paragraph, edit.at.offset, edit.linear, edit.display)
    }

    private var layoutPages = listOf(LayoutPage(LAYOUT_PAGE, "title", "Title Slide"))
    private var furniture = HeaderFooterState(HeaderFooter(), HeaderFooter())

    override fun design() = listOf(MasterPage(MASTER_PAGE, "Office", listOf("dk1" to "000000"), "Carlito", "Carlito", layoutPages))

    override fun deckThemes() = listOf(DeckTheme("Plain", false, listOf("000000"), listOf("Carlito")))

    override fun headerFooter(slide: Int) = furniture

    private fun apply(op: DesignOp) {
        when (op) {
            is DesignOp.AddLayout -> layoutPages = layoutPages + LayoutPage(LAYOUT_PAGE + layoutPages.size, op.name, op.name)
            is DesignOp.Delete -> layoutPages = layoutPages.filter { it.page != op.page }
            else -> Unit
        }
    }

    override fun undo() = step(history, undone)

    override fun redo() = step(undone, history)

    override fun setPassword(password: String?): Protection {
        this.password = password
        return Protection(password != null, modified = true)
    }

    override fun save(path: String?, copy: Boolean, replace: Boolean, accepted: List<String>): SaveOutcome {
        // A macro-enabled file holds the macros, so the engine does not ask about them.
        val held = if (path?.endsWith(".pptm") == true) listOf("dropsMacros") else emptyList()
        val missing = asks - accepted.toSet() - held.toSet()
        if (missing.isNotEmpty()) return SaveOutcome(false, missing)
        if (path != null && File(path) == original) throw SlidesException("Unsupported", "the old presentation is never written")
        (path?.let(::File) ?: file).writeText(bodies.joinToString("\u000C") { it.joinToString("\n") })
        if (path != null && !copy) file = File(path)
        return SaveOutcome(true, emptyList())
    }

    override fun objects(slide: Int): List<ObjectEntry> = listOf(ObjectEntry(TEXT_SHAPE, "shape", "TextBox", false, null)) +
        extrasOn(slide).map { (shape, what) -> ObjectEntry(shape, what.first, what.first, false, null) }

    override fun details(slide: Int, shape: Int) = ObjectDetails(
        shape, "shape", "", "", "", PaintDetails("none"), null, null,
        TextBoxDetails(TextAnchor.TOP, true, TextDirection.HORIZONTAL, 1, TextFit.NONE), emptyList(), table, threeD, points,
        connections[shape].orEmpty(),
        connector,
    )

    /** What every object answers as a connector. */
    var connector: dev.kern.slidesbridge.ConnectorDetails? = null

    /** The connection sites each object answers with. */
    var connections = emptyMap<Int, List<Pair<Float, Float>>>()

    var points = emptyList<dev.kern.slidesbridge.OutlinePoint>()

    /** The table every object answers with. */
    var table: dev.kern.slidesbridge.TableDetails? = null

    /** The 3-D settings every object answers with. */
    var threeD: dev.kern.slidesbridge.ThreeDDetails? = null

    override fun edit(edits: List<SlideEdit>, name: String?): Changes {
        this.edits += edits
        var made = emptyList<Int>()
        var structure = false
        for (edit in edits) {
            when (edit) {
                is SlideEdit.Objects -> made = apply(edit.slide, edit.op)
                is SlideEdit.Timing -> Unit
                is SlideEdit.PutEquation -> apply(edit)
                is SlideEdit.Design -> apply(edit.op)
                is SlideEdit.Chart -> apply(edit.op)
                is SlideEdit.Diagram -> apply(edit.op)
                is SlideEdit.Comment -> apply(edit.slide, edit.op)
                is SlideEdit.Slides -> structure = apply(edit.op) || structure
                is SlideEdit.ReplaceText -> replace(edit.target, edit.from, edit.to, edit.text, false)
                is SlideEdit.Paste -> {
                    made = listOf(nextShape++)
                    extrasOn(edit.slide)[made.single()] = "shape" to PICTURE_BOX
                }
                else -> Unit
            }
        }
        revision++
        return Changes(
            redrawn = if (structure) ids.toList() else edits.filterIsInstance<SlideEdit.Objects>().map { it.slide },
            layers = emptyList(),
            caretTarget = null,
            caret = null,
            slides = if (structure) slideRefs() else null,
            sections = ids.filter { it in sectionNames }.map { SectionRef(sectionNames.getValue(it), listOf(it)) },
            modified = true,
            canUndo = true,
            canRedo = false,
            shapes = made,
            comments = edits.filterIsInstance<SlideEdit.Comment>().map { it.slide },
            design = edits.any { it is SlideEdit.Design },
        )
    }

    /** Changes objects, answering those made. */
    private fun apply(slide: Int, op: ObjectOp): List<Int> {
        val others = extrasOn(slide)
        fun add(kind: String, box: Box): List<Int> {
            val id = nextShape++
            others[id] = kind to box
            return listOf(id)
        }
        fun move(shape: Int, to: (Box) -> Box) {
            if (shape == TEXT_SHAPE) textBox = to(textBox) else others[shape]?.let { others[shape] = it.first to to(it.second) }
        }
        return when (op) {
            is ObjectOp.InsertShape -> add(if (op.preset == MODEL) MODEL else "shape", op.at)
            is ObjectOp.InsertConnector -> add("connector", Box(op.from.first, op.from.second, op.to.first - op.from.first, op.to.second - op.from.second))
            is ObjectOp.SetView -> emptyList<Int>().also { modelTurns[op.shape] = op.turns }
            is ObjectOp.RotateModel -> emptyList<Int>().also {
                val (x, y, z) = modelTurns.getValue(op.shape)
                modelTurns[op.shape] = listOf(x + op.aboutRight, y + op.aboutUp, z)
            }
            is ObjectOp.InsertChart -> { extrasOn(slide)[nextShape] = "chart" to op.at; listOf(nextShape++) }
            is ObjectOp.AddStroke, is ObjectOp.EraseStroke -> emptyList()
            is ObjectOp.InsertDiagram -> { extrasOn(slide)[nextShape] = "diagram" to op.at; listOf(nextShape++) }
            is ObjectOp.InsertTextBox -> add("shape", op.at).also { textBoxes += it }
            is ObjectOp.InsertTable -> add("table", op.at)
            is ObjectOp.Move -> emptyList<Int>().also { op.shapes.forEach { s -> move(s) { it.copy(x = it.x + op.dx, y = it.y + op.dy) } } }
            is ObjectOp.Resize -> emptyList<Int>().also { move(op.shape) { op.to } }
            is ObjectOp.Delete -> emptyList<Int>().also { op.shapes.forEach(others::remove) }
            is ObjectOp.SetControl -> emptyList<Int>().also {
                controls = controls.map { if (it.shape == op.shape) it.copy(text = op.text) else it }
            }
            else -> emptyList()
        }
    }

    /** Changes the list of slides, answering whether it did. */
    private fun apply(op: SlideOp): Boolean {
        when (op) {
            is SlideOp.Add -> {
                ids.add(op.at, nextId++)
                bodies.add(op.at, listOf(""))
            }
            is SlideOp.Duplicate -> op.slides.forEach {
                val at = index(it)
                ids.add(at + 1, nextId++)
                bodies.add(at + 1, bodies[at])
            }
            is SlideOp.Delete -> op.slides.forEach {
                bodies.removeAt(index(it))
                ids.removeAt(index(it))
            }
            is SlideOp.Move -> op.slides.forEach {
                val at = index(it)
                val id = ids.removeAt(at)
                val body = bodies.removeAt(at)
                ids.add(op.to, id)
                bodies.add(op.to, body)
            }
            is SlideOp.Hide -> op.slides.forEach { if (op.hidden) hidden += it else hidden -= it }
            is SlideOp.SetSection -> {
                val name = op.name
                if (name == null) sectionNames.remove(op.at) else sectionNames[op.at] = name
            }
            is SlideOp.SetNotes -> {
                notes[op.slide] = op.text
                return false
            }
            else -> return false
        }
        return true
    }

    override fun copyObjects(slide: Int, shapes: List<Int>) {
        copied += shapes
    }

    override fun copySlides(slides: List<Int>) {
        copied += slides
    }

    override fun copyStyle(target: Target, from: Position, to: Position) = Unit

    override fun guides(slide: Int, moving: List<Int>) = listOf(Guide(true, 480f))

    override fun insertPicture(slide: Int, path: String, at: Box): Changes =
        edit(listOf(SlideEdit.Objects(slide, ObjectOp.InsertShape("picture", at))))

    override fun layouts() = listOf(Layout("title", "Title Slide", "title"), Layout("obj", "Title and Content", "obj"))

    /** The slide's controls, each drawn as a layer of its own on every slide. */
    var controls = emptyList<SlideControl>()

    var deckMacros = DeckMacros(emptyList(), emptyList(), emptyList(), null)

    /** Every run asked for: the name, the shape given to it and the slide on screen. */
    val macroRuns = CopyOnWriteArrayList<Triple<String, MacroShape?, Int?>>()

    /** What a run does, on the thread that runs it. */
    var macroBody: (MacroScreen) -> MacroRun = { macroDone() }

    @Volatile
    var macroStopped = false

    /** The answer of a run that changed nothing. */
    fun macroDone(error: dev.kern.slidesbridge.MacroFailure? = null, modified: Boolean = false) =
        MacroRun(error, true, Changes(emptyList(), emptyList(), null, null, null, modified, modified, false))

    override fun macros(): DeckMacros = deckMacros

    override fun runMacro(name: String, shape: MacroShape?, slide: Int?, screen: MacroScreen): MacroRun {
        macroRuns += Triple(name, shape, slide)
        macroStopped = false
        return macroBody(screen)
    }

    override fun stopMacro() {
        macroStopped = true
    }

    override fun close() {
        closed = true
    }
}

/** A control named [name], [text] in it where it is a text box and on it otherwise. */
internal fun control(
    shape: Int,
    kind: ControlKind,
    name: String,
    box: Box,
    text: String = "",
    multiLine: Boolean = false,
) = SlideControl(
    shape, name, kind,
    caption = if (kind == ControlKind.TEXT_BOX) "" else text,
    text = if (kind == ControlKind.TEXT_BOX) text else "",
    foreColour = 0xFF000000.toInt(), backColour = 0xFFFFFFFF.toInt(), opaque = true, wraps = true, multiLine = multiLine,
    box = box, rotation = 0f, align = ControlAlign.LEFT, font = ControlFont("Arial", 14f, false, false, false),
)
