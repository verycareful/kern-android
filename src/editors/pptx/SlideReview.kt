// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.shared.settings.KernSettings
import dev.kern.slidesbridge.CommentOp
import dev.kern.slidesbridge.CommentThreads
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException

/** What the text in the comment field is for. */
sealed interface CommentDraft {
    data object New : CommentDraft

    data class Reply(val comment: String, val to: String) : CommentDraft

    /** Rewrites a comment or a reply. */
    data class Rewrite(val comment: String) : CommentDraft
}

/** The comments of the shown slide. A comment or reply carries the name kept in settings, asked for on first use. */
class SlideReview internal constructor(
    private val settings: KernSettings,
    private val deck: () -> SlidesDeck?,
    private val slide: () -> Int?,
    private val change: (List<SlideEdit>) -> Boolean,
    private val report: (SlidesException) -> Unit,
) {
    var draft by mutableStateOf<CommentDraft>(CommentDraft.New)
        private set
    var text by mutableStateOf("")

    /** Whether the name is being asked for, before the written comment can be added. */
    var askingName by mutableStateOf(false)
        private set

    val author: String get() = settings.commentAuthor

    private var revision by mutableIntStateOf(0)

    fun changed() {
        revision++
    }

    /** Read again after each change to any slide's comments, undo and redo included. */
    fun threads(): CommentThreads? {
        revision
        val open = deck() ?: return null
        val shown = slide() ?: return null
        return try {
            open.comments(shown)
        } catch (e: SlidesException) {
            report(e)
            null
        }
    }

    fun write(next: CommentDraft, current: String = "") {
        draft = next
        text = current
    }

    fun askName() {
        askingName = true
    }

    fun keepName(name: String) {
        if (name.isBlank()) return
        settings.updateCommentAuthor(name.trim())
        askingName = false
        if (text.isNotBlank()) submit()
    }

    /** Adds what is written; it stays in the field when the name is still unknown or the engine refuses it. */
    fun submit() {
        if (text.isBlank()) return
        val writing = draft
        if (writing !is CommentDraft.Rewrite && author.isEmpty()) {
            askName()
            return
        }
        val op = when (writing) {
            CommentDraft.New -> CommentOp.Add(author, text)
            is CommentDraft.Reply -> CommentOp.Reply(writing.comment, author, text)
            is CommentDraft.Rewrite -> CommentOp.Edit(writing.comment, text)
        }
        if (apply(op)) write(CommentDraft.New)
    }

    fun delete(comment: String) {
        if (apply(CommentOp.Delete(comment))) write(CommentDraft.New)
    }

    fun resolve(comment: String, resolved: Boolean) {
        apply(CommentOp.Resolve(comment, resolved))
    }

    private fun apply(op: CommentOp): Boolean {
        val shown = slide() ?: return false
        return change(listOf(SlideEdit.Comment(shown, op)))
    }
}
