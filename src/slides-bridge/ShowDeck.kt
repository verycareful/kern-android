// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer

/** What the slide show is told to do; [wire] is the engine's `op`. */
sealed interface ShowOp {
    data class Start(val from: Int?, val custom: Int? = null, val presenter: Boolean = false) : ShowOp

    data object Next : ShowOp

    data object Previous : ShowOp

    data class GoTo(val slide: Int) : ShowOp

    /** A press on [shape], at [x], [y] in slide points. */
    data class Click(val origin: LayerOrigin, val shape: Int, val x: Float, val y: Float) : ShowOp

    data object ClickThrough : ShowOp

    data class Blank(val white: Boolean) : ShowOp

    data object Stop : ShowOp
}

/** What the engine did about the last [ShowOp]. */
sealed interface ShowMove {
    data object Stay : ShowMove

    data object Step : ShowMove

    data object Fired : ShowMove

    data class Slide(val from: Int?, val to: Int, val forward: Boolean) : ShowMove

    data object End : ShowMove

    data object Exit : ShowMove

    /** A web link, asked about before it is opened. */
    data class Url(val url: String) : ShowMove

    data class Media(val shape: Int) : ShowMove

    data object Blank : ShowMove

    /** An action Kern will not take: `program`, `macro`, `file` or `unknown`. A `macro` one names the [macro], which
     *  runs only if the user chooses to. */
    data class Refused(val why: String, val macro: String? = null) : ShowMove
}

/** An animation started by pressing its trigger; [duration] is null while it repeats for ever. */
data class FiredSequence(val sequence: Int, val clicks: Int, val duration: Double?)

/** A fired sequence and the milliseconds since its click. */
data class FiredAt(val sequence: Int, val clicks: Int, val ms: Double)

data class ShowStanding(
    val move: ShowMove,
    /** Null once the show is over. */
    val slide: Int?,
    val step: Int,
    val clicks: Int,
    /** How long the animations of this step run, null while they repeat for ever. */
    val duration: Double?,
    val fired: List<FiredSequence>,
    /** The slide `next` arrives at once the animations are through. */
    val following: Int?,
    /** Milliseconds after which the slide moves on by itself. */
    val advanceAfter: Double?,
    /** True for white, false for black, null when the slide shows. */
    val blank: Boolean?,
    val transition: SlideTransition? = null,
)

/** One picture of an animated shape at one moment. */
data class ShowPiece(
    /** The part of the shape to paint, as the engine writes it; null for the whole shape. */
    val part: String?,
    val bounds: Box,
    val visible: Boolean,
    val opacity: Float,
    /** `[a, b, c, d, e, f]`: carries the picture, drawn unturned where it rests, to where it stands. */
    val transform: FloatArray,
    /** The areas of the picture that show, as x, y pairs in slide points; null for all of it. */
    val clip: List<FloatArray>?,
    /** The colours and letter styles an emphasis effect gives the piece now, as the engine writes them; null for none. */
    val emphasis: String? = null,
)

/** The animated layers of one moment; a layer not listed is drawn as the slide draws it. */
data class ShowFrame(val layers: Map<Long, List<ShowPiece>>)

data class CustomShow(val id: Int, val name: String)

enum class ClipStart { WHEN_CLICKED, IN_CLICK_SEQUENCE, AUTOMATICALLY }

/** A sound or video on a slide. Times are milliseconds; the trims are counted from each end. */
data class ShowClip(
    val shape: Int,
    val name: String,
    val video: Boolean,
    /** False for a linked file, which is never opened. */
    val embedded: Boolean,
    val contentType: String?,
    val size: Long,
    val trimStart: Double = 0.0,
    val trimEnd: Double = 0.0,
    val fadeIn: Double = 0.0,
    val fadeOut: Double = 0.0,
    val volume: Double = 1.0,
    val mute: Boolean = false,
    val start: ClipStart = ClipStart.IN_CLICK_SEQUENCE,
    val loop: Boolean = false,
    val acrossSlides: Boolean = false,
    val hideWhenStopped: Boolean = false,
    val fullScreen: Boolean = false,
    /** The names of its caption tracks, in the file's order. */
    val captions: List<String> = emptyList(),
)

/** The part of a deck the slide show uses. */
interface ShowDeck {
    fun show(op: ShowOp): ShowStanding

    /** The slide at [step] (null: all its clicks done), [ms] into it (null: settled). */
    fun frame(slide: Int, step: Int?, ms: Double?, fired: List<FiredAt>): ShowFrame

    /** As [SlidesDeck.render], for one [ShowPiece.part] of a layer, or with what [ShowPiece.emphasis] gives it. */
    fun renderPiece(
        slide: Int,
        layer: LayerInfo,
        part: String?,
        scale: Double,
        area: Box,
        job: Long,
        buffer: ByteBuffer,
        emphasis: String? = null,
    ): Picture

    fun customShows(slide: Int): List<CustomShow>

    fun clips(slide: Int): List<ShowClip>

    fun effects(slide: Int): List<SlideEffect>

    fun transition(slide: Int): SlideTransition

    /** The moment [ms] into the arrival at [slide]. */
    fun transitionFrame(slide: Int, ms: Double): TransitionFrame

    /** The whole slide at [step] (null: as it ends), [width] pixels wide. */
    fun still(slide: Int, step: Int?, width: Int, job: Long, buffer: ByteBuffer): Picture

    fun morphPicture(from: Int, to: Int, ms: Double, width: Int, job: Long, buffer: ByteBuffer): Picture

    /** Reads up to [length] bytes of [shape]'s clip from [from] into [into], and answers how many came. */
    fun mediaBytes(slide: Int, shape: Int, from: Long, length: Int, into: ByteBuffer): Int

    /** Reads caption track [index] of [shape]'s clip, a WebVTT file, into [into], and answers its length. */
    fun caption(slide: Int, shape: Int, index: Int, into: ByteBuffer): Int
}

/** The show's requests and answers as JSON. */
internal object ShowWire {

    fun op(op: ShowOp): JSONObject = when (op) {
        is ShowOp.Start -> tagged("start").put("presenter", op.presenter).also { value ->
            op.from?.let { value.put("from", it.toUInt().toLong()) }
            op.custom?.let { value.put("custom", it.toUInt().toLong()) }
        }
        ShowOp.Next -> tagged("next")
        ShowOp.Previous -> tagged("previous")
        is ShowOp.GoTo -> tagged("goTo").put("slide", op.slide.toUInt().toLong())
        is ShowOp.Click -> tagged("click")
            .put(
                "origin",
                when (op.origin) {
                    LayerOrigin.MASTER -> "master"
                    LayerOrigin.LAYOUT -> "layout"
                    LayerOrigin.SLIDE, LayerOrigin.BACKGROUND -> "slide"
                },
            )
            .put("shape", op.shape)
            .put("at", JSONArray().put(op.x.toDouble()).put(op.y.toDouble()))
        ShowOp.ClickThrough -> tagged("clickThrough")
        is ShowOp.Blank -> tagged("blank").put("colour", if (op.white) "white" else "black")
        ShowOp.Stop -> tagged("stop")
    }

    private fun tagged(type: String) = JSONObject().put("type", type)

    fun fired(fired: List<FiredAt>): JSONArray =
        JSONArray(fired.map { JSONObject().put("sequence", it.sequence).put("clicks", it.clicks).put("ms", it.ms) })

    fun standing(answer: JSONObject) = ShowStanding(
        move = move(answer.getJSONObject("move")),
        slide = if (answer.isNull("slide")) null else answer.getLong("slide").toInt(),
        step = answer.optInt("step"),
        clicks = answer.optInt("clicks"),
        duration = number(answer, "duration"),
        fired = answer.optJSONArray("fired")?.objects().orEmpty().map {
            FiredSequence(it.getInt("sequence"), it.getInt("clicks"), number(it, "duration"))
        },
        following = if (answer.isNull("following")) null else answer.getLong("following").toInt(),
        advanceAfter = number(answer, "advanceAfter"),
        blank = if (answer.isNull("blank")) null else answer.getString("blank") == "white",
        transition = answer.optJSONObject("transition")?.let(TimingWire::transition),
    )

    private fun number(value: JSONObject, key: String): Double? = if (value.isNull(key)) null else value.getDouble(key)

    private fun move(move: JSONObject): ShowMove = when (val type = move.getString("type")) {
        "stay" -> ShowMove.Stay
        "step" -> ShowMove.Step
        "fired" -> ShowMove.Fired
        "slide" -> ShowMove.Slide(
            from = if (move.isNull("from")) null else move.getLong("from").toInt(),
            to = move.getLong("to").toInt(),
            forward = move.getBoolean("forward"),
        )
        "end" -> ShowMove.End
        "exit" -> ShowMove.Exit
        "url" -> ShowMove.Url(move.getString("url"))
        "media" -> ShowMove.Media(move.getInt("shape"))
        "blank" -> ShowMove.Blank
        "refused" -> ShowMove.Refused(move.getString("why"), if (move.isNull("macro")) null else move.getString("macro"))
        else -> throw SlidesException(EngineNames.UNREADABLE, type)
    }

    fun frame(answer: JSONObject) = ShowFrame(
        answer.getJSONArray("layers").objects().associate { layer ->
            layer.getLong("layer") to layer.getJSONArray("pieces").objects().map(::piece)
        },
    )

    private fun piece(value: JSONObject): ShowPiece {
        val bounds = value.getJSONArray("bounds")
        val transform = value.getJSONArray("transform")
        val clip = value.optJSONArray("clip")
        val tints = value.optJSONArray("tints")
        val styles = value.optJSONObject("styles")
        val emphasised = (tints?.length() ?: 0) > 0 || (styles?.length() ?: 0) > 0
        return ShowPiece(
            part = value.optJSONObject("part")?.toString(),
            bounds = Box(
                bounds.getDouble(0).toFloat(),
                bounds.getDouble(1).toFloat(),
                bounds.getDouble(2).toFloat(),
                bounds.getDouble(3).toFloat(),
            ),
            visible = value.getBoolean("visible"),
            opacity = value.getDouble("opacity").toFloat(),
            transform = FloatArray(6) { transform.getDouble(it).toFloat() },
            clip = clip?.let { areas ->
                (0 until areas.length()).map { a ->
                    val points = areas.getJSONArray(a)
                    FloatArray(points.length() * 2) { points.getJSONArray(it / 2).getDouble(it % 2).toFloat() }
                }
            },
            emphasis = if (!emphasised) {
                null
            } else {
                JSONObject().put("tints", tints ?: JSONArray()).put("styles", styles ?: JSONObject()).toString()
            },
        )
    }

    fun clips(answer: JSONObject) = answer.getJSONArray("clips").objects().map {
        val source = it.getJSONObject("source")
        ShowClip(
            shape = it.getInt("shape"),
            name = it.getString("name"),
            video = it.getString("kind") == "video",
            embedded = source.getBoolean("embedded"),
            contentType = if (source.isNull("contentType")) null else source.getString("contentType"),
            size = source.optLong("size"),
            trimStart = it.optDouble("trimStart", 0.0),
            trimEnd = it.optDouble("trimEnd", 0.0),
            fadeIn = it.optDouble("fadeIn", 0.0),
            fadeOut = it.optDouble("fadeOut", 0.0),
            volume = it.optDouble("volume", 1.0),
            mute = it.optBoolean("mute"),
            start = when (it.getString("start")) {
                "whenClicked" -> ClipStart.WHEN_CLICKED
                "automatically" -> ClipStart.AUTOMATICALLY
                else -> ClipStart.IN_CLICK_SEQUENCE
            },
            loop = it.optBoolean("loop"),
            acrossSlides = it.optBoolean("acrossSlides"),
            hideWhenStopped = it.optBoolean("hideWhenStopped"),
            fullScreen = it.optBoolean("fullScreen"),
            captions = it.optJSONArray("captions")?.objects().orEmpty().map { track -> track.optString("label") },
        )
    }

    fun customShows(answer: JSONObject): List<CustomShow> =
        answer.getJSONArray("customShows").objects().map { CustomShow(it.getInt("id"), it.getString("name")) }
}

private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
