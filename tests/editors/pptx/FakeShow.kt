// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.Backend
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.CustomShow
import dev.kern.slidesbridge.FiredAt
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.MediaEffect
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
        part: String,
        scale: Double,
        area: Box,
        job: Long,
        buffer: ByteBuffer,
    ): Picture {
        paintedParts += part
        return Picture(1, 1, 0, 0, Backend(gpu = false))
    }

    override fun customShows(slide: Int): List<CustomShow> = shows

    var slideClips = emptyList<ShowClip>()
    var effects = emptyList<MediaEffect>()

    override fun clips(slide: Int): List<ShowClip> = slideClips

    override fun mediaEffects(slide: Int): List<MediaEffect> = effects

    override fun mediaBytes(slide: Int, shape: Int, from: Long, length: Int, into: ByteBuffer): Int {
        repeat(length) { into.put(it, (from + it).toByte()) }
        return length
    }
}
