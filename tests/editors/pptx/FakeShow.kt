// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.Backend
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.CustomShow
import dev.kern.slidesbridge.FiredAt
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.SlideEffect
import dev.kern.slidesbridge.SlideTransition
import dev.kern.slidesbridge.TransitionFrame
import dev.kern.slidesbridge.ShowClip
import dev.kern.slidesbridge.Picture
import dev.kern.slidesbridge.ShowDeck
import dev.kern.slidesbridge.ShowFrame
import dev.kern.slidesbridge.ShowMove
import dev.kern.slidesbridge.ShowOp
import dev.kern.slidesbridge.ShowStanding
import java.nio.ByteBuffer

internal fun standing(
    move: ShowMove,
    slide: Int?,
    step: Int = 0,
    duration: Double? = 0.0,
    advanceAfter: Double? = null,
    blank: Boolean? = null,
    following: Int? = null,
) = ShowStanding(move, slide, step, 1, duration, emptyList(), following, advanceAfter, blank)

/** A show that answers what a test queued, and remembers what it was asked. */
internal class FakeShow : ShowDeck {
    val asked = mutableListOf<ShowOp>()
    val answers = ArrayDeque<ShowStanding>()

    /** The `ms` of each frame asked for; null for a settled one. */
    val framedAt = mutableListOf<Double?>()
    var pieces = ShowFrame(emptyMap())
    val paintedParts = mutableListOf<String>()
    val paintedEmphasis = mutableListOf<String>()
    var shows = emptyList<CustomShow>()

    override fun show(op: ShowOp): ShowStanding {
        asked += op
        if (op == ShowOp.Stop) return standing(ShowMove.Exit, null)
        return answers.removeFirstOrNull() ?: standing(ShowMove.Stay, (op as? ShowOp.Start)?.from ?: 1)
    }

    override fun frame(slide: Int, step: Int?, ms: Double?, fired: List<FiredAt>): ShowFrame {
        framedAt += ms
        return pieces
    }

    override fun renderPiece(
        slide: Int,
        layer: LayerInfo,
        part: String?,
        scale: Double,
        area: Box,
        job: Long,
        buffer: ByteBuffer,
        emphasis: String?,
    ): Picture {
        part?.let { paintedParts += it }
        emphasis?.let { paintedEmphasis += it }
        return Picture(1, 1, 0, 0, Backend(gpu = false))
    }

    var tracks = emptyList<String>()

    override fun caption(slide: Int, shape: Int, index: Int, into: ByteBuffer): Int {
        val bytes = tracks[index].toByteArray()
        into.put(bytes)
        return bytes.size
    }

    override fun customShows(slide: Int): List<CustomShow> = shows

    var slideClips = emptyList<ShowClip>()
    var listed = emptyList<SlideEffect>()
    var arrives = SlideTransition("none", 0.0)
    val stills = mutableListOf<Pair<Int, Int?>>()

    override fun clips(slide: Int): List<ShowClip> = slideClips

    override fun effects(slide: Int): List<SlideEffect> = listed

    override fun transition(slide: Int): SlideTransition = arrives

    override fun transitionFrame(slide: Int, ms: Double) = TransitionFrame(emptyList(), 0f)

    override fun still(slide: Int, step: Int?, width: Int, job: Long, buffer: ByteBuffer): Picture {
        stills += slide to step
        return Picture(1, 1, 0, 0, Backend(gpu = false))
    }

    override fun morphPicture(from: Int, to: Int, ms: Double, width: Int, job: Long, buffer: ByteBuffer) =
        Picture(1, 1, 0, 0, Backend(gpu = false))

    override fun mediaBytes(slide: Int, shape: Int, from: Long, length: Int, into: ByteBuffer): Int {
        repeat(length) { into.put(it, (from + it).toByte()) }
        return length
    }
}
