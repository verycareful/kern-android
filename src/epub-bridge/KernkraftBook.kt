// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.epubbridge

import java.nio.ByteBuffer
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A book open in the engine. */
class KernkraftBook private constructor(private val handle: Long, override val opened: BookDetails) : Book {

    override fun blocks(chapter: String): List<Block> =
        call(KernkraftEpub::nativeBlocks, request().put("chapter", chapter)).getJSONArray("blocks").objects(::block)

    override fun picture(entry: String): ByteArray {
        val request = request().put("entry", entry)
        val length = call(KernkraftEpub::nativeImageInfo, request).getInt("length")
        val buffer = ByteBuffer.allocateDirect(length)
        answer(KernkraftEpub.nativeImage(request.toString(), buffer))
        return ByteArray(length).also { buffer.get(it) }
    }

    override fun edit(edit: BookEdit): BookChange = change(KernkraftEpub::nativeEdit, request().put("op", wire(edit)))

    override fun undo(): BookChange = change(KernkraftEpub::nativeUndo, request())

    override fun redo(): BookChange = change(KernkraftEpub::nativeRedo, request())

    override fun replace(spans: List<BookSpan>, with: String): BookChange {
        val matches = JSONArray()
        spans.forEach {
            matches.put(JSONObject().put("chapter", it.chapter).put("block", it.block).put("from", it.from).put("to", it.to))
        }
        return change(KernkraftEpub::nativeReplace, request().put("matches", matches).put("with", with))
    }

    override fun save(copyTo: String?, acceptUnsigned: Boolean): SaveOutcome {
        val request = request()
        if (copyTo != null) request.put("path", copyTo).put("copy", true).put("replace", true)
        if (acceptUnsigned) request.put("accepted", JSONArray().put(REMOVES_SIGNATURE))
        val saved = call(KernkraftEpub::nativeSave, request).getBoolean("saved")
        return if (saved) SaveOutcome.SAVED else SaveOutcome.REMOVES_SIGNATURE
    }

    override fun close() {
        call(KernkraftEpub::nativeClose, request())
    }

    private fun request() = JSONObject().put("handle", handle)

    private fun change(native: (String) -> String, request: JSONObject): BookChange {
        val answer = call(native, request)
        return BookChange(
            chapters = answer.getJSONArray("chapters").let { array -> List(array.length()) { array.getString(it) } },
            caret = answer.optJSONObject("caret")?.let { BookCaret(it.getInt("block"), it.getInt("offset")) },
            chapterList = answer.optJSONArray("chapterList")?.objects(::chapter),
            canUndo = answer.getBoolean("canUndo"),
            canRedo = answer.getBoolean("canRedo"),
            modified = answer.getBoolean("modified"),
            contents = answer.optJSONArray("contents")?.objects(::entry),
        )
    }

    companion object {
        private const val REMOVES_SIGNATURE = "removesSignature"

        fun open(path: String): KernkraftBook = opened(call(KernkraftEpub::nativeOpen, JSONObject().put("path", path)))

        /** Writes a new book of one empty chapter at [path], where there is no file. */
        fun create(path: String, title: String, author: String, language: String, chapterTitle: String) {
            val request = JSONObject()
                .put("path", path)
                .put("title", title)
                .put("author", author)
                .put("language", language)
                .put("chapterTitle", chapterTitle)
            opened(call(KernkraftEpub::nativeCreate, request)).close()
        }

        private fun opened(answer: JSONObject): KernkraftBook = KernkraftBook(
            answer.getLong("handle"),
            BookDetails(
                title = answer.getString("title"),
                chapters = answer.getJSONArray("chapters").objects(::chapter),
                rightToLeft = answer.flag("rightToLeft"),
                language = if (answer.isNull("language")) "" else answer.getString("language"),
                canUndo = answer.getBoolean("canUndo"),
                canRedo = answer.getBoolean("canRedo"),
                modified = answer.getBoolean("modified"),
                contents = answer.optJSONArray("contents")?.objects(::entry).orEmpty(),
            ),
        )

        private fun chapter(json: JSONObject) = Chapter(json.getString("id"), json.getString("title"), json.optString("path"))

        private fun entry(json: JSONObject) = ContentsEntry(
            title = json.getString("title"),
            chapter = if (json.isNull("chapter")) null else json.getString("chapter"),
            anchor = if (json.isNull("anchor")) null else json.getString("anchor"),
            level = json.getInt("level"),
        )

        internal fun block(json: JSONObject): Block {
            val kind = when (val name = json.getString("kind")) {
                "heading" -> BlockKind.HEADING
                "paragraph" -> BlockKind.PARAGRAPH
                "listItem" -> BlockKind.LIST_ITEM
                "quote" -> BlockKind.QUOTE
                "preformatted" -> BlockKind.PREFORMATTED
                "tableCell" -> BlockKind.TABLE_CELL
                "picture" -> BlockKind.PICTURE
                "rule" -> BlockKind.RULE
                else -> throw BookException(UNREADABLE, name)
            }
            return Block(
                kind = kind,
                text = json.getString("text"),
                runs = json.getJSONArray("runs").objects(::run),
                level = if (json.isNull("level")) null else json.getInt("level"),
                rightToLeft = json.flag("rtl"),
                list = json.optJSONObject("list")?.let { ListPlace(it.getInt("level"), it.getBoolean("ordered")) },
                quote = json.getBoolean("quote"),
                cell = json.optJSONObject("cell")?.let {
                    CellPlace(it.getInt("table"), it.getInt("row"), it.getInt("column"), it.getBoolean("header"))
                },
                picture = json.optJSONObject("picture")?.let { BookPicture(it.getString("entry"), it.optString("alt")) },
                anchors = json.optJSONArray("anchors")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty(),
            )
        }

        private fun run(json: JSONObject) = Run(
            text = json.getString("text"),
            bold = json.getBoolean("bold"),
            italic = json.getBoolean("italic"),
            underline = json.getBoolean("underline"),
            strike = json.getBoolean("strike"),
            superscript = json.getBoolean("superscript"),
            subscript = json.getBoolean("subscript"),
            code = json.getBoolean("code"),
            link = if (json.isNull("link")) null else json.getString("link"),
        )

        internal fun wire(edit: BookEdit): JSONObject = when (edit) {
            is BookEdit.SetText -> op("setText", edit.chapter).put("block", edit.block).put("text", edit.text)
            is BookEdit.Format -> op("format", edit.span.chapter)
                .put("block", edit.span.block)
                .put("from", edit.span.from)
                .put("to", edit.span.to)
                .put("style", edit.style.wire)
                .put("on", edit.on)
            is BookEdit.Split -> op("split", edit.chapter).put("block", edit.block).put("at", edit.at)
            is BookEdit.Join -> op("join", edit.chapter).put("block", edit.block)
            is BookEdit.SetKind -> op("setKind", edit.chapter).put("block", edit.block).apply {
                edit.level?.let { put("heading", it) }
            }
            is BookEdit.AddChapter -> JSONObject().put("type", "addChapter").put("at", edit.at).put("title", edit.title)
            is BookEdit.RenameChapter -> op("renameChapter", edit.chapter).put("title", edit.title)
            is BookEdit.MoveChapter -> op("moveChapter", edit.chapter).put("to", edit.to)
            is BookEdit.DeleteChapter -> op("deleteChapter", edit.chapter)
        }

        private fun op(type: String, chapter: String) = JSONObject().put("type", type).put("chapter", chapter)

        /** The engine's name for an answer that cannot be read. */
        private const val UNREADABLE = "Unreadable"

        private fun call(native: (String) -> String, request: JSONObject): JSONObject = answer(native(request.toString()))

        private fun answer(text: String): JSONObject {
            val answer = try {
                JSONObject(text)
            } catch (e: JSONException) {
                throw BookException(UNREADABLE, e.message.orEmpty())
            }
            if (!answer.optBoolean("ok", false)) {
                val kind = answer.optString("kind")
                throw BookException(kind, answer.optString("message").ifEmpty { kind })
            }
            return answer
        }

        private fun JSONObject.flag(name: String): Boolean? = if (isNull(name)) null else getBoolean(name)

        private fun <T> JSONArray.objects(read: (JSONObject) -> T): List<T> = List(length()) { read(getJSONObject(it)) }
    }
}
