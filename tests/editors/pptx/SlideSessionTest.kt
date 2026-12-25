// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.i18n.UiTextIOException
import dev.kern.shared.io.DocumentTarget
import dev.kern.shared.io.FileDocumentTarget
import java.io.File
import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The working copy of a deck: written back only over what was read, and kept while a save has not reached it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlideSessionTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var document: File
    private lateinit var root: File

    /** A document whose writes can be made to stop after a few bytes. */
    private class Flaky(private val file: File) : FileDocumentTarget(file) {
        var failing = false

        override fun openTruncate(): OutputStream {
            if (!failing) return super.openTruncate()
            val out = super.openTruncate()
            return object : OutputStream() {
                override fun write(b: Int) {
                    out.write(b)
                    out.close()
                    throw IOException("full")
                }
            }
        }
    }

    @Before
    fun make() {
        document = temp.newFile("talk.pptx").apply { writeText("first") }
        root = temp.newFolder("slides")
    }

    private fun open(target: DocumentTarget = FileDocumentTarget(document), name: String = "talk.PPTM") =
        SlideSession.open(root, target, name)

    @Test
    fun the_copy_keeps_the_kind_of_the_deck() {
        val session = open()
        assertEquals("deck.pptm", session.file.name)
        assertEquals("first", session.file.readText())
        session.close()
        assertFalse(session.file.exists())
        open(name = "no ending").run {
            assertEquals("deck.pptx", file.name)
            close()
        }
    }

    @Test
    fun a_save_that_stops_part_way_keeps_the_copy_and_can_be_made_again() {
        val target = Flaky(document)
        val session = open(target)
        session.file.writeText("edited")
        target.failing = true
        assertThrows(IOException::class.java) { session.writeBack() }
        assertTrue(session.unwritten)
        target.failing = false
        session.writeBack()
        assertEquals("edited", document.readText())
        assertFalse(session.unwritten)
    }

    @Test
    fun a_refused_save_stays_refused_and_its_copy_outlives_the_screen() {
        val session = open()
        session.file.writeText("edited")
        document.writeText("theirs")
        assertThrows(UiTextIOException::class.java) { session.writeBack() }
        assertThrows(UiTextIOException::class.java) { session.writeBack() }
        assertEquals("theirs", document.readText())
        session.close()
        assertTrue(session.file.exists())
        // Another deck opened later does not clear it away.
        open().close()
        assertEquals("edited", session.file.readText())
    }

    @Test
    fun folders_left_behind_are_cleared_when_the_next_deck_opens() {
        val left = File(root, "left-behind").apply { mkdirs() }
        File(left, "deck.pptx").writeText("x")
        open().close()
        assertFalse(left.exists())
    }
}
