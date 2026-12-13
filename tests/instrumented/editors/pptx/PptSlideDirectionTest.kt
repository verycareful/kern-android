package dev.kern.editors.pptx

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A slide has fixed coordinates: its shapes sit where the file puts them, and a handle follows the
 * finger, in a right to left app as in a left to right one.
 */
@RunWith(AndroidJUnit4::class)
class PptSlideDirectionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application
    private lateinit var deck: File
    private lateinit var vm: PptEditorViewModel

    @Before
    fun copyDeck() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        app = instrumentation.targetContext.applicationContext as Application
        deck = File(app.cacheDir, "slide-direction-test.pptx")
        instrumentation.context.assets.open("kern-sample.pptx").use { input -> deck.outputStream().use { input.copyTo(it) } }
        instrumentation.runOnMainSync { vm = PptEditorViewModel(app) }
    }

    @After
    fun deleteDeck() {
        deck.delete()
    }

    /** Shows the third slide, whose labels are in a column at the left and their descriptions to their right. */
    private fun showThirdSlide(direction: LayoutDirection) {
        val settings = KernSettings.create(app)
        val route = Uri.fromFile(deck).toString()
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings, LocalLayoutDirection provides direction) {
                KernTheme { PptEditorScreen(route, vm = vm) }
            }
        }
        compose.waitUntil(WAIT_MS) { !vm.loading }
        InstrumentationRegistry.getInstrumentation().runOnMainSync { vm.goToSlide(2) }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithText(LABEL, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun left(text: String) = compose.onNodeWithText(text, substring = true).fetchSemanticsNode().positionInRoot.x

    private fun shapesKeepTheirSides(direction: LayoutDirection) {
        showThirdSlide(direction)
        assertTrue("label at ${left(LABEL)}, description at ${left(DESCRIPTION)}", left(LABEL) < left(DESCRIPTION))
    }

    private fun moveHandleCarriesTheShapeWithTheFinger(direction: LayoutDirection) {
        showThirdSlide(direction)
        compose.onNodeWithText(LABEL, substring = true).performClick()
        compose.waitForIdle()
        val selected = vm.selectedShapeIndex!!
        val modelBefore = vm.currentShapes[selected].bounds.x
        val before = left(LABEL)
        compose.onNodeWithContentDescription(app.getString(R.string.ppt_move_handle)).performTouchInput {
            swipe(center, center + Offset(DRAG_PX, 0f), durationMillis = 300)
        }
        compose.waitForIdle()
        val modelAfter = vm.currentShapes[selected].bounds.x
        assertTrue("model went from $modelBefore to $modelAfter", modelAfter > modelBefore)
        assertTrue("shape went from $before to ${left(LABEL)}", left(LABEL) > before)
    }

    private val zoomBadge = SemanticsMatcher("zoom percentage") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex("\\d+%").matches(it.text) }
    }

    /** After a pinch out, the zoom badge sits in the end half of the screen, as in the other editors. */
    private fun zoomBadgeSitsAtTheEnd(direction: LayoutDirection) {
        showThirdSlide(direction)
        compose.onRoot().performTouchInput {
            pinch(
                start0 = Offset(width * 0.4f, centerY),
                end0 = Offset(width * 0.2f, centerY),
                start1 = Offset(width * 0.6f, centerY),
                end1 = Offset(width * 0.8f, centerY),
                durationMillis = PINCH_MS,
            )
        }
        compose.waitForIdle()
        val badge = compose.onNode(zoomBadge).fetchSemanticsNode().boundsInRoot
        val width = compose.onRoot().fetchSemanticsNode().size.width
        val atEnd = if (direction == LayoutDirection.Ltr) badge.left > width / 2f else badge.right < width / 2f
        assertTrue("badge at ${badge.left}..${badge.right} of $width, $direction", atEnd)
    }

    @Test
    fun left_to_right_the_zoom_badge_sits_at_the_end() = zoomBadgeSitsAtTheEnd(LayoutDirection.Ltr)

    @Test
    fun right_to_left_the_zoom_badge_sits_at_the_end() = zoomBadgeSitsAtTheEnd(LayoutDirection.Rtl)

    @Test
    fun left_to_right_shapes_keep_their_sides() = shapesKeepTheirSides(LayoutDirection.Ltr)

    @Test
    fun right_to_left_shapes_keep_their_sides() = shapesKeepTheirSides(LayoutDirection.Rtl)

    @Test
    fun left_to_right_the_move_handle_carries_the_shape_with_the_finger() = moveHandleCarriesTheShapeWithTheFinger(LayoutDirection.Ltr)

    @Test
    fun right_to_left_the_move_handle_carries_the_shape_with_the_finger() = moveHandleCarriesTheShapeWithTheFinger(LayoutDirection.Rtl)

    private companion object {
        const val PINCH_MS = 400L
        const val LABEL = "One app:"
        const val DESCRIPTION = "Excel, Word, PPT"
        const val WAIT_MS = 20_000L
        const val DRAG_PX = 200f
    }
}
