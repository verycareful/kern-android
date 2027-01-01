// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiText
import dev.kern.slidesbridge.Changes
import dev.kern.slidesbridge.DeckMacros
import dev.kern.slidesbridge.FailureKind
import dev.kern.slidesbridge.MacroAnswer
import dev.kern.slidesbridge.MacroEvent
import dev.kern.slidesbridge.MacroFailure
import dev.kern.slidesbridge.MacroRun
import dev.kern.slidesbridge.MacroScreen
import dev.kern.slidesbridge.MacroShape
import dev.kern.slidesbridge.ShowStanding
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A macro waiting for the user to say whether the deck's macros may run. */
data class PendingMacro(val name: String, val shape: MacroShape?)

/** A box a running macro waits on; [answer] with null leaves it unanswered, which stops the macro. */
class MacroBox(val event: MacroEvent, val answer: (MacroAnswer?) -> Unit)

/** What running a macro needs of the editor. All calls are on the main thread but [keepBeforeRun]. */
interface MacroHost {
    val openDeck: SlidesDeck?
    val shownSlide: Int?

    /** Ends typing, so that the keyboard does not write into what the macro changes, and keeps the deck open. */
    fun runStarting()

    /** Writes the unsaved changes to their recovery copy before the macro changes the deck, on the runner's thread. */
    fun keepBeforeRun()

    fun changed(changes: Changes)

    fun showMoved(standing: ShowStanding)

    /** The run has ended and no longer reads the deck. */
    fun runEnded()
}

/**
 * The macros of one open deck. Nothing runs unless the user picks a macro and agrees, with the code and what to look
 * at in it on screen; that answer holds until the deck is closed and is never written down.
 */
class SlideMacros(
    private val scope: CoroutineScope,
    private val runner: CoroutineDispatcher,
    private val host: MacroHost,
) {
    /** The deck's macros; null until they are read. */
    var found by mutableStateOf<DeckMacros?>(null)
        private set

    var pending by mutableStateOf<PendingMacro?>(null)
        private set

    /** The name of the macro that is running. */
    var running by mutableStateOf<String?>(null)
        private set

    var box by mutableStateOf<MacroBox?>(null)
        private set

    /** Why the last run failed, or why none could start. */
    var failure by mutableStateOf<UiText?>(null)

    /** Whether a macro is running or waiting to be agreed to. */
    val busy: Boolean get() = pending != null || running != null

    private var allowed = false
    private var stopped = false
    private var released = false
    private val main = Handler(Looper.getMainLooper())

    fun found(macros: DeckMacros) {
        found = macros
    }

    /** Asks to run the macro [name], with [shape] where its press started it. */
    fun ask(name: String, shape: MacroShape? = null) {
        if (busy) return
        val deck = found ?: return
        val macro = deck.named(name)
        if (macro == null && deck.problem == null && !deck.isClickHandler(name)) {
            failure = uiText(R.string.slides_macro_missing, name)
            return
        }
        pending = PendingMacro(macro?.name ?: name, shape.takeIf { macro?.takesShape == true })
        if (allowed && deck.problem == null) confirm()
    }

    /** The user chose to run; the answer holds for the deck. */
    fun confirm() {
        val run = pending ?: return
        pending = null
        if (found?.problem != null) return
        allowed = true
        start(run)
    }

    fun cancel() {
        pending = null
    }

    private fun start(run: PendingMacro) {
        val open = host.openDeck ?: return
        stopped = false
        failure = null
        running = run.name
        host.runStarting()
        val slide = host.shownSlide
        scope.launch {
            var result: Result<MacroRun>? = null
            try {
                // A macro begun is seen to its end, even when the screen is left while it runs.
                withContext(NonCancellable + runner) {
                    result = runCatching {
                        host.keepBeforeRun()
                        open.runMacro(run.name, run.shape, slide, MacroScreen(::take))
                    }
                }
            } finally {
                running = null
                box = null
                if (!released) result?.let(::ended)
                host.runEnded()
            }
        }
    }

    private fun ended(result: Result<MacroRun>) {
        result.onSuccess { run ->
            host.changed(run.changes)
            run.error?.takeUnless { it.kind == FailureKind.STOPPED }?.let { failure = said(it) }
        }.onFailure { failure = it.uiReason(uiText(R.string.slides_failed)) }
    }

    private fun said(error: MacroFailure): UiText = UiText.Verbatim(error.message)

    /** Takes an event on the macro's thread, and waits until the main thread has dealt with it. */
    private fun take(event: MacroEvent): MacroAnswer? {
        val reply = CompletableFuture<MacroAnswer?>()
        main.post { handle(event, reply) }
        return reply.get()
    }

    private fun handle(event: MacroEvent, reply: CompletableFuture<MacroAnswer?>) {
        if (released) {
            reply.complete(null)
            return
        }
        when (event) {
            is MacroEvent.Changed -> try {
                host.changed(event.changes)
            } finally {
                reply.complete(null)
            }
            is MacroEvent.Show -> try {
                host.showMoved(event.standing)
            } finally {
                reply.complete(null)
            }
            is MacroEvent.Print -> reply.complete(null)
            is MacroEvent.Message, is MacroEvent.Input, is MacroEvent.Keep -> {
                // A macro already stopped is not to be answered, only let go.
                if (stopped && event !is MacroEvent.Keep) {
                    reply.complete(null)
                } else {
                    box = MacroBox(event) { answer ->
                        box = null
                        reply.complete(answer)
                    }
                }
            }
        }
    }

    /** Stops the macro at its next statement, leaving any box it waits on unanswered. */
    fun stop() {
        val open = host.openDeck ?: return
        if (running == null) return
        stopped = true
        try {
            open.stopMacro()
        } catch (e: SlidesException) {
            failure = e.uiReason(uiText(R.string.slides_failed))
        }
        box?.answer(null)
    }

    /** The screen is going: the macro is stopped and nothing more of it is shown. */
    fun release() {
        pending = null
        stop()
        released = true
        box?.answer(null)
    }
}
