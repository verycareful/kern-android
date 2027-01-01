// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.epubbridge

/** A chapter of a book. [id] names it through every change. */
data class Chapter(val id: String, val title: String, val path: String = "")

/** A line of the book's own contents. [level] is how deep it is nested, from 0; [chapter] is null where it names none. */
data class ContentsEntry(val title: String, val chapter: String?, val anchor: String?, val level: Int)

enum class BlockKind { HEADING, PARAGRAPH, LIST_ITEM, QUOTE, PREFORMATTED, TABLE_CELL, PICTURE, RULE }

/** The looks a run of text can be given from the editor. [wire] is the engine's name for each. */
enum class RunStyle(val wire: String) { BOLD("bold"), ITALIC("italic"), UNDERLINE("underline"), STRIKE("strike") }

/** A stretch of a block's text that looks one way. [link] is the address it goes to, as the book writes it. */
data class Run(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val superscript: Boolean = false,
    val subscript: Boolean = false,
    val code: Boolean = false,
    val link: String? = null,
) {
    fun has(style: RunStyle): Boolean = when (style) {
        RunStyle.BOLD -> bold
        RunStyle.ITALIC -> italic
        RunStyle.UNDERLINE -> underline
        RunStyle.STRIKE -> strike
    }
}

/** A list item's place: how deep its list is, from 0, and whether it is numbered. */
data class ListPlace(val level: Int, val ordered: Boolean)

/** A table cell's place. Blocks of one table have the same [table]. */
data class CellPlace(val table: Int, val row: Int, val column: Int, val header: Boolean)

/** A picture in the book, fetched by its [entry]. */
data class BookPicture(val entry: String, val alt: String)

/**
 * One block of a chapter, named by its place in the chapter's list. Places in [text] are UTF-16 code units, as
 * Kotlin counts them.
 */
data class Block(
    val kind: BlockKind,
    val text: String,
    val runs: List<Run> = listOf(Run(text)),
    /** A heading's level, 1 to 6. */
    val level: Int? = null,
    /** Whether the book says it reads from right to left, or null when its text decides. */
    val rightToLeft: Boolean? = null,
    val list: ListPlace? = null,
    val quote: Boolean = false,
    val cell: CellPlace? = null,
    val picture: BookPicture? = null,
    /** The ids in the block that a link can name. */
    val anchors: List<String> = emptyList(),
) {
    /** Whether the block holds text that can be typed in. */
    val typed: Boolean get() = kind != BlockKind.PICTURE && kind != BlockKind.RULE
}

/** A stretch of one block's text. */
data class BookSpan(val chapter: String, val block: Int, val from: Int, val to: Int)

/** Where the caret goes after a change. */
data class BookCaret(val block: Int, val offset: Int)

/** One change to a book. */
sealed interface BookEdit {
    data class SetText(val chapter: String, val block: Int, val text: String) : BookEdit
    data class Format(val span: BookSpan, val style: RunStyle, val on: Boolean) : BookEdit

    /** Enter: the block ends at [at] and a new one starts with the rest. */
    data class Split(val chapter: String, val block: Int, val at: Int) : BookEdit

    /** Backspace at a block's start: its text joins the block before. */
    data class Join(val chapter: String, val block: Int) : BookEdit

    /** A heading of [level], or a paragraph without one. */
    data class SetKind(val chapter: String, val block: Int, val level: Int?) : BookEdit

    /** A new empty chapter called [title], to be the chapter at [at]. */
    data class AddChapter(val at: Int, val title: String) : BookEdit
    data class RenameChapter(val chapter: String, val title: String) : BookEdit

    /** The chapter becomes the one at [to]. */
    data class MoveChapter(val chapter: String, val to: Int) : BookEdit
    data class DeleteChapter(val chapter: String) : BookEdit
}

/** What a change left: which chapters to read again, the caret, and where the book stands. */
data class BookChange(
    val chapters: List<String>,
    val caret: BookCaret? = null,
    /** The chapters in their new order, when chapters were added, removed, moved or renamed. */
    val chapterList: List<Chapter>? = null,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val modified: Boolean,
    /** The contents, when the change gave them anew. */
    val contents: List<ContentsEntry>? = null,
)

/** What a book is when opened. */
data class BookDetails(
    val title: String,
    val chapters: List<Chapter>,
    /** Whether the next page is to the left, or null when the book does not say. */
    val rightToLeft: Boolean?,
    /** The language the book says it is in, or empty. */
    val language: String = "",
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val modified: Boolean = false,
    val contents: List<ContentsEntry> = emptyList(),
)

/** One open book. A failed call throws [BookException] and changes nothing. */
interface Book {
    val opened: BookDetails

    fun blocks(chapter: String): List<Block>

    /** The bytes of the picture at [entry]. */
    fun picture(entry: String): ByteArray

    fun edit(edit: BookEdit): BookChange
    fun undo(): BookChange
    fun redo(): BookChange

    /** Puts [with] in place of every one of [spans], as one step. */
    fun replace(spans: List<BookSpan>, with: String): BookChange

    /**
     * Saves over the book's file, or writes a copy to [copyTo]. Nothing is written while the answer is that saving
     * [removes the signature][acceptUnsigned] and that was not accepted.
     */
    fun save(copyTo: String? = null, acceptUnsigned: Boolean = false): SaveOutcome

    fun close()
}

enum class SaveOutcome { SAVED, REMOVES_SIGNATURE }

/** The engine's refusal: [kind] is its name for the error. */
class BookException(val kind: String, message: String) : Exception(message)
