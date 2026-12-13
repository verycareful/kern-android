package dev.kern.editors.epub

import android.net.Uri
import android.os.Looper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What a save leaves in the file: open a book, edit it the way the text fields do, save, and
 * compare the chapter's source. Only what was edited may differ.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EpubEditorSaveTest {

    private lateinit var dir: File
    private val file get() = File(dir, "book.epub")

    @Before
    fun makeDir() {
        dir = File("build/tmp/epub-editor-save-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    // Fixtures and helpers

    private fun book(chapter: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
            entry("META-INF/container.xml", """<container><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>""".toByteArray())
            entry("content.opf", """<package><manifest><item id="c" href="$CHAPTER"/></manifest><spine><itemref idref="c"/></spine></package>""".toByteArray())
            entry(CHAPTER, chapter)
        }
        return out.toByteArray()
    }

    private fun chapterOf(epub: ByteArray): ByteArray = entryOf(epub, CHAPTER)

    private fun entryOf(epub: ByteArray, name: String): ByteArray {
        ZipInputStream(ByteArrayInputStream(epub)).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == name }
            return zip.readBytes()
        }
    }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
    }

    private fun open(chapter: ByteArray): EpubEditorViewModel {
        file.writeBytes(book(chapter))
        val vm = EpubEditorViewModel(RuntimeEnvironment.getApplication())
        vm.start(Uri.fromFile(file.absoluteFile).toString())
        waitFor { !vm.loading }
        assertNull(vm.error)
        return vm
    }

    private fun openBody(body: String) = open((HEAD + body + TAIL).toByteArray())

    private fun trySave(vm: EpubEditorViewModel): Boolean {
        var ok: Boolean? = null
        vm.save { success, _ -> ok = success }
        waitFor { ok != null }
        return ok!!
    }

    private fun save(vm: EpubEditorViewModel): ByteArray {
        assertTrue(trySave(vm))
        return chapterOf(file.readBytes())
    }

    private fun saveBody(vm: EpubEditorViewModel): String {
        val source = String(save(vm))
        assertTrue("the head changed: $source", source.startsWith(HEAD))
        assertTrue("the end changed: $source", source.endsWith(TAIL))
        return source.removePrefix(HEAD).removeSuffix(TAIL)
    }

    private fun EpubEditorViewModel.texts() = currentBlocks.map { blockText(it) }

    private fun EpubEditorViewModel.type(text: String, block: Int = 0) = editBlock(currentBlocks[block], text)

    /** Opens [body], checks that its first block reads [shown], types [typed] there, and expects [saved]. */
    private fun check(body: String, shown: String, typed: String, saved: String) {
        val vm = openBody(body)
        assertEquals(shown, vm.texts().first())
        vm.type(typed)
        assertEquals(saved, saveBody(vm))
    }

    // Inline markup

    @Test
    fun markup_around_an_edit_stays() = check(
        """<p class="x">See <a href="n.xhtml#1">the <em>note</em></a> and <span dir="rtl">שלום</span> here.</p>""",
        "See the note and שלום here.",
        "See the note and שלום there.",
        """<p class="x">See <a href="n.xhtml#1">the <em>note</em></a> and <span dir="rtl">שלום</span> there.</p>""",
    )

    @Test
    fun a_word_changed_inside_markup_stays_inside_it() = check(
        "<p>One <em>two</em> three</p>", "One two three", "One 222 three", "<p>One <em>222</em> three</p>",
    )

    @Test
    fun a_picture_and_an_anchor_in_the_paragraph_stay() = check(
        """<p><a id="p1"/>Before <img src="a.png" alt="A"/> after<!-- c --></p>""",
        "Before after",
        "Before and after",
        """<p><a id="p1"/>Before <img src="a.png" alt="A"/> and after<!-- c --></p>""",
    )

    @Test
    fun text_typed_after_a_link_or_a_note_reference_is_not_part_of_it() {
        check("""<p>Go <a href="x">there</a></p>""", "Go there", "Go there now", """<p>Go <a href="x">there</a> now</p>""")
        check(
            """<p>Word<sup><a href="#n1">1</a></sup></p>""", "Word1", "Word1 more",
            """<p>Word<sup><a href="#n1">1</a></sup> more</p>""",
        )
        check("""<p><a href="x">There</a> it is</p>""", "There it is", "So There it is", """<p>So <a href="x">There</a> it is</p>""")
    }

    @Test
    fun text_typed_after_emphasis_continues_it() =
        check("<p><em>One</em></p>", "One", "One two", "<p><em>One two</em></p>")

    @Test
    fun removed_text_leaves_the_rest() =
        check("<p>One <b>two</b> <i>three</i></p>", "One two three", "One three", "<p>One <b></b><i>three</i></p>")

    @Test
    fun a_word_typed_before_markup_that_starts_alike_stays_outside_it() =
        check("<p>a <em>tb</em></p>", "a tb", "a tc tb", "<p>a tc <em>tb</em></p>")

    /** Random edits in a paragraph with every kind of markup: the save reads as typed and drops no tag. */
    @Test
    fun any_edit_keeps_every_tag() {
        val paragraph = """<p>ab <a href="x">ba<em> a</em></a>b&amp;a<br/> b<sup><a href="#n">1</a></sup>""" +
            """<span dir="rtl"> ab&#160;</span><![CDATA[a<b]]> <img src="i"/> ba<!-- ab --></p>"""
        val source = (HEAD + paragraph + TAIL).toByteArray()
        val shown = EpubText.of(source).read().single().second
        val tags = Regex("<(?!br|!\\[CDATA)[^>]+>")
        fun plain(text: String) = text.filterNot { it.isWhitespace() || it == '\u00A0' }
        val random = Random(SEED)
        repeat(RANDOM_EDITS) {
            var text = shown
            repeat(random.nextInt(1, 4)) {
                val from = random.nextInt(text.length + 1)
                val to = random.nextInt(from, minOf(text.length, from + 6) + 1)
                val typed = (0 until random.nextInt(5)).map { "ab <&\n1é".random(random) }.joinToString("")
                text = text.replaceRange(from, to, typed)
            }
            val saved = EpubText.of(source).write(mapOf(0 to text))
            assertNotNull("no place for: $text", saved)
            assertEquals(plain(text), plain(EpubText.of(saved!!).read().single().second))
            val expected = tags.findAll(paragraph.replace("<![CDATA[a<b]]>", "")).map { it.value }.toList()
            val markup = String(saved).removePrefix(HEAD).removeSuffix(TAIL).replace(Regex("<!\\[CDATA\\[.*?]]>", RegexOption.DOT_MATCHES_ALL), "")
            assertEquals(text, expected, tags.findAll(markup).map { it.value }.toList())
            // Any XML parser must accept the result.
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(saved))
        }
    }

    // White space, breaks and entities

    @Test
    fun source_line_wraps_and_entities_stay() = check(
        "<p>\n  Caf&eacute;&nbsp;&amp; bar\n  is&#160;op&shy;en.\n</p>",
        "Café & bar is open.",
        "Café & bar is open!",
        "<p>\n  Caf&eacute;&nbsp;&amp; bar\n  is&#160;op&shy;en!\n</p>",
    )

    @Test
    fun a_line_break_shows_as_a_new_line_and_stays() = check(
        "<p>One<br/>\n  two</p>", "One\ntwo", "One\ntwo three", "<p>One<br/>\n  two three</p>",
    )

    @Test
    fun a_new_line_is_saved_as_a_line_break() =
        check("<p>One two</p>", "One two", "One\ntwo", "<p>One<br/>two</p>")

    @Test
    fun a_removed_line_break_joins_the_lines() =
        check("<p>One <br/>\n  two</p>", "One\ntwo", "Onetwo", "<p>Onetwo</p>")

    @Test
    fun a_space_split_by_a_tag_is_one_space() {
        check("<p>One <em> two</em></p>", "One two", "Onetwo", "<p>One<em>two</em></p>")
        check("<p>One <em> two</em></p>", "One two", "One xtwo", "<p>One <em> xtwo</em></p>")
    }

    @Test
    fun typed_markup_characters_are_text() {
        check("<p>a</p>", "a", "a <b> & c", "<p>a &lt;b&gt; &amp; c</p>")
        check("<p><![CDATA[a < b]]></p>", "a < b", "a < b & c", "<p><![CDATA[a < b]]> &amp; c<![CDATA[]]></p>")
    }

    @Test
    fun characters_outside_the_basic_plane_stay_whole() =
        check("<p>\uD83D\uDE00 &#x1F600;</p>", "\uD83D\uDE00 \uD83D\uDE00", "\uD83D\uDE01 \uD83D\uDE00", "<p>\uD83D\uDE01 &#x1F600;</p>")

    @Test
    fun a_control_character_is_not_written() = check("<p>a</p>", "a", "a\u0001b", "<p>ab</p>")

    // Blocks in blocks

    @Test
    fun a_list_item_keeps_the_list_inside_it() {
        val body = "<ul><li>Fruit<ul><li>Apple</li><li>Pear</li></ul></li></ul>"
        val vm = openBody(body)
        assertEquals(listOf("Fruit", "Apple", "Pear"), vm.texts())
        vm.type("Fruits", 0)
        vm.type("Plum", 2)
        assertEquals("<ul><li>Fruits<ul><li>Apple</li><li>Plum</li></ul></li></ul>", saveBody(vm))
    }

    @Test
    fun a_paragraph_in_a_list_item_shows_once() {
        val vm = openBody("<ul><li><p>One</p></li></ul>")
        assertEquals(listOf("One"), vm.texts())
        vm.type("One two")
        assertEquals("<ul><li><p>One two</p></li></ul>", saveBody(vm))
    }

    // The rest of the chapter

    @Test
    fun an_untouched_paragraph_and_the_head_keep_their_source() {
        val rest = "<p  class='q' >A&#8212;b<br />c</p>\r\n<svg viewBox=\"0 0 1 1\"><path d=\"M0 0\"/></svg><a id=\"e\"/><div/>"
        check("<p>x</p>$rest", "x", "y", "<p>y</p>$rest")
    }

    @Test
    fun a_chapter_with_an_empty_title_element_is_read() {
        val vm = open("<html><head><title/></head><body><p>Text</p></body></html>".toByteArray())
        assertEquals(listOf("Text"), vm.texts())
    }

    @Test
    fun a_long_chapter_is_edited_at_the_right_place() {
        val before = (1..5000).joinToString("") { "<p>Paragraph <em>$it</em> &amp; é \uD83D\uDE00</p>\r\n" }
        val vm = openBody("$before<p>Last <b>one</b></p>")
        vm.type("Last 1ne", 5000)
        assertEquals("$before<p>Last <b>1ne</b></p>", saveBody(vm))
    }

    @Test
    fun a_letter_typed_into_any_block_of_the_sample_book_is_all_that_changes() {
        val sample = File("sample-files/kern-sample.epub").readBytes()
        val chapters = EpubDocument.read(sample).chapters
        assertTrue(chapters.sumOf { it.blocks.size } > 0)
        chapters.forEachIndexed { index, chapter ->
            val before = String(entryOf(sample, chapter.path))
            for (block in chapter.blocks) {
                val saved = EpubDocument.applyEditsAndSerialize(sample, mapOf((index to block.index) to block.text + "\u2603"))
                val after = String(entryOf(saved, chapter.path))
                assertEquals(before.length + 1, after.length)
                assertEquals(before, after.replace("\u2603", ""))
            }
        }
    }

    // Encodings

    @Test
    fun a_chapter_keeps_its_encoding() {
        for ((name, bom) in listOf("UTF-8" to "\uFEFF", "UTF-16LE" to "\uFEFF", "UTF-16BE" to "\uFEFF", "windows-1252" to "")) {
            val charset = Charset.forName(name)
            val declared = name.removeSuffix("LE").removeSuffix("BE")
            fun source(text: String) =
                (bom + """<?xml version="1.0" encoding="$declared"?><html><body><p>$text</p></body></html>""").toByteArray(charset)
            val vm = open(source("é one"))
            assertEquals(name, listOf("é one"), vm.texts())
            vm.type("é two")
            assertArrayEquals(name, source("é two"), save(vm))
        }
    }

    @Test
    fun a_letter_the_encoding_lacks_is_written_as_a_reference() {
        val head = """<?xml version="1.0" encoding="ISO-8859-1"?><html><body><p>"""
        val vm = open("${head}a</p></body></html>".toByteArray(Charsets.ISO_8859_1))
        vm.type("aש")
        assertEquals("${head}a&#x5e9;</p></body></html>", String(save(vm), Charsets.ISO_8859_1))
    }

    @Test
    fun a_chapter_whose_bytes_cannot_be_kept_is_not_saved() {
        val vm = open("<html><body><p>a</p><p>".toByteArray() + 0xE9.toByte() + "</p></body></html>".toByteArray())
        val before = file.readBytes()
        vm.type("b")
        assertFalse(trySave(vm))
        assertArrayEquals(before, file.readBytes())
        assertTrue(vm.dirty)
    }

    // Saving more than once

    @Test
    fun a_second_save_keeps_the_first() {
        val vm = openBody("<p>One</p><p>Two</p>")
        vm.type("One more", 0)
        save(vm)
        assertFalse(vm.dirty)
        assertEquals(listOf("One more", "Two"), vm.texts())
        vm.type("Two more", 1)
        assertTrue(vm.dirty)
        assertEquals("<p>One more</p><p>Two more</p>", saveBody(vm))
    }

    @Test
    fun going_back_to_the_opened_text_after_a_save_is_a_change() {
        val vm = openBody("<p>One <em>two</em></p>")
        vm.type("")
        assertEquals("<p><em></em></p>", saveBody(vm))
        vm.type("One two")
        assertTrue(vm.dirty)
        assertEquals("<p>One <em>two</em></p>", saveBody(vm))
        assertFalse(vm.dirty)
    }

    @Test
    fun text_typed_while_a_save_runs_is_still_unsaved() {
        val vm = openBody("<p>One</p>")
        vm.type("One two")
        var ok: Boolean? = null
        vm.save { success, _ -> ok = success }
        vm.type("One two three")
        waitFor { ok != null }
        assertTrue(vm.dirty)
        assertEquals("One two three", vm.texts().single())
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 5L
        const val SEED = 20261208
        const val RANDOM_EDITS = 3000
        const val CHAPTER = "ch.xhtml"
        const val HEAD = "<?xml version='1.0' encoding='utf-8'?>\n<!DOCTYPE html>\n" +
            "<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\">" +
            "<head><title>c</title><link rel=\"stylesheet\" href=\"s.css\"/></head>\n<body epub:type=\"bodymatter\">"
        const val TAIL = "</body>\n</html>\n"
    }
}
