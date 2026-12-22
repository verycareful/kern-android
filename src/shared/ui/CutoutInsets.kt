// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast

/**
 * How far the camera cutout reaches in from the left or right edge, whichever is more,
 * past any system bar on that edge. Zero in portrait, where the cutout is within the
 * status bar. Text keeps this distance on both sides, so the two stay equal whichever
 * way the phone is turned.
 */
@Composable
fun cutoutSide(): Dp {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val cutout = WindowInsets.displayCutout.exclude(WindowInsets.systemBars)
    return with(density) { maxOf(cutout.getLeft(this, direction), cutout.getRight(this, direction)).toDp() }
}

/**
 * The margin around something whose text sits [inner] in from its edge: [own], or more
 * where the text would otherwise reach under a cutout [cutout] wide.
 */
fun marginPastCutout(cutout: Dp, own: Dp, inner: Dp): Dp = own.coerceAtLeast(cutout - inner)
