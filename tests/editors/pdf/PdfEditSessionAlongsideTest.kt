package dev.kern.editors.pdf

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opening a PDF hands the system's fonts to the engine while the file is copied, not after. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdfEditSessionAlongsideTest {

    @Test
    fun the_side_work_runs_while_the_main_work_does() {
        val sideStarted = CountDownLatch(1)
        val (main, side) = PdfEditSession.alongside(side = { sideStarted.countDown(); "fonts" }) {
            // Were the side work to wait for this, the latch would never open.
            assertTrue("the side work did not start alongside", sideStarted.await(WAIT_S, TimeUnit.SECONDS))
            "copy"
        }
        assertEquals("copy" to "fonts", main to side)
    }

    @Test
    fun both_results_are_given_once_both_are_done() {
        val (main, side) = PdfEditSession.alongside(side = { Thread.sleep(SIDE_MS); 2 }) { 1 }
        assertEquals(1 to 2, main to side)
    }

    @Test(expected = IOException::class)
    fun a_failure_of_the_main_work_is_thrown() {
        PdfEditSession.alongside(side = { null }) { throw IOException() }
    }

    @Test(expected = IllegalStateException::class)
    fun a_failure_of_the_side_work_is_thrown_as_it_was() {
        PdfEditSession.alongside(side = { throw IllegalStateException() }) { Unit }
    }

    private companion object {
        const val WAIT_S = 5L
        const val SIDE_MS = 50L
    }
}
