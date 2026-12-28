// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import dev.kern.slidesbridge.Box
import android.view.KeyEvent
import dev.kern.slidesbridge.DesignOp
import dev.kern.slidesbridge.SlideEdit
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Master view, over a fake engine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesMasterViewTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck

    @Before
    fun makeDocument() {
        app.getSharedPreferences("kern_settings", 0).edit().clear().commit()
        document = temp.newFile("talk.pptx").apply { writeText("as it was") }
    }

    private fun opened(vararg texts: String): SlidesEditorViewModel {
        val vm = SlidesEditorViewModel(
            app,
            { file, _ -> FakeSlidesDeck(file, texts.toList()).also { deck = it } },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return vm
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            idle()
            Thread.sleep(5)
        }
    }

    @Test
    fun escape_or_back_leaves_master_view_without_loss() {
        val vm = opened("one", "two")
        vm.goToSlide(1)
        vm.openPage(LAYOUT_PAGE)
        assertEquals(LAYOUT_PAGE, vm.slideId)
        vm.objects.insertShape("rect")
        val made = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().single()
        assertEquals(LAYOUT_PAGE, made.slide)
        vm.objects.clear()
        assertTrue(vm.key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)))
        assertEquals(null, vm.masterPage)
        assertEquals(1, vm.currentSlide)
        assertTrue(vm.dirty)
        assertTrue(deck.objects(LAYOUT_PAGE).any { it.shape == 10 })
    }

    @Test
    fun a_layout_that_is_taken_away_closes_its_view() {
        val vm = opened("one")
        vm.openPage(LAYOUT_PAGE)
        vm.design.apply(DesignOp.Delete(LAYOUT_PAGE))
        assertEquals(null, vm.masterPage)
    }
}
