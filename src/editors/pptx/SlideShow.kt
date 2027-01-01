// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.ControlKind
import dev.kern.slidesbridge.CustomShow
import dev.kern.slidesbridge.FiredAt
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.MacroShape
import dev.kern.slidesbridge.ModelLook
import dev.kern.slidesbridge.ShowFrame
import dev.kern.slidesbridge.ShowMove
import dev.kern.slidesbridge.ShowOp
import dev.kern.slidesbridge.ShowStanding
import dev.kern.slidesbridge.SlideControl
import dev.kern.slidesbridge.SlideLayers
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the show draws: one slide at one moment. */
data class ShowScene(val slide: Int, val content: SlideLayers, val frame: ShowFrame)

/** A painted layer of the show, or one [part] of it that an animation moves on its own. */
data class ShowPictureKey(val slide: Int, val layer: Long, val part: String?)

enum class ShowTool { NONE, PEN, LASER }

/** A pen line drawn over [slide] during the show, in slide points. */
data class ShowStroke(val slide: Int, val points: List<Pair<Float, Float>>)

/**
 * The slide show of one deck. The engine holds where the show stands; this keeps the clock its animations run by and
 * the pictures they are drawn from.
 */
class SlideShow(
    private val scope: CoroutineScope,
    private val deck: () -> SlidesDeck?,
    private val painting: CoroutineDispatcher,
    private val now: () -> Long,
    players: ClipPlayers = SystemClipPlayers,
    private val report: (SlidesException) -> Unit,
) {
    val media = ShowMedia(players, report)

    var standing by mutableStateOf<ShowStanding?>(null)
        private set
    var scene by mutableStateOf<ShowScene?>(null)
        private set

    /** Whether the presenter's view is up, with the audience on another screen. */
    var presenter by mutableStateOf(false)
        private set

    var tool by mutableStateOf(ShowTool.NONE)
        private set

    /** Where the pointer's dot stands, in slide points; null while it does not. */
    var laser by mutableStateOf<Pair<Float, Float>?>(null)
        private set

    val strokes = mutableStateListOf<ShowStroke>()

    /** Set when the show is being left with pen marks on it, until the user says whether to keep them. */
    var askKeepInk by mutableStateOf(false)
        private set

    /** A web link a press asked for, opened only when the user says so. */
    var askUrl by mutableStateOf<String?>(null)

    /** Set when a press asked for something Kern does not run. */
    var refused by mutableStateOf(false)

    /** Asks the user to run the macro a press names, with the shape pressed where it is on the slide. */
    var macroAsked: ((String, MacroShape?) -> Unit)? = null

    /** Whether something else holds the show where it stands, such as a macro: it then does not move on. */
    var held: () -> Boolean = { false }

    /** The text box control being typed into, over the slide. */
    var typing by mutableStateOf<ControlTyping?>(null)
        private set

    /** Keeps what was typed into a control of the deck. */
    var typed: ((ControlTyping) -> Unit)? = null

    /** Whether the deck can be changed, so a text box of it can be typed into. */
    var typable: () -> Boolean = { false }

    /** Whether the shown moment is still moving, so the screen keeps asking for frames. */
    var animating by mutableStateOf(false)
        private set

    /** The transition playing over the arriving slide, if one is. */
    var passing by mutableStateOf<Passing?>(null)
        private set

    /** When the slide moves on by itself, by the clock of [now]; null when only the user moves it. */
    var advanceAt by mutableStateOf<Long?>(null)
        private set

    val running: Boolean get() = standing != null

    /** The show is over and its black last screen stands. */
    val ended: Boolean get() = standing?.let { it.slide == null } == true

    /** The objects of [shown] as a screen reader hears them, read away from the screen's thread. */
    internal suspend fun spoken(shown: ShowScene): List<SpokenObject> {
        val open = deck() ?: return emptyList()
        return try {
            withContext(painting) { open.spokenObjects(shown.slide, shown.content) }
        } catch (e: SlidesException) {
            report(e)
            emptyList()
        }
    }

    val pictures = mutableStateMapOf<ShowPictureKey, LayerPicture>()

    /** The frames of the shown slide's animated models, by layer, which stand in for their pictures. */
    val modelFrames = mutableStateMapOf<Long, LayerPicture>()

    /** The models of the shown slide that carry an animation, each with its length in milliseconds. */
    private var models = emptyList<Pair<LayerInfo, Double>>()
    private var framing = false

    /** Pixels to the slide point on the screen the show is drawn on. */
    private var scale = 0f
    private var painter: SlidePainter? = null
    private var paintedDeck: SlidesDeck? = null
    private var nextJob = FIRST_JOB
    private var morphing = false

    private val lock = Mutex()
    private var arrivedAt = 0L
    private var stepAt = 0L
    private var settled = false
    private val firedAt = HashMap<Int, Pair<Int, Long>>()

    /** The custom shows the deck holds, for the choice of what to play. */
    fun customShows(slide: Int): List<CustomShow> = try {
        deck()?.customShows(slide).orEmpty()
    } catch (e: SlidesException) {
        report(e)
        emptyList()
    }

    /** Whether the time spent on each slide is being kept. */
    var rehearsing = false
        private set

    /** Milliseconds spent on each slide of a rehearsal, in the order first shown. */
    private val rehearsed = LinkedHashMap<Int, Double>()

    var askKeepTimings by mutableStateOf(false)
        private set

    private fun clock(slide: Int?) {
        if (rehearsing && slide != null) rehearsed[slide] = (rehearsed[slide] ?: 0.0) + (now() - arrivedAt).coerceAtLeast(0L)
        arrivedAt = now()
    }

    /** Ends a rehearsal, handing its times to [keep] when the user wants them on the slides, then leaves the show. */
    fun answerKeepTimings(keep: ((List<Pair<Int, Double>>) -> Unit)?) {
        keep?.invoke(rehearsed.map { it.key to it.value })
        rehearsed.clear()
        rehearsing = false
        askKeepTimings = false
        stop()
    }

    fun start(from: Int?, custom: Int? = null, presenter: Boolean = false, rehearse: Boolean = false) {
        this.presenter = presenter
        rehearsing = rehearse
        rehearsed.clear()
        tool = ShowTool.NONE
        strokes.clear()
        send(ShowOp.Start(from, custom, presenter))
    }

    /** Picks up [next], or puts it down when it is the one in hand. */
    fun choose(next: ShowTool) {
        endTyping()
        tool = if (tool == next) ShowTool.NONE else next
        laser = null
    }

    /** The finger is at [x], [y] with the pen or the pointer; [start] on the touch that begins a line. */
    fun mark(x: Float, y: Float, start: Boolean) {
        val slide = standing?.slide ?: return
        when (tool) {
            ShowTool.LASER -> laser = x to y
            ShowTool.PEN -> if (start || strokes.lastOrNull()?.slide != slide) {
                strokes.add(ShowStroke(slide, listOf(x to y)))
            } else {
                strokes[strokes.lastIndex] = ShowStroke(slide, strokes.last().points + (x to y))
            }
            ShowTool.NONE -> Unit
        }
    }

    fun lift() {
        laser = null
    }

    /** Leaves the show, handing the pen marks to [keep] when the user wants them as ink. */
    fun answerKeepInk(keep: ((List<ShowStroke>) -> Unit)?) {
        keep?.invoke(strokes.toList())
        strokes.clear()
        askKeepInk = false
        send(ShowOp.Stop)
    }

    fun next() {
        if (ended && (strokes.isNotEmpty() || rehearsing)) stop() else send(ShowOp.Next)
    }

    fun previous() = send(ShowOp.Previous)

    fun goTo(slide: Int) = send(ShowOp.GoTo(slide))

    fun blank(white: Boolean) = send(ShowOp.Blank(white))

    fun stop() {
        endTyping()
        if (rehearsing) {
            clock(standing?.slide)
            askKeepTimings = true
            return
        }
        if (strokes.isEmpty()) send(ShowOp.Stop) else askKeepInk = true
    }

    /** Ends typing into a control, keeping what was typed. */
    fun endTyping() {
        val ended = typing ?: return
        typing = null
        typed?.invoke(ended)
    }

    /** The control a press on [layer] reaches, where it shows at this moment. */
    private fun controlOn(layer: LayerInfo): SlideControl? {
        val shown = scene ?: return null
        if (layer.origin != LayerOrigin.SLIDE || layer.kind != CONTROL_KIND) return null
        if (ended || standing?.blank != null) return null
        val pieces = shown.frame.layers[layer.id]
        if (pieces != null && pieces.none { it.visible && it.opacity > 0f }) return null
        return shown.content.controls.firstOrNull { it.shape == layer.shape }
    }

    /**
     * A press at [x], [y] in slide points: a text box control is typed into; else the engine follows a link or starts
     * a trigger there, or moves on.
     */
    fun press(x: Float, y: Float) {
        val layer = scene?.content?.layers?.lastOrNull { it.origin != LayerOrigin.BACKGROUND && it.holds(x, y) }
        val wasTyping = typing != null
        endTyping()
        val control = layer?.let(::controlOn)
        val slide = scene?.slide
        if (control?.kind == ControlKind.TEXT_BOX && slide != null && typable()) {
            if (!held()) typing = ControlTyping(slide, control)
            return
        }
        // A press beside the box being typed into only closes it, unless it is on a button or a label.
        if (wasTyping && control == null) return
        if (ended && (strokes.isNotEmpty() || rehearsing)) return stop()
        send(
            when {
                ended -> ShowOp.Next
                layer == null -> ShowOp.ClickThrough
                else -> ShowOp.Click(layer.origin, layer.shape, x, y)
            },
        )
    }

    /** Takes the show to where a running macro has moved it. */
    fun follow(next: ShowStanding) {
        scope.launch {
            lock.withLock {
                val open = deck() ?: return@withLock
                if (standing == null) return@withLock
                try {
                    apply(open, ShowOp.ClickThrough, next)
                } catch (e: SlidesException) {
                    report(e)
                }
            }
        }
    }

    /** Reads and paints the shown slide again where it is among [changed], after a change made while the show runs. */
    fun redraw(changed: Set<Int>) {
        scope.launch {
            lock.withLock {
                val open = deck() ?: return@withLock
                val at = standing ?: return@withLock
                val shown = scene ?: return@withLock
                if (shown.slide !in changed || at.slide != shown.slide) return@withLock
                try {
                    val content = withContext(painting) { open.slide(shown.slide) }
                    val frame = read(open, at, stepAt, now())
                    paint(open, shown.slide, content, frame)
                    scene = ShowScene(shown.slide, content, frame)
                } catch (e: SlidesException) {
                    report(e)
                }
            }
        }
    }

    private fun send(op: ShowOp) {
        endTyping()
        if (op !is ShowOp.Stop && op !is ShowOp.Start && held()) return
        scope.launch {
            lock.withLock {
                val open = deck() ?: return@withLock
                if (op !is ShowOp.Start && standing == null) return@withLock
                try {
                    apply(open, op, open.show(op))
                } catch (e: SlidesException) {
                    report(e)
                }
            }
        }
    }

    private suspend fun apply(open: SlidesDeck, op: ShowOp, next: ShowStanding) {
        when (val move = next.move) {
            ShowMove.Exit -> return close()
            ShowMove.Stay -> if (standing != null) return
            is ShowMove.Url -> askUrl = move.url
            is ShowMove.Refused -> refuse(move, op, next.slide)
            is ShowMove.Media -> media.press(open, move.shape)
            else -> Unit
        }
        val slide = next.slide
        if (slide == null) {
            clock(standing?.slide)
            media.stop()
            standing = next
            animating = false
            advanceAt = null
            return
        }
        val before = standing
        val arrived = next.move is ShowMove.Slide || scene?.slide != slide
        if (arrived) clock(before?.slide)
        val content = if (arrived) withContext(painting) { open.slide(slide) } else scene?.content ?: return
        val animated = if (arrived) {
            try {
                withContext(painting) { animatedModels(open, slide, content) }
            } catch (e: SlidesException) {
                report(e)
                emptyList()
            }
        } else {
            models
        }
        if (next.move == ShowMove.Step || arrived) firedAt.clear()
        // Going back shows the slide or the step as it ended, without playing it again.
        settled = when {
            arrived -> (next.move as? ShowMove.Slide)?.forward == false
            next.move == ShowMove.Step -> op == ShowOp.Previous
            next.move == ShowMove.Fired -> settled
            before?.blank != null -> true
            else -> settled
        }
        val time = now()
        val restarted = arrived || next.move == ShowMove.Step
        val first = read(open, next, if (restarted) time else stepAt, time)
        paint(open, slide, content, first)
        val across = if (arrived) passage(open, before, scene, next) else null
        val shown = now()
        passing = across?.copy(startedAt = shown)
        // The arriving slide's own clock starts when its transition is over.
        val begins = shown + (across?.duration?.toLong() ?: 0L)
        if (arrived) arrivedAt = begins
        if (restarted) stepAt = begins
        for (fired in next.fired) {
            if (firedAt[fired.sequence]?.first != fired.clicks) firedAt[fired.sequence] = fired.clicks to shown
        }
        standing = next
        // Layer ids repeat from slide to slide, so the frames go as their slide does.
        if (arrived) {
            modelFrames.clear()
            models = animated
        }
        scene = ShowScene(slide, content, first)
        media.stand(open, slide, next.step)
        animating = passing != null || moving(next, shown) || models.isNotEmpty()
        advanceAt = next.advanceAfter?.takeUnless { rehearsing }?.let { after ->
            maxOf(arrivedAt + after.toLong(), if (settled) 0L else stepAt + (next.duration?.toLong() ?: 0L))
        }
        pictures.keys.filter { it.slide != slide }.forEach(pictures::remove)
    }

    /** A macro is offered to the user; anything else Kern does not run is said. */
    private fun refuse(move: ShowMove.Refused, op: ShowOp, slide: Int?) {
        val ask = macroAsked
        if (move.macro == null || ask == null) {
            refused = true
            return
        }
        val click = (op as? ShowOp.Click)?.takeIf { it.origin == LayerOrigin.SLIDE }
        ask(move.macro, if (click != null && slide != null) MacroShape(slide, click.shape) else null)
    }

    /** The transition into the slide the show has just stepped forward to, with its pictures; null when none plays. */
    private suspend fun passage(open: SlidesDeck, before: ShowStanding?, left: ShowScene?, next: ShowStanding): Passing? {
        val move = next.move as? ShowMove.Slide ?: return null
        val transition = next.transition?.takeIf { it.plays && move.forward } ?: return null
        val from = left?.slide ?: return null
        val to = next.slide ?: return null
        val size = open.opened
        val width = (size.width * scale).roundToInt()
        if (width <= 0) return null
        val ratio = size.height / size.width
        val paint = painterFor(open)
        return try {
            val first = nextJob++
            val second = nextJob++
            withContext(painting) {
                val leaving = paint.still(from, before?.step, width, ratio, first)
                if (transition.morph) {
                    Passing(leaving, null, transition.duration, from to to, 0L)
                } else {
                    val arriving = paint.still(to, 0, width, ratio, second)
                    Passing(leaving, arriving, transition.duration, null, 0L, open.transitionFrame(to, 0.0))
                }
            }
        } catch (e: SlidesException) {
            report(e)
            null
        }
    }

    /** The next moment of the transition; the slide shows itself once it is over. */
    private fun pass(open: SlidesDeck, across: Passing) {
        val ms = (now() - across.startedAt).toDouble().coerceAtLeast(0.0)
        if (ms >= across.duration) {
            passing = null
            return
        }
        val morphs = across.morphs
        if (morphs == null) {
            passing = across.copy(frame = open.transitionFrame(scene?.slide ?: return, ms))
            return
        }
        // A Morph is painted whole for each moment, one at a time.
        if (morphing) return
        morphing = true
        val size = open.opened
        val width = (size.width * scale).roundToInt()
        scope.launch {
            try {
                lock.withLock {
                    val job = nextJob++
                    val picture = withContext(painting) {
                        painterFor(open).morph(morphs.first, morphs.second, ms, width, size.height / size.width, job)
                    }
                    passing = passing?.takeIf { it.morphs == morphs }?.copy(morph = picture)
                }
            } catch (e: SlidesException) {
                report(e)
            } finally {
                morphing = false
            }
        }
    }

    private fun painterFor(open: SlidesDeck): SlidePainter {
        if (paintedDeck !== open) {
            painter = SlidePainter(open)
            paintedDeck = open
        }
        return painter!!
    }

    /** The frame of [standing] at [time], where the step began at [began]. */
    private fun read(open: SlidesDeck, standing: ShowStanding, began: Long, time: Long): ShowFrame = open.frame(
        slide = standing.slide!!,
        step = standing.step,
        ms = if (settled) null else (time - began).toDouble().coerceAtLeast(0.0),
        fired = standing.fired.map {
            val since = firedAt[it.sequence]?.takeIf { kept -> kept.first == it.clicks }?.second ?: time
            FiredAt(it.sequence, it.clicks, (time - since).toDouble())
        },
    )

    private fun moving(standing: ShowStanding, time: Long): Boolean {
        val step = !settled && (standing.duration == null || time - stepAt < standing.duration)
        return step || standing.fired.any {
            val since = firedAt[it.sequence]?.second ?: time
            it.duration == null || time - since < it.duration
        }
    }

    /** The next moment of the running animations. */
    fun tick() {
        if (lock.isLocked) return
        val open = deck() ?: return
        val at = standing ?: return
        val shown = scene ?: return
        try {
            val time = now()
            passing?.let {
                pass(open, it)
                return
            }
            val frame = read(open, at, stepAt, time)
            scene = shown.copy(frame = frame)
            animating = moving(at, time) || models.isNotEmpty()
            if (at.blank == null) play(open, shown.slide, time)
            if (wanted(shown.slide, shown.content, frame).isNotEmpty()) {
                scope.launch { lock.withLock { paint(open, shown.slide, shown.content, frame) } }
            }
        } catch (e: SlidesException) {
            animating = false
            report(e)
        }
    }

    private fun animatedModels(open: SlidesDeck, slide: Int, content: SlideLayers): List<Pair<LayerInfo, Double>> =
        content.layers.filter { it.kind == MODEL_KIND && it.origin == LayerOrigin.SLIDE }.mapNotNull { layer ->
            open.modelInfo(slide, layer.shape).animations.firstOrNull()?.ms?.takeIf { it > 0 }?.let { layer to it }
        }

    /**
     * Paints where each animated model is at [time]: its first animation, over and over from when the slide arrived.
     * One round of frames is painted at a time, so a slow model drops frames instead of falling behind.
     */
    private fun play(open: SlidesDeck, slide: Int, time: Long) {
        if (framing || models.isEmpty()) return
        framing = true
        val round = models
        val since = (time - arrivedAt).coerceAtLeast(0L).toDouble()
        val paint = painterFor(open)
        scope.launch {
            try {
                for ((layer, length) in round) {
                    val look = ModelLook(animation = 0, ms = since % length)
                    val job = nextJob++
                    val frame = withContext(painting) { paint.model(slide, layer, look, job) }
                    if (round !== models) return@launch
                    modelFrames[layer.id] = frame
                }
            } catch (e: SlidesException) {
                models = emptyList()
                report(e)
            } finally {
                framing = false
            }
        }
    }

    /** The screen of the show says how large it draws a slide point. */
    fun resize(pixelsPerPoint: Float) {
        if (pixelsPerPoint == scale) return
        scale = pixelsPerPoint
        scope.launch {
            lock.withLock {
                val open = deck() ?: return@withLock
                val shown = scene ?: return@withLock
                pictures.clear()
                paint(open, shown.slide, shown.content, shown.frame)
            }
        }
    }

    private class Wanted(val key: ShowPictureKey, val layer: LayerInfo, val box: Box, val scale: Double, val emphasis: String?)

    private fun wanted(slide: Int, content: SlideLayers, frame: ShowFrame): List<Wanted> {
        if (scale <= 0f) return emptyList()
        val wanted = LinkedHashMap<ShowPictureKey, Wanted>()
        for (layer in listOfNotNull(content.background) + content.layers) {
            val parts = frame.layers[layer.id]?.map { Triple(it.part, it.bounds, it.emphasis) }
                ?: listOf(Triple(null, layer.bounds, null))
            for ((part, bounds, emphasis) in parts) {
                val box = if (part == null) layer.bounds else bounds
                val key = ShowPictureKey(slide, layer.id, part)
                val at = paintingScale(scale.toDouble(), box)
                val have = pictures[key]
                if (have == null || have.revision != layer.revision || have.scale != at || have.emphasis != emphasis) {
                    wanted[key] = Wanted(key, layer, box, at, emphasis)
                }
            }
        }
        return wanted.values.toList()
    }

    private suspend fun paint(open: SlidesDeck, slide: Int, content: SlideLayers, frame: ShowFrame) {
        val paint = painterFor(open)
        for (want in wanted(slide, content, frame)) {
            val job = nextJob++
            try {
                pictures[want.key] = withContext(painting) {
                    val part = want.key.part
                    if (part == null && want.emphasis == null) {
                        paint.layer(slide, want.layer, want.scale, null, job).first
                    } else {
                        paint.piece(slide, want.layer, part, want.scale, want.box, job, want.emphasis)
                    }
                }
            } catch (e: SlidesException) {
                report(e)
            }
        }
    }

    /** Lets go of every player, before the deck they read is closed. */
    fun release() = media.stop()

    private fun close() {
        typing = null
        media.stop()
        standing = null
        scene = null
        askUrl = null
        refused = false
        askKeepInk = false
        askKeepTimings = false
        rehearsing = false
        rehearsed.clear()
        laser = null
        strokes.clear()
        animating = false
        advanceAt = null
        passing = null
        firedAt.clear()
        pictures.clear()
        models = emptyList()
        modelFrames.clear()
    }

    private companion object {
        /** Apart from the editor's job numbers, so neither cancels the other's painting. */
        const val FIRST_JOB = 1L shl 40
    }
}
