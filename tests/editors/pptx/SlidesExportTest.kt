// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import dev.kern.R
import dev.kern.i18n.asString
import dev.kern.shared.io.DocumentTarget
import dev.kern.shared.io.FileDocumentTarget
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.PdfOptions
import dev.kern.slidesbridge.PrintLayout
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A deck exported as a PDF or as pictures, and copied for printing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesExportTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck

    @Before
    fun makeDocument() {
        document = temp.newFile("talk.pptx").apply { writeText("as it was") }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun opened(): SlidesEditorViewModel {
        val vm = SlidesEditorViewModel(
            app,
            { file, _ -> FakeSlidesDeck(file, listOf("One", "Two", "Three")).also { deck = it } },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return vm
    }

    private fun workingFiles(): List<String> =
        File(app.cacheDir, "slides").walk().filter { it.isFile }.map { it.name }.sorted().toList()

    /** A folder of real files that counts what was made in it. */
    private inner class Folder(val root: File) : ExportFolder {
        override fun existing() = root.listFiles().orEmpty().associate { it.name.lowercase() to FileDocumentTarget(it) }

        override fun create(name: String, mimeType: String): DocumentTarget {
            val file = File(root, name)
            check(file.createNewFile()) { "$name is already there" }
            return FileDocumentTarget(file)
        }
    }

    private fun contents(folder: File) = folder.listFiles().orEmpty().associate { it.name to it.readText() }

    @Test
    fun a_range_of_slides_is_read_as_a_print_dialog_writes_it() {
        assertEquals(listOf(0, 1, 2, 3, 4), slideIndices(" ", 5))
        assertEquals(listOf(0, 1, 2, 4), slideIndices("5, 1-3, 2", 5))
        for (wrong in listOf("0", "6", "3-1", "one", "1,", "1--2")) assertNull(wrong, slideIndices(wrong, 5))
    }

    @Test
    fun a_pdf_is_written_to_the_picked_file_and_nothing_is_left_behind() {
        val vm = opened()
        val target = temp.newFile("talk.pdf")
        val before = workingFiles()
        val options = PdfOptions(PrintLayout.HANDOUTS, perPage = 4, slides = listOf(256, 258), grey = true)
        vm.pendingExport = ExportChoice.Pdf(options)
        vm.export(Uri.fromFile(target))
        idle()
        assertEquals(listOf(options), deck.pdfExports)
        assertEquals("PDF of [256, 258]", target.readText())
        assertEquals(app.getString(R.string.slides_exported), vm.message!!.asString(app))
        assertEquals(before, workingFiles())
        assertFalse(vm.dirty)
    }

    @Test
    fun a_single_picture_goes_to_the_picked_file() {
        val vm = opened()
        val target = temp.newFile("talk-2.png")
        vm.pendingExport = ExportChoice.Pictures(listOf(257), PictureKind.PNG, 1920)
        vm.export(Uri.fromFile(target))
        idle()
        assertEquals("picture of 257 at 1920", target.readText())
    }

    @Test
    fun an_export_never_goes_over_the_open_presentation() {
        val vm = opened()
        vm.pendingExport = ExportChoice.Pdf(PdfOptions())
        vm.export(Uri.fromFile(document))
        idle()
        assertEquals("as it was", document.readText())
        assertEquals(emptyList<PdfOptions>(), deck.pdfExports)
    }

    @Test
    fun an_export_that_fails_says_why_and_writes_nothing() {
        val vm = opened()
        deck.exportFails = true
        val target = temp.newFile("talk.pdf")
        val before = workingFiles()
        vm.pendingExport = ExportChoice.Pdf(PdfOptions())
        vm.export(Uri.fromFile(target))
        idle()
        assertEquals("", target.readText())
        assertEquals("the disk is full", vm.message!!.asString(app))
        assertEquals(before, workingFiles())
    }

    @Test
    fun export_never_replaces_without_asking() {
        val vm = opened()
        val folder = temp.newFolder("out")
        File(folder, "Talk-2.png").writeText("mine")
        vm.pendingExport = ExportChoice.Pictures(listOf(256, 257, 258), PictureKind.PNG, 1280)
        vm.exportInto(Folder(folder))
        idle()
        assertEquals(1, vm.replaceQuestion!!.count)
        assertEquals(mapOf("Talk-2.png" to "mine"), contents(folder))
        vm.replaceQuestion!!.answer(false)
        idle()
        assertNull(vm.replaceQuestion)
        assertEquals(mapOf("Talk-2.png" to "mine"), contents(folder))

        vm.pendingExport = ExportChoice.Pictures(listOf(256, 257, 258), PictureKind.PNG, 1280)
        vm.exportInto(Folder(folder))
        idle()
        vm.replaceQuestion!!.answer(true)
        idle()
        assertEquals(
            mapOf(
                "talk-1.png" to "picture of 256 at 1280",
                "Talk-2.png" to "picture of 257 at 1280",
                "talk-3.png" to "picture of 258 at 1280",
            ),
            contents(folder),
        )
    }

    @Test
    fun cancelling_between_two_pictures_stops_the_export() {
        val vm = opened()
        val out = temp.newFolder("out")
        val folder = Folder(out)
        val cancelling = object : ExportFolder by folder {
            override fun create(name: String, mimeType: String) = folder.create(name, mimeType).also { vm.cancelExport() }
        }
        vm.pendingExport = ExportChoice.Pictures(listOf(256, 257, 258), PictureKind.PNG, 1280)
        vm.exportInto(cancelling)
        idle()
        assertEquals(1, contents(out).size)
        assertFalse(vm.exporting)
        assertNull(vm.message)
    }

    @Test
    fun pictures_of_no_slide_are_said_not_asked_a_place_for() {
        val vm = opened()
        vm.pendingExport = ExportChoice.Pictures(emptyList(), PictureKind.PNG, 1280)
        vm.exportInto(Folder(temp.newFolder("out")))
        idle()
        assertEquals(app.getString(R.string.slides_export_nothing), vm.message!!.asString(app))
    }

    @Test
    fun the_print_copy_is_deleted_after() {
        val vm = opened()
        val before = workingFiles()
        val out = ByteArrayOutputStream()
        vm.printCopy(PdfOptions(PrintLayout.NOTES))!!.writeTo(out)
        assertEquals("PDF of all", out.toString())
        assertEquals(PrintLayout.NOTES, deck.pdfExports.single().layout)
        assertEquals(before, workingFiles())

        deck.exportFails = true
        val copy = vm.printCopy(PdfOptions())
        assertNotNull(copy)
        assertThrows(IOException::class.java) { copy!!.writeTo(ByteArrayOutputStream()) }
        assertEquals(before, workingFiles())
    }
}
