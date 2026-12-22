// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import dev.kern.markdownbridge.KernkraftMarkdown.CodeCheck
import dev.kern.markdownbridge.KernkraftMarkdown.CodeError
import dev.kern.markdownbridge.KernkraftMarkdown.CodeSpan
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a code file's questions send to kernkraft, and what a refusal does. */
class CodeDocumentTest {

    private val engine = FakeCodeEngine(
        colours = { text, from, to -> listOf(CodeSpan(from, to, text.substring(from, to))) },
        errors = { text -> listOf(CodeError(0, 0, missing = true, symbol = text)) },
    )
    private val document = CodeDocument("rust", engine)

    @Test
    fun everyQuestion_isAboutItsOwnText_andTheFileIsOpenedOnce() = runBlocking {
        val random = Random(1)
        val pieces = listOf("a", "bc", "\n", "\uD83D\uDE04", "\uD83D\uDE05", "\uD83C\uDF0D")
        var text = "fn main() {}\n"
        repeat(500) {
            val points = text.codePoints().toArray().map { String(Character.toChars(it)) }
            val at = random.nextInt(points.size + 1)
            val cut = random.nextInt(minOf(4, points.size - at + 1))
            val added = List(random.nextInt(3)) { pieces.random(random) }
            text = (points.take(at) + added + points.drop(at + cut)).joinToString("")
            assertEquals(listOf(CodeSpan(0, text.length, text)), document.highlight(text, 0, text.length))
            assertEquals(text, engine.text)
        }
        assertEquals(1, engine.opened)
    }

    @Test
    fun aRangePastTheText_isCutToIt() = runBlocking {
        assertEquals(listOf(CodeSpan(1, 3, "bc")), document.highlight("abc", 1, 90))
    }

    @Test
    fun aFileKernkraftNoLongerHas_isOpenedAgain() = runBlocking {
        document.highlight("abc", 0, 3)
        engine.forget()
        assertEquals(listOf(CodeSpan(0, 3, "abc")), document.highlight("abc", 0, 3))
        engine.forget()
        assertEquals(CodeCheck.Ok(listOf(CodeError(0, 0, missing = true, symbol = "abcd")), complete = true), document.check("abcd"))
        assertEquals(3, engine.opened)
    }

    @Test
    fun closed_theFileIsGone_andIsNotOpenedAgain() = runBlocking {
        document.highlight("abc", 0, 3)
        document.close()
        withTimeout(5_000) { while (engine.openFiles > 0) delay(5) }
        assertEquals(emptyList<CodeSpan>(), document.highlight("abcd", 0, 3))
        assertEquals(1, engine.opened)
    }

    @Test
    fun aChange_neverCutsASurrogatePair() {
        assertNull(CodeDocument.changeBetween("a", "a"))
        // The two emoji share their first char, and the last two share their second.
        assertEquals(CodeDocument.Change(1, 3, "\uD83D\uDE05"), CodeDocument.changeBetween("x\uD83D\uDE04", "x\uD83D\uDE05"))
        assertEquals(CodeDocument.Change(0, 2, "\uD83D\uDE04"), CodeDocument.changeBetween("\uD83C\uDE04y", "\uD83D\uDE04y"))
    }
}
