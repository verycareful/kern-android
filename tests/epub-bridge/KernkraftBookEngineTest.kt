// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.epubbridge

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The bridge against the engine itself. Skipped where the library is not on `java.library.path`: build it for this
 * machine with `cargo build -p kernkraft-jni --release` in kernkraft and add its folder to the path.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KernkraftBookEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun sample(): File {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftEpub.available)
        return File("sample-files/kern-sample.epub").copyTo(File(temp.root, "book.epub"))
    }

    @Test
    fun typing_splitting_and_formatting_are_saved_and_read_again() {
        val file = sample()
        val book = KernkraftBook.open(file.path)
        val chapter = book.opened.chapters.first { c -> book.blocks(c.id).any { it.kind == BlockKind.PARAGRAPH } }.id
        val before = book.blocks(chapter)
        val at = before.indexOfFirst { it.kind == BlockKind.PARAGRAPH }
        try {
            // A letter outside the basic plane is two of Kotlin's code units.
            book.edit(BookEdit.SetText(chapter, at, "ab\uD83D\uDE00cd"))
            book.edit(BookEdit.Format(BookSpan(chapter, at, 4, 6), RunStyle.BOLD, true))
            val split = book.edit(BookEdit.Split(chapter, at, 4))
            assertEquals(BookCaret(at + 1, 0), split.caret)
            assertEquals(listOf("ab\uD83D\uDE00", "cd"), book.blocks(chapter).subList(at, at + 2).map { it.text })
            assertTrue(book.blocks(chapter)[at + 1].runs.all { it.bold })
            assertEquals(BookCaret(at, 4), book.edit(BookEdit.Join(chapter, at + 1)).caret)
            book.edit(BookEdit.SetKind(chapter, at, 2))
            assertEquals(2, book.blocks(chapter)[at].level)
            book.replace(listOf(BookSpan(chapter, at, 0, 2)), "xy")
            book.undo()
            assertTrue(book.redo().modified)
            assertEquals(SaveOutcome.SAVED, book.save())
        } finally {
            book.close()
        }
        val again = KernkraftBook.open(file.path)
        try {
            val saved = again.blocks(chapter)[at]
            assertEquals("xy\uD83D\uDE00cd", saved.text)
            assertEquals(BlockKind.HEADING, saved.kind)
            assertEquals(before.size, again.blocks(chapter).size)
        } finally {
            again.close()
        }
    }

    @Test
    fun the_books_contents_name_its_chapters_and_each_has_a_path() {
        val book = KernkraftBook.open(sample().path)
        try {
            val chapters = book.opened.chapters
            // The navigation page is a chapter of this book too, and lists only the others.
            assertEquals(chapters.map { it.id } - "nav", book.opened.contents.map { it.chapter })
            assertEquals(listOf(0, 0, 0), book.opened.contents.map { it.level })
            assertTrue(chapters.all { it.path.endsWith(".xhtml") })
        } finally {
            book.close()
        }
    }

    @Test
    fun a_save_changes_only_what_was_typed() {
        assumeTrue(KernkraftEpub.available)
        fun chapter(end: String) = "<?xml version='1.0' encoding='utf-8'?>\n<html><head><title/></head><body>" +
            "<p>Caf&eacute; <a href=\"x\"><em>link</em></a><br/>\n$end</p></body></html>"
        val file = temp.newFile("small.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            val entries = mapOf(
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="b.opf"/></rootfiles></container>""",
                "b.opf" to """<package><metadata/><manifest><item id="c" href="ch.xhtml"/></manifest><spine><itemref idref="c"/></spine></package>""",
                "ch.xhtml" to chapter("there"),
            )
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        val book = KernkraftBook.open(file.path)
        try {
            val id = book.opened.chapters.single().id
            book.edit(BookEdit.SetText(id, 0, book.blocks(id)[0].text + " now"))
            assertEquals(SaveOutcome.SAVED, book.save())
        } finally {
            book.close()
        }
        val saved = ZipFile(file).use { it.getInputStream(it.getEntry("ch.xhtml")).readBytes().decodeToString() }
        assertEquals(chapter("there now"), saved)
    }

    @Test
    fun a_new_book_opens_and_its_chapters_change() {
        assumeTrue(KernkraftEpub.available)
        val file = File(temp.root, "new.epub")
        KernkraftBook.create(file.path, "Title", "", "en-IN", "Chapter 1")
        val book = KernkraftBook.open(file.path)
        try {
            assertEquals("Title", book.opened.title)
            val first = book.opened.chapters.single()
            assertEquals("Chapter 1", first.title)
            val added = book.edit(BookEdit.AddChapter(1, "Two")).chapterList!!
            assertEquals(listOf("Chapter 1", "Two"), added.map { it.title })
            book.edit(BookEdit.RenameChapter(added[1].id, "Second"))
            val moved = book.edit(BookEdit.MoveChapter(added[1].id, 0)).chapterList!!
            assertEquals(listOf("Second", "Chapter 1"), moved.map { it.title })
            val left = book.edit(BookEdit.DeleteChapter(first.id)).chapterList!!
            assertEquals(listOf("Second"), left.map { it.title })
            book.undo()
            assertEquals(SaveOutcome.SAVED, book.save())
        } finally {
            book.close()
        }
    }

    @Test
    fun a_refusal_is_named() {
        assumeTrue(KernkraftEpub.available)
        val file = temp.newFile("broken.epub").apply { writeText("not a book") }
        val refused = assertThrows(BookException::class.java) { KernkraftBook.open(file.path) }
        assertTrue(refused.kind, refused.kind == "NotABook" || refused.kind == "Archive")
    }
}
