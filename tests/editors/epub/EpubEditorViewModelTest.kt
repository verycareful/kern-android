// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.epub

import android.net.Uri
import android.os.Looper
import dev.kern.epubbridge.BlockKind
import dev.kern.epubbridge.BookEdit
import dev.kern.epubbridge.BookException
import dev.kern.epubbridge.RunStyle
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EpubEditorViewModelTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var document: File
    private lateinit var book: FakeBook
    private var said: Pair<Boolean, Any?>? = null

    private fun open(
        vararg chapters: Pair<String, List<dev.kern.epubbridge.Block>> =
            arrayOf(chapterOf("One", "a cat", "a dog"), chapterOf("Two", "the cat sat")),
        signed: Boolean = false,
    ): EpubEditorViewModel {
        document = temp.newFile("book.epub").apply { writeText("as opened") }
        val vm = EpubEditorViewModel(
            RuntimeEnvironment.getApplication(),
            { file -> FakeBook(file, chapters.toList(), signed).also { book = it } },
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(document).toString())
        waitFor { !vm.loading }
        assertNull(vm.error)
        return vm
    }

    private fun waitFor(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < until) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun texts(vm: EpubEditorViewModel, chapter: Int): List<String> {
        vm.goToChapter(chapter)
        return vm.currentBlocks.map { it.text }
    }

    private fun find(vm: EpubEditorViewModel, query: String, count: Int) {
        vm.find.open()
        vm.find.query = query
        waitFor { vm.matchCount == count }
    }

    private fun save(vm: EpubEditorViewModel) {
        said = null
        vm.save { ok, message -> said = ok to message }
    }

    @Test
    fun a_link_into_the_book_goes_to_the_block_that_holds_its_id() {
        val second = chapterOf("Two", "first", "target")
        val vm = open(chapterOf("One", "see two"), second.first to listOf(second.second[0], second.second[1].copy(anchors = listOf("s1"))))
        vm.follow("chapter1.xhtml#s1")
        assertEquals(1, vm.currentChapter)
        assertEquals(EpubEditorViewModel.BlockSpot(1, 1), vm.wanted)
        assertNull(vm.problem)
    }

    @Test
    fun a_link_that_names_no_chapter_says_so() {
        val vm = open()
        vm.follow("missing.xhtml")
        assertEquals(0, vm.currentChapter)
        assertNull(vm.wanted)
        assertTrue(vm.problem != null)
    }

    @Test
    fun find_searchesEveryChapterInOrder() {
        val vm = open()
        find(vm, "cat", 2)
        assertEquals(listOf(0 to 0, 1 to 0), vm.matches.map { it.key.chapter to it.key.position })
    }

    @Test
    fun replaceCurrent_editsAChapterThatIsNotOnScreen() {
        val vm = open()
        find(vm, "sat", 1)
        vm.find.replacement = "ran"
        vm.replaceCurrent()
        assertEquals(listOf("the cat ran"), texts(vm, 1))
        assertTrue(vm.dirty)
    }

    @Test
    fun replaceAll_coversEveryChapter_asOneStepOfUndo() {
        val vm = open()
        find(vm, "cat", 2)
        vm.find.replacement = "ox"
        vm.replaceAll()
        assertEquals(listOf("a ox", "a dog"), texts(vm, 0))
        assertEquals(listOf("the ox sat"), texts(vm, 1))
        vm.undo()
        assertEquals(listOf("a cat", "a dog"), texts(vm, 0))
        assertEquals(listOf("the cat sat"), texts(vm, 1))
        assertFalse(vm.dirty)
    }

    @Test
    fun a_replacement_that_differs_from_match_to_match_is_made_in_each_block() {
        val vm = open()
        vm.find.regex = true
        find(vm, "(cat|dog)", 3)
        vm.find.replacement = "$1s"
        vm.replaceAll()
        assertEquals(listOf("a cats", "a dogs"), texts(vm, 0))
        assertEquals(listOf("the cats sat"), texts(vm, 1))
        assertEquals(0, book.replaced)
    }

    @Test
    fun enter_splits_a_block_and_backspace_at_its_start_joins_it_again() {
        val vm = open(chapterOf("One", "ab"))
        vm.split(0, "ab", 1)
        assertEquals(listOf("a", "b"), vm.currentBlocks.map { it.text })
        assertEquals(1 to 0, vm.caret?.let { it.block to it.offset })
        vm.join(1)
        assertEquals(listOf("ab"), vm.currentBlocks.map { it.text })
        assertEquals(0 to 1, vm.caret?.let { it.block to it.offset })
        // The first block has nothing before it to join.
        val asked = book.edits.size
        vm.join(0)
        assertEquals(asked, book.edits.size)
    }

    @Test
    fun bold_goes_on_the_picked_text_and_off_again() {
        val vm = open(chapterOf("One", "one two"))
        vm.select(0, 4, 7)
        assertFalse(vm.has(RunStyle.BOLD))
        vm.toggle(RunStyle.BOLD)
        assertTrue(vm.has(RunStyle.BOLD))
        vm.toggle(RunStyle.BOLD)
        assertEquals(false, (book.edits.last() as BookEdit.Format).on)
        vm.setKind(2)
        assertEquals(BlockKind.HEADING, vm.currentBlocks[0].kind)
    }

    @Test
    fun chapters_are_added_renamed_moved_and_deleted() {
        val vm = open()
        vm.addChapter("Between")
        assertEquals(listOf("One", "Between", "Two"), vm.chapterTitles())
        assertEquals(1, vm.currentChapter)
        vm.renameChapter("Middle")
        vm.moveChapter(1)
        assertEquals(listOf("One", "Two", "Middle"), vm.chapterTitles())
        assertEquals(2, vm.currentChapter)
        // Past the end nothing is asked of the book.
        val asked = book.edits.size
        vm.moveChapter(1)
        assertEquals(asked, book.edits.size)
        vm.deleteChapter()
        assertEquals(listOf("One", "Two"), vm.chapterTitles())
        assertEquals(1, vm.currentChapter)
        assertTrue(vm.dirty)
    }

    @Test
    fun a_save_reaches_the_document() {
        val vm = open()
        vm.setText(0, "a fox")
        save(vm)
        waitFor { said != null }
        assertEquals(true to null, said)
        assertEquals("a fox\na dog\nthe cat sat", document.readText())
        assertFalse(vm.dirty)
    }

    @Test
    fun a_document_changed_outside_is_not_overwritten() {
        val vm = open()
        vm.setText(0, "a fox")
        document.writeText("from another app")
        save(vm)
        waitFor { said != null }
        assertEquals(false, said?.first)
        assertEquals("from another app", document.readText())
        assertTrue(vm.dirty)
    }

    @Test
    fun a_signed_book_asks_before_its_signature_is_removed() {
        val vm = open(signed = true)
        vm.setText(0, "a fox")
        save(vm)
        waitFor { vm.signatureAsked != null }
        assertNull(said)
        vm.signatureAsked!!(false)
        assertEquals(false, said?.first)
        assertEquals("as opened", document.readText())

        save(vm)
        waitFor { vm.signatureAsked != null }
        said = null
        vm.signatureAsked!!(true)
        waitFor { said != null }
        assertEquals(true, said?.first)
        assertTrue(document.readText().startsWith("a fox"))
    }

    @Test
    fun a_change_the_engine_refuses_is_said_and_changes_nothing() {
        val vm = open()
        book.refuse = BookException("Refused", "not there")
        vm.setText(0, "a fox")
        assertEquals("a cat", vm.currentBlocks[0].text)
        assertTrue(vm.problem != null)
        assertFalse(vm.dirty)
    }

    @Test
    fun aFileThatFailsToOpen_keepsItsName() {
        val file = temp.newFile("broken.epub")
        val vm = EpubEditorViewModel(
            RuntimeEnvironment.getApplication(),
            { throw BookException("Drm", "locked") },
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(file).toString())
        waitFor { !vm.loading }
        assertEquals("broken.epub", vm.fileName)
        assertTrue(vm.error != null)
    }
}
