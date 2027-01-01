// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import kotlin.math.abs

/** Turns that differ by less than this, in degrees, are the same view. */
private const val SAME_TURN = 0.5

private val VIEW_NAMES = mapOf(
    ModelView.FRONT to R.string.slides_model_front,
    ModelView.BACK to R.string.slides_model_back,
    ModelView.LEFT to R.string.slides_model_left,
    ModelView.RIGHT to R.string.slides_model_right,
    ModelView.TOP to R.string.slides_model_top,
    ModelView.BOTTOM to R.string.slides_model_bottom,
)

/** Opens the picker for a model file. Providers seldom know the glTF type, so any file may be picked. */
@Composable
internal fun rememberModelPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onPicked) }
    return { launcher.launch(arrayOf("*/*")) }
}

/** Whether a model turned [turns] stands as [view] shows it, whole turns apart or not. */
internal fun ModelView.matches(turns: List<Double>): Boolean =
    turns.size == this.turns.size && turns.indices.all { abs((turns[it] - this.turns[it]).mod(360.0).let { d -> minOf(d, 360 - d) }) < SAME_TURN }

/** The views of the selected 3-D model. */
@Composable
internal fun ModelSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val shape = vm.objects.selected.singleOrNull() ?: return
    val info = remember(vm.content, shape) { vm.models.info(shape) }
    fun view(view: ModelView) {
        vm.models.setView(shape, view)
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.slides_model), onDismiss) {
        SheetLabel(stringResource(R.string.slides_model_view))
        ModelView.entries.forEach { choice ->
            OptionRow(stringResource(VIEW_NAMES.getValue(choice)), selected = info != null && choice.matches(info.turns)) {
                view(choice)
            }
        }
        SheetActionRow(KernIcons.Undo, stringResource(R.string.slides_model_reset), { view(ModelView.FRONT) })
    }
}
