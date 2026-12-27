// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.kern.R
import kotlinx.coroutines.delay

internal const val SHOW_TAG = "slideShow"

private val WHITE_PAGE_KEYS = setOf(Key.W, Key.Comma)
private val BLACK_PAGE_KEYS = setOf(Key.B, Key.Period)
private val NEXT_KEYS = setOf(Key.DirectionRight, Key.DirectionDown, Key.PageDown, Key.Spacebar, Key.Enter, Key.NumPadEnter, Key.N)
private val PREVIOUS_KEYS = setOf(Key.DirectionLeft, Key.DirectionUp, Key.PageUp, Key.Backspace, Key.P)
private val DIGIT_KEYS = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

/** How far a finger travels sideways, in dp, for a swipe. */
private const val SWIPE_DP = 48

/** Schemes a link of a presentation may be opened with. */
private val LINK_SCHEMES = setOf("http", "https", "mailto")

/**
 * The slide show, over the whole screen. [slides] are the deck's slide ids in order, for a slide number typed on a
 * keyboard or remote.
 */
@Composable
fun SlideShowScreen(show: SlideShow, slides: List<Int>, width: Float, height: Float, modifier: Modifier = Modifier) {
    HideSystemBars()
    BackHandler { show.stop() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    var typed by remember { mutableIntStateOf(0) }

    LaunchedEffect(show.animating) {
        while (show.animating) {
            withFrameMillis { }
            show.tick()
        }
    }
    LaunchedEffect(show.advanceAt, show.standing) {
        val at = show.advanceAt ?: return@LaunchedEffect
        if (show.standing?.blank != null) return@LaunchedEffect
        delay(at - SystemClock.uptimeMillis())
        show.next()
    }

    val label = stringResource(R.string.slides_show_start)
    Box(
        modifier
            .fillMaxSize()
            .background(if (show.standing?.blank == true) Color.White else Color.Black)
            .testTag(SHOW_TAG)
            .semantics { contentDescription = label }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val digit = DIGIT_KEYS.indexOf(event.key)
                when {
                    digit >= 0 -> typed = (typed * 10 + digit).coerceAtMost(slides.size * 10)
                    event.key == Key.Escape -> show.stop()
                    (event.key == Key.Enter || event.key == Key.NumPadEnter) && typed > 0 -> {
                        slides.getOrNull(typed - 1)?.let(show::goTo)
                        typed = 0
                    }
                    event.key in NEXT_KEYS -> show.next()
                    event.key in PREVIOUS_KEYS -> show.previous()
                    event.key in BLACK_PAGE_KEYS -> show.blank(white = false)
                    event.key in WHITE_PAGE_KEYS -> show.blank(white = true)
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            .focusRequester(focus)
            .focusable()
            .onSizeChanged { show.resize(showPlacing(Size(it.width.toFloat(), it.height.toFloat()), width, height).scale) }
            .pointerInput(show, width, height) {
                detectTapGestures { at ->
                    val placing = showPlacing(Size(size.width.toFloat(), size.height.toFloat()), width, height)
                    show.press((at.x - placing.origin.x) / placing.scale, (at.y - placing.origin.y) / placing.scale)
                }
            }
            .pointerInput(show) {
                var travelled = 0f
                detectHorizontalDragGestures(
                    onDragStart = { travelled = 0f },
                    onDragEnd = {
                        val enough = SWIPE_DP.dp.toPx()
                        if (travelled <= -enough) show.next() else if (travelled >= enough) show.previous()
                    },
                ) { _, amount -> travelled += amount }
            },
    ) {
        val scene = show.scene
        when {
            show.ended -> Text(
                stringResource(R.string.slides_show_ended),
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).padding(32.dp),
            )
            show.standing?.blank == null && scene != null -> Canvas(Modifier.fillMaxSize()) {
                drawShowSlide(scene, show.pictures, showPlacing(size, width, height), width, height)
            }
        }
    }

    LinkQuestion(show)
    val refused = stringResource(R.string.slides_show_refused)
    val context = LocalContext.current
    LaunchedEffect(show.refused) {
        if (show.refused) {
            Toast.makeText(context, refused, Toast.LENGTH_LONG).show()
            show.refused = false
        }
    }
}

@Composable
private fun LinkQuestion(show: SlideShow) {
    val url = show.askUrl ?: return
    val context = LocalContext.current
    val noApp = stringResource(R.string.slides_show_no_app)
    AlertDialog(
        onDismissRequest = { show.askUrl = null },
        title = { Text(stringResource(R.string.slides_show_open_link)) },
        text = { Text(url) },
        confirmButton = {
            TextButton(onClick = {
                show.askUrl = null
                if (!openLink(context, url)) Toast.makeText(context, noApp, Toast.LENGTH_LONG).show()
            }) { Text(stringResource(R.string.slides_show_open)) }
        },
        dismissButton = { TextButton(onClick = { show.askUrl = null }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Hands a web or mail link to the app that opens it; false when none will. */
internal fun openLink(context: Context, url: String): Boolean {
    val uri = Uri.parse(url)
    if (uri.scheme?.lowercase() !in LINK_SCHEMES) return false
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Gives the show the whole screen and keeps it lit, until the show leaves. */
@Composable
private fun HideSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.activity()?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            bars?.show(WindowInsetsCompat.Type.systemBars())
            view.keepScreenOn = false
        }
    }
}
