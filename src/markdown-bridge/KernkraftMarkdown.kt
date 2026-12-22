// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.markdownbridge

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Kotlin side of kernkraft's Markdown, in the same `libkernkraft_jni.so` as the PDF engine
 * (see README.md in this folder). [render] turns a document into the body of the preview page
 * that kernkraft's bundle shows, Kern Desktop's page too, so both apps show one rendering.
 * [check] finds the syntax errors of JSON, TOML, YAML and XML text, as Kern Desktop does, and
 * [sourceSpans] finds the Markdown syntax the editor colours, with the preview's own parser.
 * [codeLanguage] names a code file's language. [codeOpen] keeps such a file open in kernkraft,
 * [codeEdit] passes on each change to it, and [codeHighlight] and [codeCheck] give the colours of
 * a part of it and its syntax errors, the same answers Kern Desktop gets.
 *
 * Each `nativeXxx` declaration is bound by name to the
 * `Java_dev_kern_markdownbridge_KernkraftMarkdown_nativeXxx` export: one JSON request in, one
 * JSON answer out, with `"ok":true` and the answer's fields or `"ok":false`, `kind` and
 * `message`. Nothing here throws: a missing library, a library too old for a call, and an
 * answer that cannot be read are each a result of their own.
 */
object KernkraftMarkdown {

    /** What [render] gives. */
    sealed interface Result {
        data class Ok(val rendered: Rendered) : Result

        /** The engine refused: [kind] is its error name (for example `Io`), [message] in English. */
        data class Failed(val kind: String, val message: String) : Result

        /** The build has no native library, or one without this call. */
        object EngineMissing : Result
    }

    /**
     * A rendered document: the HTML [body] of the preview page, which of the page's scripts it
     * needs, and what in it cannot be shown as written.
     */
    data class Rendered(
        val body: String,
        val hasMath: Boolean,
        val hasCode: Boolean,
        val hasMermaid: Boolean,
        val problems: List<Problem>,
    )

    /**
     * Something the preview cannot show as written: on source [lines] (1-based, inclusive), of
     * [kind] (`image_missing`, `image_too_large`, `image_type`, `image_remote`,
     * `link_missing_file`, `link_missing_heading`, `front_matter`, or `other` for one this app
     * does not know), with an English [message].
     */
    data class Problem(val lines: IntRange, val kind: String, val message: String)

    /** Whether the native library is bundled and loads. */
    val available: Boolean by lazy {
        runCatching { System.loadLibrary(LIBRARY) }.isSuccess
    }

    /**
     * Renders [source]. Relative images and links are read from [baseDir], the folder the
     * document is in; with none (a document shared from another app), they are reported
     * missing.
     */
    fun render(source: String, baseDir: File?): Result {
        if (!available) return Result.EngineMissing
        val request = JSONObject()
            .put("source", source)
            .put("baseDir", baseDir?.absolutePath ?: JSONObject.NULL)
        val answer = runCatching { nativeRender(request.toString()) }
            .getOrElse { return Result.EngineMissing }
        return parseRender(answer)
    }

    /** The result of a render answer; an answer that cannot be read is [Result.Failed]. */
    internal fun parseRender(answer: String): Result = runCatching {
        val json = JSONObject(answer)
        if (!json.optBoolean("ok", false)) return failure(json)
        val list = json.getJSONArray("problems")
        val problems = (0 until list.length()).map { i ->
            val p = list.getJSONObject(i)
            val lines = p.getJSONArray("lines")
            Problem(lines.getInt(0)..lines.getInt(1), p.getString("kind"), p.getString("message"))
        }
        Result.Ok(
            Rendered(
                body = json.getString("body"),
                hasMath = json.getBoolean("hasMath"),
                hasCode = json.getBoolean("hasCode"),
                hasMermaid = json.getBoolean("hasMermaid"),
                problems = problems,
            ),
        )
    }.getOrElse { Result.Failed(UNREADABLE, it.message ?: it.javaClass.simpleName) }

    private fun failure(json: JSONObject): Result.Failed {
        val kind = json.optString("kind").ifEmpty { UNREADABLE }
        return Result.Failed(kind, json.optString("message").ifEmpty { kind })
    }

    /** What [check] gives. */
    sealed interface Check {
        /** The text was read; no [errors] means it is valid. */
        data class Ok(val errors: List<SyntaxError>) : Check

        /** The engine refused: [kind] is its error name, [message] in English. */
        data class Failed(val kind: String, val message: String) : Check

        /** The build has no native library, or one without this call. */
        object EngineMissing : Check
    }

    /** Where the text is not valid: chars [from] to [to] (UTF-16, as a String counts), with an English [message]. */
    data class SyntaxError(val from: Int, val to: Int, val message: String)

    /** The formats [check] reads, by the name kernkraft takes. */
    val syntaxFormats = setOf("json", "toml", "yaml", "xml")

    /** Checks [text] as [format], one of [syntaxFormats]. */
    fun check(format: String, text: String): Check {
        if (!available) return Check.EngineMissing
        val request = JSONObject().put("format", format).put("text", text)
        val answer = runCatching { nativeSyntaxCheck(request.toString()) }
            .getOrElse { return Check.EngineMissing }
        return parseCheck(answer)
    }

    /** The result of a check answer; an answer that cannot be read is [Check.Failed]. */
    internal fun parseCheck(answer: String): Check = runCatching {
        val json = JSONObject(answer)
        if (!json.optBoolean("ok", false)) return failure(json).let { Check.Failed(it.kind, it.message) }
        val list = json.getJSONArray("diagnostics")
        Check.Ok(
            (0 until list.length()).map { i ->
                val d = list.getJSONObject(i)
                SyntaxError(d.getInt("from"), d.getInt("to"), d.getString("message"))
            },
        )
    }.getOrElse { Check.Failed(UNREADABLE, it.message ?: it.javaClass.simpleName) }

    /**
     * A stretch of Markdown syntax in a source, chars [start] to [end] (UTF-16, as a String
     * counts), for the editor's colours: [kind] is `heading`, `strong`, `emphasis`,
     * `strikethrough`, `code`, `code_block`, `quote`, `list_marker`, `link`, `image`, `url`,
     * `rule`, `math`, `html` or `front_matter`, or another name a later kernkraft adds.
     */
    data class SourceSpan(val start: Int, val end: Int, val kind: String)

    /**
     * The syntax of [source] as the preview's own parser reads it, in source order; none when
     * the library is missing or the answer cannot be read, which leaves the text uncoloured.
     */
    fun sourceSpans(source: String): List<SourceSpan> {
        if (!available) return emptyList()
        val request = JSONObject().put("source", source)
        val answer = runCatching { nativeSourceSpans(request.toString()) }.getOrElse { return emptyList() }
        return parseSpans(answer)
    }

    internal fun parseSpans(answer: String): List<SourceSpan> = runCatching {
        val json = JSONObject(answer)
        if (!json.optBoolean("ok", false)) return emptyList()
        val list = json.getJSONArray("spans")
        (0 until list.length()).map { i ->
            val span = list.getJSONObject(i)
            SourceSpan(span.getInt("start"), span.getInt("end"), span.getString("kind"))
        }
    }.getOrElse { emptyList() }

    /**
     * A code file's language as kernkraft names it: the stable [id] the code calls take, the
     * [name] people know it by, and the [syntaxFormat] [check] takes for it (one of
     * [syntaxFormats]), or null when [codeCheck] is the check to use.
     */
    data class CodeLanguage(val id: String, val name: String, val syntaxFormat: String?)

    /**
     * The language of the file named [name] (a display name or a path; only the name is read),
     * else by its [mime] type; null for a file with none, or when the library is missing.
     */
    fun codeLanguage(name: String, mime: String? = null): CodeLanguage? {
        if (!available) return null
        val request = JSONObject().put("path", name).put("mime", mime ?: JSONObject.NULL)
        val answer = runCatching { nativeCodeLanguage(request.toString()) }.getOrElse { return null }
        return parseLanguage(answer)
    }

    internal fun parseLanguage(answer: String): CodeLanguage? = runCatching {
        val json = JSONObject(answer)
        if (!json.optBoolean("ok", false)) return null
        val language = json.optJSONObject("language") ?: return null
        CodeLanguage(
            language.getString("id"),
            language.getString("name"),
            language.optString("syntax_format").takeUnless { language.isNull("syntax_format") || it.isEmpty() },
        )
    }.getOrElse { null }

    /**
     * A coloured stretch of code, chars [start] to [end] (UTF-16, as a String counts), in one of
     * kernkraft's classes: `keyword`, `string`, `comment`, `number`, `constant`, `function`,
     * `type`, `variable`, `property`, `attribute`, `tag`, `operator`, `punctuation`, `escape`,
     * `regex`, `heading`, `link`, `emphasis`, `strong` or `invalid`.
     */
    data class CodeSpan(val start: Int, val end: Int, val kind: String)

    /**
     * Opens [text], a file in kernkraft's language [language], and gives the handle the calls
     * below take, at revision 0; null when the library is missing or refuses. It stays open, and
     * in memory, until [codeClose].
     */
    fun codeOpen(language: String, text: String): Long? {
        if (!available) return null
        val request = JSONObject().put("language", language).put("text", text)
        return answered { nativeCodeOpen(request.toString()) }?.let { parseNumber(it, "handle") }
    }

    /**
     * Replaces chars [from] to [to] of the file [handle], as it is at [revision], with [text],
     * and gives the new revision; null when refused, which leaves the file as it was.
     */
    fun codeEdit(handle: Long, revision: Long, from: Int, to: Int, text: String): Long? {
        if (!available) return null
        val change = JSONObject().put("from", from).put("to", to).put("text", text)
        val request = JSONObject().put("handle", handle).put("revision", revision).put("changes", JSONArray().put(change))
        return answered { nativeCodeEdit(request.toString()) }?.let { parseNumber(it, "revision") }
    }

    /**
     * The colours of the file [handle] at [revision] that touch chars [from] to [to], each cut
     * to that range, in order; null when refused or the answer cannot be read.
     */
    fun codeHighlight(handle: Long, revision: Long, from: Int, to: Int): List<CodeSpan>? {
        if (!available) return null
        val request = JSONObject().put("handle", handle).put("revision", revision).put("from", from).put("to", to)
        return answered { nativeCodeHighlight(request.toString()) }?.let(::parseCodeSpans)
    }

    /** Closes the file [handle]. */
    fun codeClose(handle: Long) {
        if (available) answered { nativeCodeClose(JSONObject().put("handle", handle).toString()) }
    }

    /** The answer of a call, or null when the library has no such call. */
    private fun answered(call: () -> String): String? = runCatching(call).getOrNull()

    internal fun parseNumber(answer: String, field: String): Long? = runCatching {
        JSONObject(answer).takeIf { it.optBoolean("ok", false) }?.getLong(field)
    }.getOrNull()

    internal fun parseCodeSpans(answer: String): List<CodeSpan>? = runCatching {
        val json = JSONObject(answer)
        if (!json.optBoolean("ok", false)) return null
        val list = json.getJSONArray("spans")
        (0 until list.length()).map { i ->
            val span = list.getJSONObject(i)
            CodeSpan(span.getInt("start"), span.getInt("end"), span.getString("class"))
        }
    }.getOrNull()

    /**
     * A syntax error kernkraft found in code, chars [from] to [to] (UTF-16; equal where a symbol
     * is missing): [missing] says whether [symbol] is missing there or unexpected. The app words
     * the message.
     */
    data class CodeError(val from: Int, val to: Int, val missing: Boolean, val symbol: String)

    /** What [codeCheck] gives. */
    sealed interface CodeCheck {
        /**
         * The text was read; no [errors] means none were found, but only in the part read when it
         * is not [complete]: kernkraft ran out of time, or the text is too long for it.
         */
        data class Ok(val errors: List<CodeError>, val complete: Boolean) : CodeCheck

        /** The engine refused: [kind] is its error name, [message] in English. */
        data class Failed(val kind: String, val message: String) : CodeCheck

        /** The build has no native library, or one without this call. */
        object EngineMissing : CodeCheck
    }

    /** The syntax errors of the file [handle] at [revision]. */
    fun codeCheck(handle: Long, revision: Long): CodeCheck {
        if (!available) return CodeCheck.EngineMissing
        val request = JSONObject().put("handle", handle).put("revision", revision)
        val answer = answered { nativeCodeCheck(request.toString()) } ?: return CodeCheck.EngineMissing
        return parseCodeCheck(answer)
    }

    internal fun parseCodeCheck(answer: String): CodeCheck = runCatching {
        val json = JSONObject(answer)
        if (!json.optBoolean("ok", false)) {
            return failure(json).let { CodeCheck.Failed(it.kind, it.message) }
        }
        val list = json.getJSONArray("errors")
        CodeCheck.Ok(
            (0 until list.length()).map { i ->
                val e = list.getJSONObject(i)
                CodeError(e.getInt("from"), e.getInt("to"), e.getString("kind") == "missing", e.getString("symbol"))
            },
            complete = json.getBoolean("complete"),
        )
    }.getOrElse { CodeCheck.Failed(UNREADABLE, it.message ?: it.javaClass.simpleName) }

    /** The kind of a failure that is the answer's own: it could not be read. */
    internal const val UNREADABLE = "unreadable"

    private const val LIBRARY = "kernkraft_jni"

    @JvmStatic private external fun nativeRender(request: String): String

    @JvmStatic private external fun nativeSyntaxCheck(request: String): String

    @JvmStatic private external fun nativeSourceSpans(request: String): String

    @JvmStatic private external fun nativeCodeLanguage(request: String): String

    @JvmStatic private external fun nativeCodeOpen(request: String): String

    @JvmStatic private external fun nativeCodeEdit(request: String): String

    @JvmStatic private external fun nativeCodeClose(request: String): String

    @JvmStatic private external fun nativeCodeHighlight(request: String): String

    @JvmStatic private external fun nativeCodeCheck(request: String): String
}
