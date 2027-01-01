// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.CustomShow
import dev.kern.slidesbridge.CustomShowOp

/** What to play: the whole presentation, from the slide on screen, or one of its custom shows. */
@Composable
internal fun ShowStartSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val customs = remember { vm.slideId?.let(vm.show::customShows).orEmpty() }
    val audience = rememberAudienceDisplay()
    fun play(from: Int?, custom: Int? = null, presenter: Boolean = false) {
        onDismiss()
        vm.startShow(from, custom, presenter)
    }
    var managing by remember { mutableStateOf(false) }
    if (managing) {
        CustomShowsSheet(vm, customs, onDismiss)
        return
    }
    ScrollingSheet(stringResource(R.string.slides_show_start), onDismiss) {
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
        if (!vm.readOnly) {
            SheetActionRow(KernIcons.Clock, stringResource(R.string.slides_rehearse), {
                onDismiss()
                vm.startShow(null, rehearse = true)
            })
            SheetActionRow(KernIcons.Slides, stringResource(R.string.slides_custom_shows), { managing = true })
        }
    }
}

/** Makes a custom show from slides picked in order, or renames, changes or removes one. */
@Composable
private fun CustomShowsSheet(vm: SlidesEditorViewModel, customs: List<CustomShow>, onDismiss: () -> Unit) {
    var editing by remember { mutableStateOf<CustomShow?>(null) }
    var name by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<List<Int>>(emptyList()) }
    fun apply(op: CustomShowOp) {
        vm.customShow(op)
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.slides_custom_shows), onDismiss) {
        for (custom in customs) {
            OptionRow(custom.name, selected = editing?.id == custom.id) {
                editing = custom
                name = custom.name
            }
        }
        OptionRow(stringResource(R.string.slides_custom_show_new), selected = editing == null) {
            editing = null
            name = ""
        }
        SheetField(stringResource(R.string.slides_custom_show_name), name, singleLine = true) { name = it }
        vm.slides.forEachIndexed { index, slide ->
            OptionRow(stringResource(R.string.slides_slide_number, index + 1), selected = slide.id in picked) {
                picked = if (slide.id in picked) picked - slide.id else picked + slide.id
            }
        }
        val current = editing
        if (current != null) {
            if (name.isNotBlank() && name != current.name) {
                SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), { apply(CustomShowOp.Rename(current.id, name.trim())) })
            } else if (picked.isNotEmpty()) {
                SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), { apply(CustomShowOp.SetSlides(current.id, picked)) })
            }
            SheetActionRow(KernIcons.Trash, stringResource(R.string.slides_animation_remove), {
                apply(CustomShowOp.Remove(current.id))
            }, danger = true)
        } else if (name.isNotBlank() && picked.isNotEmpty()) {
            SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), { apply(CustomShowOp.Add(name.trim(), picked)) })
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
    if (show.askKeepTimings) {
        AlertDialog(
            onDismissRequest = { show.answerKeepTimings(null) },
            title = { Text(stringResource(R.string.slides_keep_timings)) },
            confirmButton = {
                TextButton(onClick = { show.answerKeepTimings(vm::keepTimings) }) {
                    Text(stringResource(R.string.slides_show_keep))
                }
            },
            dismissButton = {
                TextButton(onClick = { show.answerKeepTimings(null) }) { Text(stringResource(R.string.slides_show_discard)) }
            },
        )
    }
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
