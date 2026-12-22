// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.markdownbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** How kernkraft's Markdown answers become [KernkraftMarkdown.Result]. Robolectric supplies org.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KernkraftMarkdownTest {

    @Test
    fun an_ok_answer_gives_the_body_the_flags_and_the_problems() {
        val result = KernkraftMarkdown.parseRender(
            """{"ok":true,"body":"<h1>T</h1>","hasMath":true,"hasCode":false,"hasMermaid":true,
               "problems":[{"lines":[3,4],"kind":"image_missing","message":"x.png was not found"}]}""",
        )
        assertEquals(
            KernkraftMarkdown.Result.Ok(
                KernkraftMarkdown.Rendered(
                    body = "<h1>T</h1>",
                    hasMath = true,
                    hasCode = false,
                    hasMermaid = true,
                    problems = listOf(KernkraftMarkdown.Problem(3..4, "image_missing", "x.png was not found")),
                ),
            ),
            result,
        )
    }

    @Test
    fun a_failure_answer_gives_its_kind_and_message() {
        val result = KernkraftMarkdown.parseRender("""{"ok":false,"kind":"Io","message":"no such folder"}""")
        assertEquals(KernkraftMarkdown.Result.Failed("Io", "no such folder"), result)
    }

    @Test
    fun a_failure_without_a_message_falls_back_to_its_kind() {
        assertEquals(
            KernkraftMarkdown.Result.Failed("Panic", "Panic"),
            KernkraftMarkdown.parseRender("""{"ok":false,"kind":"Panic"}"""),
        )
    }

    @Test
    fun a_malformed_answer_is_failed_and_never_thrown() {
        for (answer in listOf("not json", "{}", """{"ok":true}""", """{"ok":true,"body":"b","problems":[{}]}""")) {
            val result = KernkraftMarkdown.parseRender(answer)
            assertTrue(answer, result is KernkraftMarkdown.Result.Failed)
        }
    }

    @Test
    fun missing_engine_is_said() {
        // The JVM has no libkernkraft_jni.so: rendering says so instead of throwing.
        assertEquals(false, KernkraftMarkdown.available)
        assertEquals(KernkraftMarkdown.Result.EngineMissing, KernkraftMarkdown.render("# T\n", File("/tmp")))
        assertEquals(KernkraftMarkdown.Result.EngineMissing, KernkraftMarkdown.render("# T\n", null))
    }

    @Test
    fun a_check_answer_gives_each_error_with_its_place() {
        assertEquals(
            KernkraftMarkdown.Check.Ok(listOf(KernkraftMarkdown.SyntaxError(7, 8, "expected a value"))),
            KernkraftMarkdown.parseCheck("""{"ok":true,"diagnostics":[{"from":7,"to":8,"message":"expected a value"}]}"""),
        )
        assertEquals(KernkraftMarkdown.Check.Ok(emptyList()), KernkraftMarkdown.parseCheck("""{"ok":true,"diagnostics":[]}"""))
    }

    @Test
    fun a_check_failure_or_a_malformed_answer_is_failed_and_never_thrown() {
        assertEquals(
            KernkraftMarkdown.Check.Failed("BadRequest", "format is not json"),
            KernkraftMarkdown.parseCheck("""{"ok":false,"kind":"BadRequest","message":"format is not json"}"""),
        )
        for (answer in listOf("not json", """{"ok":true}""", """{"ok":true,"diagnostics":[{"from":1}]}""")) {
            val result = KernkraftMarkdown.parseCheck(answer)
            assertTrue(answer, result is KernkraftMarkdown.Check.Failed && result.kind == KernkraftMarkdown.UNREADABLE)
        }
    }

    @Test
    fun a_check_without_the_engine_says_so() {
        assertEquals(KernkraftMarkdown.Check.EngineMissing, KernkraftMarkdown.check("json", "{"))
    }

    @Test
    fun a_spans_answer_gives_each_stretch_of_syntax() {
        assertEquals(
            listOf(KernkraftMarkdown.SourceSpan(0, 3, "heading"), KernkraftMarkdown.SourceSpan(4, 9, "strong")),
            KernkraftMarkdown.parseSpans(
                """{"ok":true,"spans":[{"start":0,"end":3,"kind":"heading"},{"start":4,"end":9,"kind":"strong"}]}""",
            ),
        )
    }

    @Test
    fun a_spans_failure_or_a_malformed_answer_leaves_the_text_plain() {
        for (answer in listOf("not json", """{"ok":false,"kind":"Panic"}""", """{"ok":true,"spans":[{"start":1}]}""")) {
            assertEquals(answer, emptyList<KernkraftMarkdown.SourceSpan>(), KernkraftMarkdown.parseSpans(answer))
        }
        assertEquals(emptyList<KernkraftMarkdown.SourceSpan>(), KernkraftMarkdown.sourceSpans("# T"))
    }

    @Test
    fun a_language_answer_gives_the_id_the_name_and_the_check_format() {
        assertEquals(
            KernkraftMarkdown.CodeLanguage("rust", "Rust", null),
            KernkraftMarkdown.parseLanguage(
                """{"ok":true,"language":{"id":"rust","name":"Rust","syntax_format":null}}""",
            ),
        )
        assertEquals(
            KernkraftMarkdown.CodeLanguage("toml", "TOML", "toml"),
            KernkraftMarkdown.parseLanguage(
                """{"ok":true,"language":{"id":"toml","name":"TOML","syntax_format":"toml"}}""",
            ),
        )
        for (answer in listOf("""{"ok":true,"language":null}""", """{"ok":false}""", "not json")) {
            assertEquals(answer, null, KernkraftMarkdown.parseLanguage(answer))
        }
        assertEquals(null, KernkraftMarkdown.codeLanguage("main.rs"))
    }

    @Test
    fun a_highlight_answer_gives_each_coloured_stretch() {
        assertEquals(
            listOf(KernkraftMarkdown.CodeSpan(0, 2, "keyword"), KernkraftMarkdown.CodeSpan(3, 4, "function")),
            KernkraftMarkdown.parseCodeSpans(
                """{"ok":true,"spans":[{"start":0,"end":2,"class":"keyword"},{"start":3,"end":4,"class":"function"}]}""",
            ),
        )
        assertEquals(null, KernkraftMarkdown.parseCodeSpans("""{"ok":false,"kind":"WrongRevision","message":"x"}"""))
        assertEquals(null, KernkraftMarkdown.codeHighlight(1, 0, 0, 4))
    }

    @Test
    fun an_open_and_an_edit_answer_give_their_number_and_a_refusal_gives_none() {
        assertEquals(7L, KernkraftMarkdown.parseNumber("""{"ok":true,"handle":7,"revision":0}""", "handle"))
        assertEquals(3L, KernkraftMarkdown.parseNumber("""{"ok":true,"revision":3}""", "revision"))
        for (answer in listOf("""{"ok":false,"kind":"BadChange","message":"x"}""", """{"ok":true}""", "not json")) {
            assertEquals(answer, null, KernkraftMarkdown.parseNumber(answer, "revision"))
        }
        assertEquals(null, KernkraftMarkdown.codeOpen("rust", "fn"))
        assertEquals(null, KernkraftMarkdown.codeEdit(1, 0, 0, 0, "a"))
    }

    @Test
    fun a_code_check_answer_gives_each_error_with_its_kind_and_symbol() {
        assertEquals(
            KernkraftMarkdown.CodeCheck.Ok(
                listOf(
                    KernkraftMarkdown.CodeError(21, 21, missing = true, symbol = ";"),
                    KernkraftMarkdown.CodeError(30, 33, missing = false, symbol = "let"),
                ),
                complete = false,
            ),
            KernkraftMarkdown.parseCodeCheck(
                """{"ok":true,"errors":[{"from":21,"to":21,"kind":"missing","symbol":";"},
                   {"from":30,"to":33,"kind":"unexpected","symbol":"let"}],"complete":false}""",
            ),
        )
        assertEquals(
            KernkraftMarkdown.CodeCheck.Failed("BadRequest", "not a code language: x"),
            KernkraftMarkdown.parseCodeCheck("""{"ok":false,"kind":"BadRequest","message":"not a code language: x"}"""),
        )
        // An answer that does not say whether it is complete cannot be taken for a text without errors.
        assertTrue(KernkraftMarkdown.parseCodeCheck("""{"ok":true,"errors":[]}""") is KernkraftMarkdown.CodeCheck.Failed)
        assertTrue(KernkraftMarkdown.parseCodeCheck("not json") is KernkraftMarkdown.CodeCheck.Failed)
        assertEquals(KernkraftMarkdown.CodeCheck.EngineMissing, KernkraftMarkdown.codeCheck(1, 0))
    }
}
