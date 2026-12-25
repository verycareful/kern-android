package dev.kern.editors.pdf

import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SystemFontsTest {

    @Test
    fun a_failure_to_hand_the_fonts_over_is_given_back_for_the_caller_to_tell_not_thrown() {
        // The engine is not loaded in a unit test, so the hand-over fails.
        assertNotNull(SystemFonts.register(emptyList()))
    }
}
