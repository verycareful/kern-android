// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import org.json.JSONArray
import org.json.JSONObject

/** How a slide arrives. [kind] is the engine's name, `none` for no transition; times are milliseconds. */
data class SlideTransition(val kind: String, val duration: Double, val onClick: Boolean = true, val after: Double? = null) {
    val plays: Boolean get() = kind != "none" && duration > 0
    val morph: Boolean get() = kind == "morph"
}

/** One polygon of a transition: each point is its place in the picture and on the slide, both as fractions. */
data class TransitionPiece(val arriving: Boolean, val vertices: List<FloatArray>, val opacity: Float, val shade: Float)

/** One moment of a transition: the pieces in painting order over black, and a white veil over them. */
data class TransitionFrame(val pieces: List<TransitionPiece>, val flash: Float)

/** One animation of a slide; its place in the list is its number for [TimingOp]. */
data class SlideEffect(
    val shape: Int,
    /** `entrance`, `emphasis`, `exit`, `path` or `media`. */
    val kind: String,
    val effect: String?,
    val onClick: Boolean,
    /** `onClick`, `withPrevious` or `afterPrevious`. */
    val start: String,
    val duration: Double?,
    val delay: Double?,
    /** Started by a press on another shape, outside the click order. */
    val triggered: Boolean,
)

/** A change to a slide's animations and transition. */
sealed interface TimingOp {
    data class Add(
        val shape: Int,
        val kind: String,
        val effect: String,
        val start: String = "onClick",
        /** One effect for each paragraph of the shape's text. */
        val byParagraph: Boolean = false,
    ) : TimingOp

    /** Runs the effect on a tap of the shape [trigger], or with the slide's other effects where null. */
    data class Trigger(val effect: Int, val trigger: Int?) : TimingOp

    data class Remove(val effect: Int) : TimingOp

    data class Reorder(val effect: Int, val to: Int) : TimingOp

    data class Start(val effect: Int, val start: String) : TimingOp

    data class Duration(val effect: Int, val ms: Double) : TimingOp

    data class Delay(val effect: Int, val ms: Double) : TimingOp

    data class Path(val effect: Int, val path: String) : TimingOp

    data class Transition(val kind: String? = null, val duration: Double? = null) : TimingOp

    data object ApplyToAll : TimingOp
}

/** Timing requests and answers as JSON. */
internal object TimingWire {

    private fun tagged(type: String) = JSONObject().put("type", type)

    fun op(op: TimingOp): JSONObject = when (op) {
        is TimingOp.Add -> tagged("addEffect").put("shape", op.shape).put("class", op.kind).put("effect", op.effect).put("start", op.start)
            .also { if (op.byParagraph) it.put("byParagraph", true) }
        is TimingOp.Trigger -> tagged("setTrigger").put("effect", op.effect).put("trigger", op.trigger ?: JSONObject.NULL)
        is TimingOp.Remove -> tagged("removeEffect").put("effect", op.effect)
        is TimingOp.Reorder -> tagged("reorderEffect").put("effect", op.effect).put("to", op.to)
        is TimingOp.Start -> tagged("setStart").put("effect", op.effect).put("start", op.start)
        is TimingOp.Duration -> tagged("setDuration").put("effect", op.effect).put("ms", op.ms)
        is TimingOp.Delay -> tagged("setDelay").put("effect", op.effect).put("ms", op.ms)
        is TimingOp.Path -> tagged("setPath").put("effect", op.effect).put("path", op.path)
        is TimingOp.Transition -> {
            val change = JSONObject()
            op.kind?.let { change.put("kind", it) }
            op.duration?.let { change.put("duration", it) }
            tagged("setTransition").put("change", change)
        }
        TimingOp.ApplyToAll -> tagged("applyToAll")
    }

    fun transition(value: JSONObject) = SlideTransition(
        kind = value.getString("kind"),
        duration = value.getDouble("duration"),
        onClick = value.optBoolean("onClick", true),
        after = if (value.isNull("after")) null else value.getDouble("after"),
    )

    fun frame(value: JSONObject) = TransitionFrame(
        pieces = value.getJSONArray("pieces").objects().map { piece ->
            val vertices = piece.getJSONArray("vertices")
            TransitionPiece(
                arriving = piece.getString("side") == "to",
                vertices = (0 until vertices.length()).map { i ->
                    val vertex = vertices.getJSONArray(i)
                    FloatArray(4) { vertex.getDouble(it).toFloat() }
                },
                opacity = piece.getDouble("opacity").toFloat(),
                shade = piece.getDouble("shade").toFloat(),
            )
        },
        flash = value.getDouble("flash").toFloat(),
    )

    fun effects(answer: JSONObject) = answer.getJSONArray("effects").objects().map {
        SlideEffect(
            shape = it.getInt("shape"),
            kind = it.getString("class"),
            effect = if (it.isNull("effect")) null else it.getString("effect"),
            onClick = it.getString("start") == "onClick",
            start = it.getString("start"),
            duration = if (it.isNull("duration")) null else it.getDouble("duration"),
            delay = if (it.isNull("delay")) null else it.getDouble("delay"),
            triggered = !it.isNull("trigger"),
        )
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
}
