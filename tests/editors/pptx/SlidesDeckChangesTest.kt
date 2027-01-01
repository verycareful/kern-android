// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import dev.kern.R
import dev.kern.i18n.uiQuantity
import dev.kern.slidesbridge.Box
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

/** Changing the list of slides and finding and replacing across it, over a fake engine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesDeckChangesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck

    @Before
    fun makeDocument() {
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

    private fun SlidesEditorViewModel.finding(query: String, with: String): SlidesEditorViewModel {
        finder.find.open()
        finder.find.query = query
        finder.find.replacement = with
        finder.read()
        waitFor { finder.isUpToDate() && finder.matchCount > 0 }
        return this
    }

    private fun SlidesEditorViewModel.ids() = slides.map { it.id }

    @Test
    fun a_new_slide_goes_after_the_shown_one_and_is_shown() {
        val vm = opened("One", "Two")
        vm.addSlide("obj")
        assertEquals(3, vm.slides.size)
        assertEquals(1, vm.currentSlide)
        assertTrue(vm.dirty)
    }

    @Test
    fun a_duplicate_is_shown_and_the_last_slide_is_never_deleted() {
        val vm = opened("One")
        vm.duplicateSlide(0)
        assertEquals(1, vm.currentSlide)
        vm.deleteSlide(1)
        assertEquals(1, vm.slides.size)
        vm.deleteSlide(0)
        assertEquals(1, vm.slides.size)
    }

    @Test
    fun a_slide_moved_stays_shown_and_hidden_slides_say_so() {
        val vm = opened("One", "Two", "Three")
        val first = vm.ids().first()
        vm.moveSlide(0, 2)
        assertEquals(first, vm.ids()[2])
        assertEquals(2, vm.currentSlide)
        vm.hideSlide(2, true)
        assertTrue(vm.slides[2].hidden)
    }

    @Test
    fun a_section_is_added_renamed_and_removed_at_its_first_slide() {
        val vm = opened("One", "Two", "Three")
        val second = vm.ids()[1]
        assertEquals(null, vm.sectionStarting(1))
        vm.setSection(1, "Method")
        assertEquals("Method", vm.sectionStarting(1)?.name)
        assertEquals(second, vm.sectionStarting(1)?.slides?.first())
        vm.setSection(1, "Results")
        assertEquals("Results", vm.sectionStarting(1)?.name)
        vm.setSection(1, null)
        assertEquals(null, vm.sectionStarting(1))
    }

    @Test
    fun notes_are_kept_when_changed() {
        val vm = opened("One")
        val slide = vm.slideId!!
        vm.setNotes(slide, "Say hello")
        idle()
        assertEquals("Say hello", vm.content!!.notes)
        val made = deck.edits.size
        vm.setNotes(slide, "Say hello")
        assertEquals(made, deck.edits.size)
    }

    @Test
    fun find_searches_every_slide_and_reveals_the_match_on_its_slide() {
        val vm = opened("The cat", "no match", "cat cat").finding("cat", "owl")
        assertEquals(3, vm.finder.matchCount)
        vm.finder.find.next(vm.finder.matchCount)
        vm.revealMatch()
        assertEquals(2, vm.currentSlide)
        assertNotNull(vm.found)
    }

    @Test
    fun replace_current_replaces_one_match() {
        val vm = opened("The cat", "cat cat").finding("cat", "owl")
        vm.finder.replaceCurrent()
        idle()
        assertEquals("The owl", deck.text(0))
        assertEquals("cat cat", deck.text(1))
    }

    @Test
    fun replace_all_covers_every_slide_in_one_step() {
        val vm = opened("The cat", "no match", "cat cat").finding("cat", "owl")
        vm.finder.replaceAll()
        idle()
        assertEquals(listOf("The owl", "no match", "owl owl"), (0..2).map(deck::text))
        assertEquals(uiQuantity(R.plurals.find_replaced, 3), vm.finder.find.message!!.text)
        assertEquals(1, deck.edits.size)
    }

    @Test
    fun a_regular_expression_fills_in_its_groups() {
        val vm = opened("room 12").finding("12", "")
        vm.finder.find.regex = true
        vm.finder.find.query = "(\\d+)"
        vm.finder.find.replacement = "no. $1"
        waitFor { vm.finder.isUpToDate() && vm.finder.matchCount == 1 }
        vm.finder.replaceAll()
        assertEquals("room no. 12", deck.text(0))
    }
}
