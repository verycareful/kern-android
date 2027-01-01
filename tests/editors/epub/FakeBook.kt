// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.epub

import dev.kern.epubbridge.Block
import dev.kern.epubbridge.BlockKind
import dev.kern.epubbridge.Book
import dev.kern.epubbridge.BookCaret
import dev.kern.epubbridge.BookChange
import dev.kern.epubbridge.BookDetails
import dev.kern.epubbridge.BookEdit
import dev.kern.epubbridge.BookException
import dev.kern.epubbridge.BookSpan
import dev.kern.epubbridge.Chapter
import dev.kern.epubbridge.Run
import dev.kern.epubbridge.RunStyle
import dev.kern.epubbridge.SaveOutcome
import java.io.File

/** A book held in memory, which saves its blocks' texts into its working [file], one a line. */
class FakeBook(
    private val file: File,
    content: List<Pair<String, List<Block>>> = listOf("One" to listOf(Block(BlockKind.PARAGRAPH, "text"))),
    var signed: Boolean = false,
) : Book {
    private var chapters = content.mapIndexed { i, (title, _) -> Chapter("c$i", title, "chapter$i.xhtml") }
    private var added = content.size
    private var texts: Map<String, List<Block>> = content.mapIndexed { i, (_, blocks) -> "c$i" to blocks }.toMap()
    private val done = ArrayList<Map<String, List<Block>>>()
    private val undone = ArrayList<Map<String, List<Block>>>()
    private var saved = texts

    /** Every change asked for, in order. */
    val edits = ArrayList<BookEdit>()
    var replaced = 0
        private set
    var refuse: BookException? = null
    var closed = false
        private set

    override val opened = BookDetails("A Book", chapters, rightToLeft = null)

    override fun blocks(chapter: String): List<Block> = texts.getValue(chapter)

    override fun picture(entry: String): ByteArray = ByteArray(0)

    private fun step(chapters: List<String>, caret: BookCaret? = null, change: (MutableMap<String, List<Block>>) -> Unit): BookChange {
        refuse?.let { throw it }
        val next = texts.toMutableMap().also(change)
        done.add(texts)
        undone.clear()
        texts = next
        return state(chapters, caret)
    }

    private fun state(chapters: List<String>, caret: BookCaret? = null) = BookChange(
        chapters = chapters,
        caret = caret,
        canUndo = done.isNotEmpty(),
        canRedo = undone.isNotEmpty(),
        modified = texts != saved,
    )

    private fun MutableMap<String, List<Block>>.set(chapter: String, at: Int, vararg with: Block) {
        this[chapter] = getValue(chapter).toMutableList().also { list ->
            list.removeAt(at)
            list.addAll(at, with.toList())
        }
    }

    private fun Block.withText(text: String) = copy(text = text, runs = listOf(Run(text)))

    override fun edit(edit: BookEdit): BookChange {
        edits.add(edit)
        return when (edit) {
            is BookEdit.SetText -> step(listOf(edit.chapter)) {
                it.set(edit.chapter, edit.block, blocks(edit.chapter)[edit.block].withText(edit.text))
            }
            is BookEdit.Split -> step(listOf(edit.chapter), BookCaret(edit.block + 1, 0)) {
                val old = blocks(edit.chapter)[edit.block]
                it.set(edit.chapter, edit.block, old.withText(old.text.take(edit.at)), old.withText(old.text.drop(edit.at)))
            }
            is BookEdit.Join -> {
                val before = blocks(edit.chapter)[edit.block - 1]
                val joined = before.withText(before.text + blocks(edit.chapter)[edit.block].text)
                step(listOf(edit.chapter), BookCaret(edit.block - 1, before.text.length)) {
                    it.set(edit.chapter, edit.block, joined)
                    it[edit.chapter] = it.getValue(edit.chapter).filterIndexed { i, _ -> i != edit.block - 1 }
                }
            }
            is BookEdit.Format -> step(listOf(edit.span.chapter)) {
                val old = blocks(edit.span.chapter)[edit.span.block]
                val middle = Run(old.text.substring(edit.span.from, edit.span.to), bold = edit.style == RunStyle.BOLD && edit.on)
                val runs = listOf(Run(old.text.take(edit.span.from)), middle, Run(old.text.drop(edit.span.to)))
                it.set(edit.span.chapter, edit.span.block, old.copy(runs = runs.filter { run -> run.text.isNotEmpty() }))
            }
            is BookEdit.SetKind -> step(listOf(edit.chapter)) {
                val kind = if (edit.level == null) BlockKind.PARAGRAPH else BlockKind.HEADING
                it.set(edit.chapter, edit.block, blocks(edit.chapter)[edit.block].copy(kind = kind, level = edit.level))
            }
            is BookEdit.AddChapter -> {
                val id = "c${added++}"
                texts = texts + (id to listOf(Block(BlockKind.PARAGRAPH, "")))
                restructure(chapters.toMutableList().apply { add(edit.at, Chapter(id, edit.title)) }, listOf(id))
            }
            is BookEdit.RenameChapter -> restructure(
                chapters.map { if (it.id == edit.chapter) it.copy(title = edit.title) else it },
                listOf(edit.chapter),
            )
            is BookEdit.MoveChapter -> restructure(
                chapters.toMutableList().apply { add(edit.to, removeAt(indexOfFirst { it.id == edit.chapter })) },
                listOf(edit.chapter),
            )
            is BookEdit.DeleteChapter -> restructure(chapters.filter { it.id != edit.chapter }, emptyList())
        }
    }

    private fun restructure(list: List<Chapter>, changed: List<String>): BookChange {
        refuse?.let { throw it }
        chapters = list
        return state(changed).copy(chapterList = list, modified = true)
    }

    override fun replace(spans: List<BookSpan>, with: String): BookChange {
        replaced++
        return step(spans.map { it.chapter }.distinct()) { map ->
            spans.groupBy { it.chapter to it.block }.forEach { (place, found) ->
                var text = map.getValue(place.first)[place.second].text
                found.sortedByDescending { it.from }.forEach { text = text.replaceRange(it.from, it.to, with) }
                map.set(place.first, place.second, map.getValue(place.first)[place.second].withText(text))
            }
        }
    }

    override fun undo(): BookChange {
        val changed = chapters.map { it.id }.filter { done.isNotEmpty() && done.last()[it] != texts[it] }
        if (done.isNotEmpty()) {
            undone.add(texts)
            texts = done.removeAt(done.lastIndex)
        }
        return state(changed)
    }

    override fun redo(): BookChange {
        val changed = chapters.map { it.id }.filter { undone.isNotEmpty() && undone.last()[it] != texts[it] }
        if (undone.isNotEmpty()) {
            done.add(texts)
            texts = undone.removeAt(undone.lastIndex)
        }
        return state(changed)
    }

    override fun save(copyTo: String?, acceptUnsigned: Boolean): SaveOutcome {
        refuse?.let { throw it }
        if (signed && !acceptUnsigned) return SaveOutcome.REMOVES_SIGNATURE
        val out = chapters.flatMap { texts.getValue(it.id) }.joinToString("\n") { it.text }
        (copyTo?.let(::File) ?: file).writeText(out)
        if (copyTo == null) saved = texts
        return SaveOutcome.SAVED
    }

    override fun close() {
        closed = true
    }
}

/** A chapter of paragraphs. */
fun chapterOf(title: String, vararg texts: String): Pair<String, List<Block>> =
    title to texts.map { Block(BlockKind.PARAGRAPH, it) }
