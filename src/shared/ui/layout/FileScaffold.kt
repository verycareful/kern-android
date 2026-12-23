// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.KernDivider
import kotlin.math.roundToInt

/** How long the bars take to slide away and back. */
private const val BAR_SLIDE_MS = 200

private val UNSAVED_LINE_HEIGHT = 2.dp
private val SIDE_STRIP_WIDTH = 72.dp
private val SIDE_DIVIDER_WIDTH = 1.dp

internal const val UNSAVED_LINE_TAG = "unsavedLine"
internal const val TOP_BARS_TAG = "topBars"
internal const val BOTTOM_BARS_TAG = "bottomBars"
internal const val SIDE_STRIP_TAG = "sideStrip"

private enum class Slot { TOP, SIDE, BOTTOM, CONTENT, LINE, SNACKBAR }

/**
 * The one layout of a file: the file on top, where the reader is at the bottom edge and what can
 * be done just above it.
 *
 * From the top: [topBar] and [notices] under it, the content, [picked] (the cell being edited,
 * or the pen being used), the [tools] and the [tabs]. In landscape the tools and tabs share a
 * strip on the right. With the keyboard open the tabs step aside and the rows above them ride on
 * it; while [finding], all bottom rows do.
 *
 * With [bars] the bars lie over the content and leave on a tap, so the content never moves:
 * it fills the screen and is given the room they take as padding, which stays the same whether
 * they are up or not. A thin line along the top edge marks [dirty] while they are away. Without
 * [bars] the content sits between them and its padding is zero.
 */
@Composable
fun FileScaffold(
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    notices: @Composable () -> Unit = {},
    picked: (@Composable () -> Unit)? = null,
    tools: List<List<Tool>> = emptyList(),
    tabs: FileTabs? = null,
    bars: HidingBars? = null,
    dirty: Boolean = false,
    finding: Boolean = false,
    snackbar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val colors = KernTheme.colors
    val density = LocalDensity.current
    val keyboardOpen = WindowInsets.ime.getBottom(density) > 0
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val hasTools = !finding && drawnTools(tools).isNotEmpty()
    val shownTabs = tabs.takeUnless { keyboardOpen || finding }
    val strip = landscape && (hasTools || shownTabs != null)

    val away by animateFloatAsState(
        targetValue = if (bars == null || bars.visible) 0f else 1f,
        animationSpec = if (animationsOff()) snap() else tween(BAR_SLIDE_MS),
        label = "barsAway",
    )

    // Bars that have slid off are composed, to keep the room they take, and are told to nobody.
    val gone by remember { derivedStateOf { away >= 1f } }
    val silenced = if (gone) Modifier.clearAndSetSemantics {} else Modifier

    SubcomposeLayout(
        modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)),
    ) { constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val loose = Constraints(minWidth = width, maxWidth = width, maxHeight = height)

        val top = subcompose(Slot.TOP) {
            Column(silenced.testTag(TOP_BARS_TAG).background(colors.bg)) {
                topBar()
                notices()
            }
        }.map { it.measure(loose) }
        val topHeight = top.maxOfOrNull { it.height } ?: 0

        val sideWidth = if (strip) SIDE_STRIP_WIDTH.roundToPx() else 0
        val sideHeight = height - topHeight
        val side = subcompose(Slot.SIDE) {
            if (strip) SideStrip(tools.takeIf { hasTools }.orEmpty(), shownTabs, silenced)
        }.map { it.measure(Constraints.fixed(sideWidth, sideHeight)) }
        val contentWidth = width - sideWidth

        val bottom = subcompose(Slot.BOTTOM) {
            Column(
                silenced
                    .testTag(BOTTOM_BARS_TAG)
                    .background(colors.bg)
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)),
            ) {
                if (!finding) {
                    picked?.invoke()
                    if (!landscape && hasTools) {
                        KernDivider()
                        ToolRow(tools)
                    }
                    if (!landscape && shownTabs != null) {
                        KernDivider()
                        BottomTabs(shownTabs)
                    }
                }
            }
        }.map { it.measure(Constraints(minWidth = contentWidth, maxWidth = contentWidth, maxHeight = height - topHeight)) }
        val bottomHeight = bottom.maxOfOrNull { it.height } ?: 0

        val overlaid = bars != null
        val content = subcompose(Slot.CONTENT) {
            if (overlaid) {
                content(
                    PaddingValues.Absolute(
                        top = topHeight.toDp(),
                        bottom = bottomHeight.toDp(),
                        right = sideWidth.toDp(),
                    ),
                )
            } else {
                // The bars have taken the bottom insets already, so the content adds none of its own.
                Box(Modifier.consumeWindowInsets(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom))) {
                    content(PaddingValues(0.dp))
                }
            }
        }.map {
            it.measure(
                if (overlaid) {
                    Constraints.fixed(width, height)
                } else {
                    Constraints.fixed(contentWidth, (height - topHeight - bottomHeight).coerceAtLeast(0))
                },
            )
        }

        val line = subcompose(Slot.LINE) {
            if (dirty && bars?.visible == false) {
                Box(Modifier.testTag(UNSAVED_LINE_TAG).fillMaxWidth().height(UNSAVED_LINE_HEIGHT).background(colors.accent))
            }
        }.map { it.measure(loose.copy(minHeight = 0)) }
        val snackbars = subcompose(Slot.SNACKBAR) { snackbar() }
            .map { it.measure(Constraints(maxWidth = contentWidth, maxHeight = height)) }

        layout(width, height) {
            content.forEach { it.place(0, if (overlaid) 0 else topHeight) }
            // Bars that have left are not placed, so they cannot be touched or read aloud.
            if (!gone) {
                top.forEach { it.place(0, -(topHeight * away).roundToInt()) }
                bottom.forEach { it.place(0, height - bottomHeight + (bottomHeight * away).roundToInt()) }
                side.forEach { it.place(contentWidth + (sideWidth * away).roundToInt(), topHeight) }
            }
            snackbars.forEach { it.place((contentWidth - it.width) / 2, height - bottomHeight - it.height) }
            line.forEach { it.place(0, 0) }
        }
    }
}

/** The tools and tabs of a landscape screen, in one strip at its side. */
@Composable
private fun SideStrip(tools: List<List<Tool>>, tabs: FileTabs?, modifier: Modifier) {
    val colors = KernTheme.colors
    Box(
        modifier
            .testTag(SIDE_STRIP_TAG)
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
    ) {
        Box(Modifier.fillMaxHeight().width(SIDE_DIVIDER_WIDTH).background(colors.borderSoft))
        Column(Modifier.fillMaxSize()) {
            if (tabs != null) {
                BottomTabs(tabs, Modifier.fillMaxWidth(), vertical = true)
                KernDivider()
            }
            ToolRow(tools, Modifier.weight(1f).fillMaxWidth(), vertical = true)
        }
    }
}
