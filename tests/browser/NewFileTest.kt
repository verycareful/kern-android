// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.browser

import android.net.Uri
import android.os.Looper
import dev.kern.R
import dev.kern.editors.excel.ExcelDocument
import dev.kern.editors.excel.ExcelEditorViewModel
import dev.kern.editors.word.WordDocument
import dev.kern.editors.word.WordEditorViewModel
import dev.kern.i18n.uiText
import dev.kern.shared.DocumentFormat
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What Create puts on disk, and that a new Word or Excel file works in its editor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NewFileTest {

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var folder: File

    @Before
    fun makeFolder() {
        folder = File("build/tmp/new-file-test").absoluteFile.apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeFolder() {
        folder.deleteRecursively()
    }

    private fun create(kind: NewFileKind, typed: String, into: File = folder): NewFileResult =
        NewFile.create(kind, into, typed, { asset -> app.assets.open(asset).use { it.readBytes() } })

    private fun created(kind: NewFileKind, typed: String): NewFileResult.Created =
        create(kind, typed) as NewFileResult.Created

    private fun refusal(kind: NewFileKind, typed: String) = (create(kind, typed) as NewFileResult.Refused).reason

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
    }

    @Test
    fun blank_word_and_excel_open_edit_and_save() {
        val word = created(NewFileKind.WORD, "letter")
        assertEquals("letter.docx", word.file.name)
        assertEquals(DocumentFormat.WORD, word.format)

        val wordVm = WordEditorViewModel(app)
        wordVm.start(Uri.fromFile(word.file).toString())
        waitFor { !wordVm.loading }
        assertNull(wordVm.error)
        wordVm.setFocus(0)
        wordVm.onValueChange(0, androidx.compose.ui.text.input.TextFieldValue("Hello"))
        wordVm.setParagraphKind(WordDocument.Kind.HEADING1)
        var saved: Boolean? = null
        wordVm.save { ok, _ -> saved = ok }
        waitFor { saved != null }
        assertTrue(saved!!)
        val paragraph = WordDocument.read(word.file.readBytes()).blocks.first() as WordDocument.ParagraphBlock
        assertEquals("Hello", paragraph.text)
        assertEquals(WordDocument.Kind.HEADING1, paragraph.props.kind)

        val excel = created(NewFileKind.EXCEL, "budget")
        assertEquals("budget.xlsx", excel.file.name)
        val excelVm = ExcelEditorViewModel(app)
        excelVm.start(Uri.fromFile(excel.file).toString())
        waitFor { !excelVm.loading }
        assertNull(excelVm.error)
        excelVm.select(0, 0)
        excelVm.editSelected("42")
        var excelSaved: Boolean? = null
        excelVm.save { ok, _ -> excelSaved = ok }
        waitFor { excelSaved != null }
        assertTrue(excelSaved!!)
        assertEquals("42", ExcelDocument.read(excel.file.readBytes()).sheets[0].cell(0, 0))
    }

    @Test
    fun a_new_text_file_is_empty_and_keeps_the_ending_typed() {
        val plain = created(NewFileKind.TEXT, "notes")
        assertEquals("notes.txt", plain.file.name)
        assertEquals(0L, plain.file.length())
        assertEquals("main.rs", created(NewFileKind.TEXT, "main.rs").file.name)
        assertEquals(DocumentFormat.TEXT, created(NewFileKind.TEXT, ".gitignore").format)
        assertEquals(DocumentFormat.MARKDOWN, created(NewFileKind.TEXT, "readme.md").format)
    }

    @Test
    fun a_fixed_kind_gets_its_ending_once() {
        assertEquals("a.md", created(NewFileKind.MARKDOWN, "a").file.name)
        assertEquals("b.MD", created(NewFileKind.MARKDOWN, "b.MD").file.name)
        assertEquals("c.v2.csv", created(NewFileKind.CSV, "c.v2").file.name)
        assertEquals("d.md", created(NewFileKind.MARKDOWN, "  d.  ").file.name)
    }

    @Test
    fun a_taken_name_is_refused_and_the_file_there_is_left_as_it_was() {
        val there = File(folder, "notes.txt").apply { writeText("keep me") }
        assertEquals(uiText(R.string.create_error_taken), refusal(NewFileKind.TEXT, "notes"))
        assertArrayEquals("keep me".toByteArray(), there.readBytes())
        assertEquals(1, folder.listFiles()!!.size)
    }

    @Test
    fun a_name_that_cannot_be_a_file_is_refused() {
        assertEquals(uiText(R.string.create_error_empty), refusal(NewFileKind.TEXT, "   "))
        assertEquals(uiText(R.string.create_error_empty), refusal(NewFileKind.TEXT, ".."))
        assertEquals(uiText(R.string.create_error_slash), refusal(NewFileKind.TEXT, "a/b"))
        assertEquals(uiText(R.string.create_error_too_long), refusal(NewFileKind.TEXT, "x".repeat(300)))
        assertEquals(uiText(R.string.create_error_other_kind), refusal(NewFileKind.TEXT, "scan.pdf"))
        assertTrue(folder.listFiles()!!.isEmpty())
    }

    @Test
    fun nothing_is_left_behind_when_the_blank_file_cannot_be_read() {
        val result = NewFile.create(NewFileKind.WORD, folder, "letter", { throw java.io.IOException("asset gone") })
        assertTrue(result is NewFileResult.Refused)
        assertFalse(File(folder, "letter.docx").exists())
    }

    @Test
    fun a_missing_folder_is_made() {
        val result = create(NewFileKind.CSV, "t", into = File(folder, "Documents/new"))
        assertTrue(result is NewFileResult.Created)
    }

    @Test
    fun every_create_type_opens_after_creating() {
        for (kind in NewFileKind.entries) {
            val folder = File("build/tmp/new-file-every/${kind.name}").absoluteFile.apply { deleteRecursively(); mkdirs() }
            val made = NewFile.create(kind, folder, "one", { byteArrayOf(1) }) { byteArrayOf(2) }
            assertTrue(kind.name, made is NewFileResult.Created)
            val created = made as NewFileResult.Created
            // What opens it from the list is its name, so the name has to lead to the same editor.
            assertEquals(kind.name, created.format, DocumentFormat.resolve(null, created.file.name))
            folder.deleteRecursively()
        }
    }
}
