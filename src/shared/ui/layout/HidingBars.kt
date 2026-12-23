// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.res.Configuration
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Whether the bars over a page that is only read are shown. A tap on the page hides and shows
 * them; scrolling never does. While [held] they are shown and a tap leaves them.
 */
@Stable
class HidingBars(shownAtFirst: Boolean = true) {
    var shown by mutableStateOf(shownAtFirst)
        private set
    var held by mutableStateOf(false)
        private set

    /** Whether the bars are drawn. */
    val visible: Boolean get() = held || shown

    /** A tap on the page that nothing on it took. */
    fun pageTapped() {
        if (!held) shown = !shown
    }

    /** Keeps the bars up while [hold] is true, and leaves them up when it ends. */
    fun keep(hold: Boolean) {
        held = hold
        if (hold) shown = true
    }
}

private val HidingBarsSaver = Saver<HidingBars, Boolean>(save = { it.shown }, restore = { HidingBars(it) })

/**
 * The bars of a reading view. [held] is true while the reader types, searches, draws or has text
 * selected; a screen reader, a switch or a keyboard in use holds them too.
 */
@Composable
fun rememberHidingBars(held: Boolean): HidingBars {
    val bars = rememberSaveable(saver = HidingBarsSaver) { HidingBars() }
    val keep = held || assistiveInputInUse()
    SideEffect { bars.keep(keep) }
    return bars
}

/** Whether a screen reader, a switch or a hardware keyboard is being used to work the app. */
@Composable
private fun assistiveInputInUse(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var service by remember { mutableStateOf(readsOrSwitches(manager)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(manager, lifecycle) {
        val state = AccessibilityManager.AccessibilityStateChangeListener { service = readsOrSwitches(manager) }
        val touch = AccessibilityManager.TouchExplorationStateChangeListener { service = readsOrSwitches(manager) }
        // Which services run can change without either listener hearing of it.
        val resumed = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) service = readsOrSwitches(manager)
        }
        manager.addAccessibilityStateChangeListener(state)
        manager.addTouchExplorationStateChangeListener(touch)
        lifecycle.addObserver(resumed)
        service = readsOrSwitches(manager)
        onDispose {
            manager.removeAccessibilityStateChangeListener(state)
            manager.removeTouchExplorationStateChangeListener(touch)
            lifecycle.removeObserver(resumed)
        }
    }
    return service || keyboardAttached(LocalConfiguration.current)
}

/** TalkBack explores by touch; Switch Access asks for key events. */
private fun readsOrSwitches(manager: AccessibilityManager): Boolean =
    manager.isTouchExplorationEnabled ||
        manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS != 0 }

private fun keyboardAttached(configuration: Configuration): Boolean =
    configuration.keyboard != Configuration.KEYBOARD_NOKEYS &&
        configuration.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES

/** Whether the phone has animations turned off, so that the bars go without sliding. */
@Composable
internal fun animationsOff(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

/**
 * Calls [onTap] for a tap that nothing on the page took: not one on a link or a button, not a
 * drag and not a long press.
 */
fun Modifier.onPageTap(onTap: () -> Unit): Modifier = composed {
    val current by rememberUpdatedState(onTap)
    pointerInput(Unit) {
        awaitEachGesture {
            // The last pass sees what the page's own content has already taken.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            if (down.isConsumed) return@awaitEachGesture
            val tapped = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitRelease(down) }
            if (tapped == true) current()
        }
    }
}

/**
 * Calls [onLongPress] with where a press has been held in place for the long-press time. It
 * takes nothing from the page, so a long press still selects text.
 */
fun Modifier.onHeldPress(onLongPress: (Offset) -> Unit): Modifier = composed {
    val current by rememberUpdatedState(onLongPress)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Null when the press is still down, in place, as the time runs out.
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                    val moved = changes.any { (it.position - down.position).getDistance() > viewConfiguration.touchSlop }
                    if (changes.size > 1 || moved || changes.none { it.pressed }) break
                }
            }
            if (ended == null) current(down.position)
        }
    }
}

/** True when the pointer of [down] lifts where it went down and nothing took it. */
private suspend fun AwaitPointerEventScope.awaitRelease(down: PointerInputChange): Boolean {
    while (true) {
        val changes = awaitPointerEvent(PointerEventPass.Final).changes
        val moved = changes.any { (it.position - down.position).getDistance() > viewConfiguration.touchSlop }
        if (changes.size > 1 || moved || changes.any { it.isConsumed }) return false
        if (changes.all { !it.pressed }) return true
    }
}
