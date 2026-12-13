package dev.kern.shared.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.kern.shared.theme.KernTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The strip that takes a fast scroll swipe is on the side the bar is drawn: the end of the line. */
@RunWith(AndroidJUnit4::class)
class FastScrollBoxDirectionTest {

    @get:Rule
    val compose = createComposeRule()

    private class Recorder : FastScrollTarget {
        var scrolls = 0
        override val fraction = 0.5f
        override val visibleFraction = 0.1f
        override val canScroll = true
        override fun scrollToFraction(fraction: Float) {
            scrolls++
        }
    }

    /** Whether a downward swipe at [xFraction] of the box's width scrolls through the bar. */
    private fun swipeScrolls(direction: LayoutDirection, xFraction: Float): Boolean {
        val target = Recorder()
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                KernTheme {
                    FastScrollBox(target, Color.Red, Modifier.size(300.dp, 500.dp).testTag("box")) {
                        Box(Modifier.size(300.dp, 500.dp))
                    }
                }
            }
        }
        compose.onNodeWithTag("box").performTouchInput {
            swipe(Offset(width * xFraction, height * 0.3f), Offset(width * xFraction, height * 0.7f), durationMillis = 200)
        }
        compose.waitForIdle()
        return target.scrolls > 0
    }

    @Test
    fun left_to_right_the_right_edge_takes_the_swipe() = assertEquals(true, swipeScrolls(LayoutDirection.Ltr, 0.99f))

    @Test
    fun left_to_right_the_left_edge_does_not() = assertEquals(false, swipeScrolls(LayoutDirection.Ltr, 0.01f))

    @Test
    fun right_to_left_the_left_edge_takes_the_swipe() = assertEquals(true, swipeScrolls(LayoutDirection.Rtl, 0.01f))

    @Test
    fun right_to_left_the_right_edge_does_not() = assertEquals(false, swipeScrolls(LayoutDirection.Rtl, 0.99f))
}
