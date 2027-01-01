// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import dev.kern.slidesbridge.Box
import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** Comments on the shown slide, over a fake engine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesReviewTest {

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

    private fun SlidesEditorViewModel.say(words: String) {
        review.text = words
        review.submit()
    }

    private fun SlidesEditorViewModel.threads() = review.threads()!!.comments

    @Test
    fun the_name_is_asked_for_once_and_kept() {
        val vm = opened("one")
        vm.say("Check the number")
        assertTrue(vm.review.askingName)
        assertTrue(deck.edits.isEmpty())
        vm.review.keepName(" Sam ")
        assertEquals("Sam" to "Check the number", vm.threads().single().let { it.author to it.text })
        assertEquals("", vm.review.text)

        val again = opened("one")
        again.say("Second")
        assertFalse(again.review.askingName)
        assertEquals("Sam", again.threads().single().author)
    }

    @Test
    fun replying_rewriting_resolving_and_deleting_name_the_comment() {
        val vm = opened("one")
        vm.say("First")
        vm.review.keepName("Sam")
        val id = vm.threads().single().id
        vm.review.write(CommentDraft.Reply(id, "Sam"))
        vm.say("Agreed")
        val reply = vm.threads().single().replies.single()
        vm.review.write(CommentDraft.Rewrite(reply.id), reply.text)
        vm.say("Agreed, done")
        vm.review.resolve(id, true)
        assertEquals("Agreed, done", vm.threads().single().replies.single().text)
        assertTrue(vm.threads().single().resolved)
        vm.review.delete(id)
        assertTrue(vm.threads().isEmpty())
        assertEquals(CommentDraft.New, vm.review.draft)
    }

    @Test
    fun the_day_of_a_comment_is_read_as_utc() {
        assertEquals("Mar 5, 2026", commentDay("2026-03-04T23:30:00", ZoneId.of("Asia/Kolkata")))
        assertEquals("not a date", commentDay("not a date"))
    }
}
