package dev.kern.shared.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.kern.shared.theme.KernTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** One line of app text too long for its space scrolls under a sideways drag; a tap still reaches its parent. */
@RunWith(AndroidJUnit4::class)
class ScrollingTextInstrumentedTest {

    @get:Rule
    val compose = createComposeRule()

    private fun show(text: String, direction: LayoutDirection = LayoutDirection.Ltr, onClick: () -> Unit = {}) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                KernTheme {
                    Box(Modifier.width(BOX_WIDTH).clickable(onClick = onClick)) {
                        ScrollingText(text, Modifier.testTag(TAG))
                    }
                }
            }
        }
    }

    private fun range(): ScrollAxisRange =
        compose.onNodeWithTag(TAG, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]

    /** Drags across the middle of the text from [fromFraction] to [toFraction] of its width. */
    private fun drag(fromFraction: Float, toFraction: Float) {
        compose.onNodeWithTag(TAG, useUnmergedTree = true).performTouchInput {
            swipe(Offset(width * fromFraction, centerY), Offset(width * toFraction, centerY), durationMillis = 300)
        }
        compose.waitForIdle()
    }

    @Test
    fun short_text_has_nothing_to_scroll() {
        show(SHORT)
        assertEquals(0f, range().maxValue(), 0f)
    }

    @Test
    fun long_text_scrolls_under_a_leftward_drag() {
        show(LONG)
        assertTrue("the text is wider than its box", range().maxValue() > 0f)
        assertEquals(0f, range().value(), 0f)
        drag(fromFraction = 0.9f, toFraction = 0.1f)
        assertTrue("a leftward drag shows the end of the text", range().value() > 0f)
    }

    @Test
    fun right_to_left_text_starts_at_its_beginning_and_scrolls_under_a_rightward_drag() {
        show(LONG, LayoutDirection.Rtl)
        assertTrue("the text is wider than its box", range().maxValue() > 0f)
        assertEquals(0f, range().value(), 0f)
        drag(fromFraction = 0.1f, toFraction = 0.9f)
        assertTrue("a rightward drag shows the end of the text", range().value() > 0f)
    }

    @Test
    fun a_tap_reaches_the_clickable_parent() {
        var clicks = 0
        show(LONG, onClick = { clicks++ })
        compose.onNodeWithTag(TAG, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(1, clicks)
    }

    private companion object {
        const val TAG = "line"
        val BOX_WIDTH = 120.dp
        const val SHORT = "Dark"
        const val LONG = "This line of text is far wider than the hundred and twenty dp box it is drawn in"
    }
}
