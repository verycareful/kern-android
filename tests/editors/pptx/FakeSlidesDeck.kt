// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.Align
import dev.kern.slidesbridge.Backend
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Caret
import dev.kern.slidesbridge.Changes
import dev.kern.slidesbridge.Composed
import dev.kern.slidesbridge.DeckOpened
import dev.kern.slidesbridge.Hit
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.LayerRevision
import dev.kern.slidesbridge.Movement
import dev.kern.slidesbridge.Picture
import dev.kern.slidesbridge.Position
import dev.kern.slidesbridge.Quad
import dev.kern.slidesbridge.RunChange
import dev.kern.slidesbridge.SaveOutcome
import dev.kern.slidesbridge.SlideLayers
import dev.kern.slidesbridge.SlideRef
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import dev.kern.slidesbridge.Target
import dev.kern.slidesbridge.TextStyle
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ceil

/** The box of the one text shape on every slide of a [FakeSlidesDeck], in slide points. */
internal val TEXT_BOX = Box(100f, 100f, 400f, 200f)

internal const val TEXT_SHAPE = 2
internal const val TEXT_LAYER = (3L shl 32) or TEXT_SHAPE.toLong()

/** Points to a character and to a line of the fake's text. */
internal const val CHAR_WIDTH = 10f
internal const val LINE_HEIGHT = 20f

/**
 * A deck in memory, standing in for the engine: each slide holds one text shape, edited as the engine edits it, with
 * characters set [CHAR_WIDTH] apart. Saving writes the slides' text to [file].
 */
internal class FakeSlidesDeck(
    private val file: File,
    texts: List<String> = listOf("Hello world"),
) : SlidesDeck {
    private val bodies = texts.map { it.split('\n') }.toMutableList()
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

    fun text(slide: Int = 0): String = bodies[slide].joinToString("\n")

    override val opened = DeckOpened(
        slides = texts.indices.map { SlideRef(256 + it, "Slide ${it + 1}", false) },
        width = 960f,
        height = 540f,
        readOnly = false,
        replacedFonts = emptyList(),
        problems = emptyList(),
        backend = Backend(gpu = true, api = "opengl", chip = "fake"),
    )

    private fun index(slide: Int) = slide - 256

    override fun slide(slide: Int): SlideLayers {
        val background = LayerInfo(
            0, LayerOrigin.BACKGROUND, 0, revision, Box(0f, 0f, 960f, 540f), Box(0f, 0f, 960f, 540f),
            0f, false, false, "background", "", "",
        )
        val text = LayerInfo(
            TEXT_LAYER, LayerOrigin.SLIDE, TEXT_SHAPE, revision, TEXT_BOX, TEXT_BOX,
            0f, false, false, "shape", "TextBox", "",
        )
        return SlideLayers(background, listOf(text), emptyList(), emptyList())
    }

    override fun render(slide: Int, layer: Long, revision: Long, scale: Double, area: Box?, job: Long, buffer: ByteBuffer): Picture {
        if (revision != this.revision) throw SlidesException("Outdated", "outdated")
        renders++
        val box = area ?: if (layer == TEXT_LAYER) TEXT_BOX else Box(0f, 0f, 960f, 540f)
        val width = ceil(box.width * scale).toInt()
        val height = ceil(box.height * scale).toInt()
        return Picture(width, height, (box.x * scale).toInt(), (box.y * scale).toInt(), opened.backend)
    }

    override fun thumbnail(slide: Int, width: Int, job: Long, buffer: ByteBuffer) =
        Picture(width, width * 9 / 16, 0, 0, opened.backend)

    override fun cancel(job: Long) = Unit

    override fun tryGpuAgain() = opened.backend

    private fun body(target: Target): List<String> {
        if (target.shape != TEXT_SHAPE) throw SlidesException("NoText", "no text")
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

    override fun undo() = step(history, undone)

    override fun redo() = step(undone, history)

    override fun save(path: String?, copy: Boolean, replace: Boolean, accepted: List<String>): SaveOutcome {
        val missing = asks - accepted.toSet()
        if (missing.isNotEmpty()) return SaveOutcome(false, missing)
        (path?.let(::File) ?: file).writeText(bodies.joinToString("\u000C") { it.joinToString("\n") })
        return SaveOutcome(true, emptyList())
    }

    override fun close() {
        closed = true
    }
}
