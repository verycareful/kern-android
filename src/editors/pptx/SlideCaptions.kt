// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.slidesbridge.ObjectOp

/** The captions of the selected sound or video: what it has, adding a WebVTT file, and taking all off. */
@Composable
internal fun CaptionSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val clip = remember(vm.content) { vm.selectedClip() } ?: return
    // Providers often do not know the WebVTT type, so any file may be picked and the engine checks what it holds.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.addCaption(clip.shape, it) }
    }
    KernBottomSheet(onDismiss, title = stringResource(R.string.slides_captions)) {
        if (clip.captions.isEmpty()) {
            Text(
                stringResource(R.string.slides_captions_none),
                style = KernType.body,
                color = KernTheme.colors.text,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
            )
        }
        for (label in clip.captions) {
            Text(label, style = KernType.body, color = KernTheme.colors.text, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
        }
        if (!vm.readOnly) {
            SheetActionRow(KernIcons.Plus, stringResource(R.string.slides_captions_add), { picker.launch(arrayOf("*/*")) })
            if (clip.captions.isNotEmpty()) {
                SheetActionRow(
                    KernIcons.Trash,
                    stringResource(R.string.slides_captions_remove),
                    { vm.objects.apply(ObjectOp.RemoveCaptions(clip.shape)) },
                    danger = true,
                )
            }
        }
    }
}
