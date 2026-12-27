// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow

/** What to play: the whole presentation, from the slide on screen, or one of its custom shows. */
@Composable
internal fun ShowStartSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val customs = remember { vm.slideId?.let(vm.show::customShows).orEmpty() }
    val audience = rememberAudienceDisplay()
    fun play(from: Int?, custom: Int? = null, presenter: Boolean = false) {
        onDismiss()
        vm.startShow(from, custom, presenter)
    }
    KernBottomSheet(onDismiss, title = stringResource(R.string.slides_show_start)) {
        SheetActionRow(KernIcons.Play, stringResource(R.string.slides_show_from_start), { play(null) })
        SheetActionRow(KernIcons.Slides, stringResource(R.string.slides_show_from_slide), { play(vm.slideId) })
        SheetActionRow(
            KernIcons.Note,
            stringResource(R.string.slides_show_presenter),
            { play(vm.slideId, presenter = true) },
            sublabel = stringResource(if (audience == null) R.string.slides_show_one_screen else R.string.slides_show_two_screens),
        )
        for (custom in customs) {
            SheetActionRow(KernIcons.Play, stringResource(R.string.slides_show_custom, custom.name), { play(null, custom.id) })
        }
    }
}

/** The running show over the editor: the presenter's view, or the slide on the whole screen. */
@Composable
internal fun ShowOverlay(vm: SlidesEditorViewModel, width: Float, height: Float) {
    val show = vm.show
    val audience = rememberAudienceDisplay()
    if (show.presenter) {
        PresenterView(vm, audience, width, height)
    } else {
        SlideShowScreen(show, vm.slides.map { it.id }, width, height)
    }
    ShowQuestions(show)
    if (show.askKeepInk) {
        AlertDialog(
            onDismissRequest = { show.answerKeepInk(null) },
            title = { Text(stringResource(R.string.slides_show_keep_ink)) },
            confirmButton = {
                TextButton(onClick = { show.answerKeepInk(vm::keepShowInk) }, enabled = !vm.readOnly) {
                    Text(stringResource(R.string.slides_show_keep))
                }
            },
            dismissButton = {
                TextButton(onClick = { show.answerKeepInk(null) }) { Text(stringResource(R.string.slides_show_discard)) }
            },
        )
    }
}
