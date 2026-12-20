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
}
