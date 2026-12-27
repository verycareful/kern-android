// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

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
    fun play(from: Int?, custom: Int? = null) {
        onDismiss()
        vm.startShow(from, custom)
    }
    KernBottomSheet(onDismiss, title = stringResource(R.string.slides_show_start)) {
        SheetActionRow(KernIcons.Play, stringResource(R.string.slides_show_from_start), { play(null) })
        SheetActionRow(KernIcons.Slides, stringResource(R.string.slides_show_from_slide), { play(vm.slideId) })
        for (custom in customs) {
            SheetActionRow(KernIcons.Play, stringResource(R.string.slides_show_custom, custom.name), { play(null, custom.id) })
        }
    }
}
