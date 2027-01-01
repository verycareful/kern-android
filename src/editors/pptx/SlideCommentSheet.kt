// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

/** The day a comment was written, in the phone's time zone; a stamp that cannot be read is shown as the file has it. */
internal fun commentDay(created: String, zone: ZoneId = ZoneId.systemDefault()): String = try {
    LocalDateTime.parse(created.removeSuffix("Z"))
        .atOffset(ZoneOffset.UTC)
        .atZoneSameInstant(zone)
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
} catch (e: DateTimeParseException) {
    created
}

/** The shown slide's comments with their replies, and a field to add, answer or rewrite one. */
@Composable
internal fun CommentsSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val review = vm.review
    val threads = review.threads() ?: return
    val editable = !vm.readOnly
    ScrollingSheet(stringResource(R.string.slides_comments), onDismiss) {
        if (threads.comments.isEmpty()) SheetLabel(stringResource(R.string.slides_no_comments))
        threads.comments.forEach { comment ->
            val title = if (comment.resolved) {
                stringResource(R.string.slides_comment_resolved_by, comment.author, commentDay(comment.created))
            } else {
                stringResource(R.string.slides_comment_by, comment.author, commentDay(comment.created))
            }
            CommentText(title, comment.text, indented = false)
            if (editable) {
                CommentActions {
                    Action(R.string.slides_comment_reply) { review.write(CommentDraft.Reply(comment.id, comment.author)) }
                    if (!threads.classic) {
                        Action(if (comment.resolved) R.string.slides_comment_reopen else R.string.slides_comment_resolve) {
                            review.resolve(comment.id, !comment.resolved)
                        }
                    }
                    Action(R.string.slides_comment_edit) { review.write(CommentDraft.Rewrite(comment.id), comment.text) }
                    Action(R.string.slides_comment_delete) { review.delete(comment.id) }
                }
            }
            comment.replies.forEach { reply ->
                CommentText(stringResource(R.string.slides_comment_by, reply.author, commentDay(reply.created)), reply.text, indented = true)
                if (editable) {
                    CommentActions {
                        Action(R.string.slides_comment_edit) { review.write(CommentDraft.Rewrite(reply.id), reply.text) }
                        Action(R.string.slides_comment_delete) { review.delete(reply.id) }
                    }
                }
            }
        }
        if (editable) Writing(review)
    }
}

@Composable
private fun Writing(review: SlideReview) {
    if (review.askingName) {
        var name by rememberSaveable { mutableStateOf(review.author) }
        SheetField(stringResource(R.string.slides_comment_name), name, singleLine = true) { name = it }
        SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), { review.keepName(name) })
        return
    }
    val label = when (val draft = review.draft) {
        CommentDraft.New -> stringResource(R.string.slides_comment_new)
        is CommentDraft.Reply -> stringResource(R.string.slides_comment_reply_to, draft.to)
        is CommentDraft.Rewrite -> stringResource(R.string.slides_comment_edit)
    }
    SheetField(label, review.text, singleLine = false) { review.text = it }
    SheetActionRow(KernIcons.Check, stringResource(R.string.slides_comment_keep), review::submit)
    if (review.draft != CommentDraft.New) {
        SheetActionRow(KernIcons.Clear, stringResource(R.string.common_cancel), { review.write(CommentDraft.New) })
    }
    if (review.author.isNotEmpty()) {
        SheetActionRow(KernIcons.Rename, stringResource(R.string.slides_comment_change_name, review.author), review::askName)
    }
}

@Composable
private fun CommentText(title: String, text: String, indented: Boolean) {
    Column(Modifier.fillMaxWidth().padding(start = if (indented) 44.dp else 22.dp, end = 22.dp, top = 10.dp)) {
        Text(title, style = KernType.meta, color = KernTheme.colors.textMid)
        Text(text, style = KernType.body, color = KernTheme.colors.text)
    }
}

@Composable
private fun CommentActions(actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.Start) { actions() }
}

@Composable
private fun Action(label: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(stringResource(label), style = KernType.meta, color = KernTheme.colors.accent) }
}
