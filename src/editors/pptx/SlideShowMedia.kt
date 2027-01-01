// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.slidesbridge.ClipStart
import dev.kern.slidesbridge.ShowClip
import dev.kern.slidesbridge.SlideEffect
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import java.io.IOException
import java.nio.ByteBuffer

/** One clip being played. */
interface ClipPlayer {
    /** Plays a paused clip and pauses a playing one. */
    fun toggle()

    /** Milliseconds into the clip's file. */
    val position: Long

    /** Where a video's frames go; null while nothing shows them. */
    fun show(surface: Surface?)

    fun release()
}

/** Makes a player that reads [source] and starts when it is ready, without holding the caller. */
fun interface ClipPlayers {
    fun play(clip: ShowClip, source: MediaDataSource, onStopped: () -> Unit, onUnplayable: () -> Unit): ClipPlayer
}

private const val TICK_MS = 100L
private const val MOST_CAPTION_BYTES = 2 shl 20

/** A clip played by the system, trimmed, faded and looped as the slide says. */
private class SystemClipPlayer(
    private val clip: ShowClip,
    source: MediaDataSource,
    private val onStopped: () -> Unit,
    onUnplayable: () -> Unit,
) : ClipPlayer {
    private val player = MediaPlayer()
    private val handler = Handler(Looper.getMainLooper())
    private var ready = false
    private var wanted = true
    private var released = false

    private val watch = object : Runnable {
        override fun run() {
            if (released || !ready || !player.isPlaying) return
            val end = player.duration - clip.trimEnd.toInt()
            val at = player.currentPosition
            val fadeIn = if (clip.fadeIn > 0) ((at - clip.trimStart) / clip.fadeIn).coerceIn(0.0, 1.0) else 1.0
            val fadeOut = if (clip.fadeOut > 0) ((end - at) / clip.fadeOut).coerceIn(0.0, 1.0) else 1.0
            val volume = if (clip.mute) 0f else (clip.volume * minOf(fadeIn, fadeOut)).toFloat()
            player.setVolume(volume, volume)
            if (clip.trimEnd > 0 && at >= end) finished() else handler.postDelayed(this, TICK_MS)
        }
    }

    init {
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        player.setOnPreparedListener {
            ready = true
            if (clip.trimStart > 0) player.seekTo(clip.trimStart.toInt())
            if (wanted) resume()
        }
        player.setOnCompletionListener { finished() }
        player.setOnErrorListener { _, _, _ ->
            onUnplayable()
            true
        }
        try {
            player.setDataSource(source)
            player.prepareAsync()
        } catch (e: IOException) {
            onUnplayable()
        } catch (e: IllegalArgumentException) {
            onUnplayable()
        }
    }

    private fun resume() {
        val volume = if (clip.mute || clip.fadeIn > 0) 0f else clip.volume.toFloat()
        player.setVolume(volume, volume)
        player.start()
        handler.removeCallbacks(watch)
        handler.post(watch)
    }

    private fun finished() {
        if (released) return
        if (clip.loop) {
            player.seekTo(clip.trimStart.toInt())
            resume()
        } else {
            player.pause()
            player.seekTo(clip.trimStart.toInt())
            wanted = false
            onStopped()
        }
    }

    override fun toggle() {
        wanted = !(ready && player.isPlaying || !ready && wanted)
        if (!ready) return
        if (wanted) resume() else player.pause()
    }

    override val position: Long get() = if (ready && !released) player.currentPosition.toLong() else 0L

    override fun show(surface: Surface?) {
        if (!released) player.setSurface(surface)
    }

    override fun release() {
        released = true
        handler.removeCallbacks(watch)
        player.release()
    }
}

val SystemClipPlayers = ClipPlayers { clip, source, onStopped, onUnplayable -> SystemClipPlayer(clip, source, onStopped, onUnplayable) }

/** A clip's bytes read from the deck as the player asks for them; nothing is written to disk. */
internal class DeckMediaSource(private val deck: SlidesDeck, private val slide: Int, private val clip: ShowClip) : MediaDataSource() {
    private var closed = false

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed || position >= clip.size) return -1
        val length = minOf(size.toLong(), clip.size - position).toInt()
        if (length <= 0) return 0
        val into = ByteBuffer.allocateDirect(length)
        val read = try {
            deck.mediaBytes(slide, clip.shape, position, length, into)
        } catch (e: SlidesException) {
            throw IOException(e)
        }
        if (read <= 0) return -1
        into.position(0).limit(read)
        into.get(buffer, offset, read)
        return read
    }

    override fun getSize(): Long = clip.size

    @Synchronized
    override fun close() {
        closed = true
    }
}

/** A clip with a player: where it stands and whether its picture is up. */
class PlayingClip(val slide: Int, val clip: ShowClip, val player: ClipPlayer, val tracks: List<List<Cue>> = emptyList()) {
    var stopped by mutableStateOf(false)
}

/** Why a clip did not play. */
data class MediaNotice(val name: String, val type: String?)

/** The sounds and videos of the running show. */
class ShowMedia(private val players: ClipPlayers, private val report: (SlidesException) -> Unit) {
    val playing = mutableStateMapOf<Int, PlayingClip>()

    /** Set when a clip cannot be played, to be said by name. */
    var notice by mutableStateOf<MediaNotice?>(null)

    private var slide: Int? = null
    private var clips = emptyList<ShowClip>()

    /** The click each clip of the slide starts on; 0 for on arrival. */
    private var due = emptyMap<Int, Int>()
    private var startedTo = -1

    /** The show stands at [step] of [at]: what has come due starts, and what belonged to another slide stops. */
    fun stand(deck: SlidesDeck, at: Int, step: Int) {
        try {
            if (at != slide) {
                slide = at
                startedTo = -1
                playing.filterValues { !it.clip.acrossSlides }.keys.toList().forEach(::drop)
                clips = deck.clips(at)
                due = dueSteps(clips, if (clips.isEmpty()) emptyList() else deck.effects(at))
            }
        } catch (e: SlidesException) {
            report(e)
            clips = emptyList()
            due = emptyMap()
        }
        if (step > startedTo) {
            for (clip in clips) {
                val on = due[clip.shape] ?: continue
                if (on in (startedTo + 1)..step) play(deck, clip)
            }
        }
        startedTo = step
    }

    /** A press on [shape]'s play button: starts it, or pauses and resumes it. */
    fun press(deck: SlidesDeck, shape: Int) {
        val have = playing[shape]
        if (have != null) {
            have.stopped = false
            have.player.toggle()
            return
        }
        clips.firstOrNull { it.shape == shape }?.let { play(deck, it) }
    }

    private fun play(deck: SlidesDeck, clip: ShowClip) {
        val at = slide ?: return
        if (clip.shape in playing) return
        if (!clip.embedded) {
            notice = MediaNotice(clip.name, null)
            return
        }
        var holder: PlayingClip? = null
        val player = players.play(
            clip,
            DeckMediaSource(deck, at, clip),
            onStopped = { holder?.stopped = true },
            onUnplayable = { notice = MediaNotice(clip.name, clip.contentType) },
        )
        holder = PlayingClip(at, clip, player, tracks(deck, at, clip))
        playing[clip.shape] = holder
    }

    /** Which of a clip's caption tracks shows; -1 for none. */
    var track by mutableIntStateOf(0)
        private set

    /** The clip on screen that has captions, if one plays. */
    val captioned: PlayingClip? get() = playing.values.firstOrNull { it.tracks.isNotEmpty() && !it.stopped }

    /** The next of [count] tracks, then none, then the first again. */
    fun nextTrack(count: Int) {
        track = if (track + 1 >= count) -1 else track + 1
    }

    private fun tracks(deck: SlidesDeck, at: Int, clip: ShowClip): List<List<Cue>> = try {
        List(clip.captions.size) { index ->
            val into = ByteBuffer.allocateDirect(MOST_CAPTION_BYTES)
            val bytes = ByteArray(deck.caption(at, clip.shape, index, into))
            into.position(0)
            into.get(bytes)
            parseWebVtt(bytes.decodeToString())
        }
    } catch (e: SlidesException) {
        report(e)
        emptyList()
    }

    private fun drop(shape: Int) {
        playing.remove(shape)?.player?.release()
    }

    fun stop() {
        playing.keys.toList().forEach(::drop)
        slide = null
        clips = emptyList()
        notice = null
    }
}

/**
 * The click on which each clip starts: its place among the slide's click effects when it is one of them, else on
 * arrival when it starts automatically. A clip that waits for its own press is not listed.
 */
internal fun dueSteps(clips: List<ShowClip>, effects: List<SlideEffect>): Map<Int, Int> {
    val due = HashMap<Int, Int>()
    var step = 0
    for (effect in effects) {
        if (effect.triggered) continue
        if (effect.onClick) step++
        if (effect.kind == "media") due.putIfAbsent(effect.shape, step)
    }
    for (clip in clips) {
        when (clip.start) {
            ClipStart.AUTOMATICALLY -> due.putIfAbsent(clip.shape, 0)
            ClipStart.WHEN_CLICKED -> due.remove(clip.shape)
            ClipStart.IN_CLICK_SEQUENCE -> Unit
        }
    }
    return due
}
