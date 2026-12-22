// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.markdownbridge

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** kernkraft's Markdown on a device or emulator: the library loads and renders a document beside its image. */
@RunWith(AndroidJUnit4::class)
class KernkraftMarkdownInstrumentedTest {

    private lateinit var dir: File

    @Before
    fun makeDir() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        dir = File(cache, "kernkraft-markdown-instrumented").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    @Test
    fun a_document_renders_with_its_flags_and_problems() {
        assertTrue("libkernkraft_jni.so is not bundled", KernkraftMarkdown.available)
        val source = "# Title\n\n\$x^2\$\n\n![gone](gone.png)\n"
        val result = KernkraftMarkdown.render(source, dir)
        assertTrue(result.toString(), result is KernkraftMarkdown.Result.Ok)
        val rendered = (result as KernkraftMarkdown.Result.Ok).rendered
        assertTrue(rendered.body, rendered.body.contains("<h1"))
        assertTrue(rendered.hasMath)
        assertEquals(listOf("image_missing"), rendered.problems.map { it.kind })
        assertEquals(5..5, rendered.problems.single().lines)
    }

    @Test
    fun a_folder_that_is_gone_is_an_io_failure() {
        val result = KernkraftMarkdown.render("text\n", File(dir, "gone"))
        assertEquals("Io", (result as KernkraftMarkdown.Result.Failed).kind)
    }

    @Test
    fun broken_json_gives_its_error_where_it_is() {
        // The second comma, after an emoji (two chars in a String) and an accented letter.
        val text = "[\"\uD83D\uDE04\u00E9\",,1]"
        val errors = (KernkraftMarkdown.check("json", text) as KernkraftMarkdown.Check.Ok).errors
        assertEquals(1, errors.size)
        assertEquals(7 to 8, errors.single().from to errors.single().to)
        assertTrue(errors.single().message.isNotEmpty())
        assertEquals(KernkraftMarkdown.Check.Ok(emptyList()), KernkraftMarkdown.check("toml", "a = 1\n"))
    }

    @Test
    fun spans_come_from_the_previews_parser() {
        val spans = KernkraftMarkdown.sourceSpans("# Title\n\n**bold**\n")
        assertTrue(spans.toString(), spans.any { it.kind == "heading" && it.start == 0 })
        assertTrue(spans.toString(), spans.any { it.kind == "strong" && it.start == 9 && it.end == 17 })
    }

    @Test
    fun an_open_code_file_is_coloured_and_checked_as_it_is_edited() {
        val handle = KernkraftMarkdown.codeOpen("rust", "fn main() {}\n")!!
        val spans = KernkraftMarkdown.codeHighlight(handle, 0, 0, 13)!!
        assertTrue(spans.toString(), spans.any { it.start == 0 && it.end == 2 && it.kind == "keyword" })
        // An emoji is two chars in a String, and the text after it is still found.
        val revision = KernkraftMarkdown.codeEdit(handle, 0, 0, 0, "// \uD83D\uDE04\n")!!
        assertEquals(1L, revision)
        val moved = KernkraftMarkdown.codeHighlight(handle, revision, 6, 19)!!
        assertTrue(moved.toString(), moved.any { it.start == 6 && it.end == 8 && it.kind == "keyword" })
        assertEquals(KernkraftMarkdown.CodeCheck.Ok(emptyList(), complete = true), KernkraftMarkdown.codeCheck(handle, revision))
        assertEquals("a revision the file is not at is refused", null, KernkraftMarkdown.codeHighlight(handle, 0, 0, 5))
        KernkraftMarkdown.codeClose(handle)
        assertEquals(null, KernkraftMarkdown.codeHighlight(handle, revision, 0, 5))
    }
}
