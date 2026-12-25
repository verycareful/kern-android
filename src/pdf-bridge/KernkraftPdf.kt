// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.pdfbridge

import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kotlin side of the kernkraft native PDF engine. Each `nativeXxx` declaration is
 * bound by name to the `Java_dev_kern_pdfbridge_KernkraftPdf_nativeXxx` export of
 * `libkernkraft_jni.so`, built from the `kernkraft-jni` crate of
 * verycareful/kernkraft (see README.md in this folder).
 *
 * Every call is one JSON object in and one JSON object out. The answer carries
 * `"ok":true` and the call's fields, or `"ok":false` with `kind` and `message`.
 * These operations work on plain filesystem paths: the caller copies the picked
 * documents into the app cache and passes absolute paths. An output is a new file;
 * a path that already exists is refused rather than replaced.
 *
 * The library loads on first use. [available] reports whether it is bundled, so the
 * UI can say so when a build was made without it.
 */
object KernkraftPdf {

    /** Outcome of a bridge call: the output paths it made, or why it failed. */
    sealed interface Result {
        data class Success(val outputPaths: List<String>) : Result

        /** [kind] is the engine's error name (for example `WrongPassword`), when it gave one. */
        data class Failure(val message: UiText, val kind: String? = null) : Result
    }

    val available: Boolean by lazy {
        runCatching { System.loadLibrary(LIBRARY) }.isSuccess
    }

    /** Merges [sourcePaths], in order, into the new file [outputPath]. */
    fun merge(sourcePaths: List<String>, outputPath: String): Result {
        val sources = JSONArray()
        sourcePaths.forEach { sources.put(JSONObject().put("path", it)) }
        val request = JSONObject().put("sources", sources).put("out", outputPath)
        return call { nativeMerge(request.toString()) }
    }

    /** Writes the 1-based [pages] of [sourcePath], in that order, as the new file [outputPath]. */
    fun extract(sourcePath: String, pages: List<Int>, outputPath: String): Result {
        val request = JSONObject()
            .put("path", sourcePath)
            .put("pages", JSONArray(pages))
            .put("out", outputPath)
        return call { nativeExtract(request.toString()) }
    }

    /**
     * Writes [sourcePath] as the new, compacted file [outputPath]. The source is only read, and it need not open
     * for editing: a file whose cross-reference had to be rebuilt to be read comes out with one that is whole,
     * so the copy can be edited.
     */
    fun compactFile(sourcePath: String, outputPath: String): Result {
        val request = JSONObject().put("path", sourcePath).put("out", outputPath)
        return call { nativeCompactFile(request.toString()) }
    }

    /** Writes the new file [outputPath] of [pages] blank pages, each [width] by [height] points. */
    fun newDocument(width: Double, height: Double, pages: Int, outputPath: String): Result {
        val request = JSONObject().put("width", width).put("height", height).put("pages", pages).put("out", outputPath)
        return call { nativeNewDocument(request.toString()) }
    }

    /**
     * Hands the engine the font files [paths] for the text it sets in a face of its own and for fonts a
     * file leaves out. It applies to documents opened afterwards. Gives how many faces were indexed.
     */
    fun setSystemFonts(paths: List<String>): Int =
        callNative(Native.SetSystemFonts, JSONObject().put("paths", JSONArray(paths))).getInt("faces")

    private inline fun call(block: () -> String): Result {
        if (!available) return Result.Failure(notBundled())
        return runCatching { parseResult(block()) }
            .getOrElse { Result.Failure(it.uiReason(uiText(R.string.pdf_engine_call_failed))) }
    }

    /** Reads the engine's answer to a call that makes files: `paths` for several, `path` for one. */
    internal fun parseResult(json: String): Result {
        val answer = JSONObject(json)
        if (!answer.optBoolean("ok", false)) {
            val kind = answer.optString("kind").takeIf { it.isNotEmpty() }
            val message = answer.optString("message").takeIf { it.isNotEmpty() }
            return Result.Failure(engineText(message, kind), kind)
        }
        if (answer.has("path")) return Result.Success(listOf(answer.getString("path")))
        val paths = answer.optJSONArray("paths")
        return Result.Success(List(paths?.length() ?: 0) { paths!!.getString(it) })
    }

    /** The session natives, named as in [dispatch]. */
    internal enum class Native { Open, Close, Text, PageFonts, Search, Links, Annotations, Apply, Undo, Redo, AppendSince, ConfirmAppended, Compact, RenderSize, SetSystemFonts }

    /**
     * Sends [request] to [native] and returns the engine's answer, or throws a
     * [PdfEngineException] when it says `ok:false`, when the library is not bundled, or when the
     * answer is not JSON.
     */
    internal fun callNative(native: Native, request: JSONObject): JSONObject {
        if (!available) throw PdfEngineException(null, notBundled())
        val answer = try {
            JSONObject(dispatch(native, request.toString()))
        } catch (e: org.json.JSONException) {
            throw PdfEngineException(null, e.uiReason(uiText(R.string.pdf_engine_unreadable)))
        }
        return answerOrThrow(answer)
    }

    /**
     * Draws a page into [pixels], a direct buffer the size `RenderSize` answered for the same request,
     * as straight RGBA8 rows from the top. Throws like [callNative].
     */
    internal fun callRender(request: JSONObject, pixels: java.nio.ByteBuffer): JSONObject {
        if (!available) throw PdfEngineException(null, notBundled())
        val answer = try {
            JSONObject(nativeRender(request.toString(), pixels))
        } catch (e: org.json.JSONException) {
            throw PdfEngineException(null, e.uiReason(uiText(R.string.pdf_engine_unreadable)))
        }
        return answerOrThrow(answer)
    }

    internal fun answerOrThrow(answer: JSONObject): JSONObject {
        if (answer.optBoolean("ok", false)) return answer
        val kind = answer.optString("kind").takeIf { it.isNotEmpty() }
        val message = answer.optString("message").takeIf { it.isNotEmpty() }
        throw PdfEngineException(kind, engineText(message, kind))
    }

    /** The engine's own message as it wrote it, else its error name, else a sentence of Kern's. */
    private fun engineText(message: String?, kind: String?): UiText =
        (message ?: kind)?.let(::uiVerbatim) ?: uiText(R.string.pdf_engine_unknown_error)

    private fun notBundled(): UiText = uiText(R.string.pdf_engine_not_bundled, uiVerbatim(LIBRARY_FILE))

    private fun dispatch(native: Native, request: String): String = when (native) {
        Native.Open -> nativeOpen(request)
        Native.Close -> nativeClose(request)
        Native.Text -> nativeText(request)
        Native.PageFonts -> nativePageFonts(request)
        Native.Search -> nativeSearch(request)
        Native.Links -> nativeLinks(request)
        Native.Annotations -> nativeAnnotations(request)
        Native.Apply -> nativeApply(request)
        Native.Undo -> nativeUndo(request)
        Native.Redo -> nativeRedo(request)
        Native.AppendSince -> nativeAppendSince(request)
        Native.ConfirmAppended -> nativeConfirmAppended(request)
        Native.Compact -> nativeCompact(request)
        Native.RenderSize -> nativeRenderSize(request)
        Native.SetSystemFonts -> nativeSetSystemFonts(request)
    }

    @JvmStatic private external fun nativeMerge(request: String): String

    @JvmStatic private external fun nativeExtract(request: String): String

    @JvmStatic private external fun nativeNewDocument(request: String): String

    @JvmStatic private external fun nativeCompactFile(request: String): String

    @JvmStatic private external fun nativeOpen(request: String): String

    @JvmStatic private external fun nativeClose(request: String): String

    @JvmStatic private external fun nativeText(request: String): String

    @JvmStatic private external fun nativePageFonts(request: String): String

    @JvmStatic private external fun nativeSearch(request: String): String

    @JvmStatic private external fun nativeLinks(request: String): String

    @JvmStatic private external fun nativeAnnotations(request: String): String

    @JvmStatic private external fun nativeApply(request: String): String

    @JvmStatic private external fun nativeUndo(request: String): String

    @JvmStatic private external fun nativeRedo(request: String): String

    @JvmStatic private external fun nativeAppendSince(request: String): String

    @JvmStatic private external fun nativeConfirmAppended(request: String): String

    @JvmStatic private external fun nativeCompact(request: String): String

    @JvmStatic private external fun nativeRenderSize(request: String): String

    @JvmStatic private external fun nativeSetSystemFonts(request: String): String

    @JvmStatic private external fun nativeRender(request: String, pixels: java.nio.ByteBuffer): String

    private const val LIBRARY = "kernkraft_jni"
    private const val LIBRARY_FILE = "lib$LIBRARY.so"
}
