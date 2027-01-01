// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.i18n.RelativeTime
import dev.kern.shared.DocumentFormat
import dev.kern.shared.io.FileDetails
import dev.kern.shared.io.fileDetails
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The size, place and dates of the file at [uri], as a sheet. */
@Composable
fun FileInfoSheet(uri: Uri, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val details by produceState<FileDetails?>(null, uri) {
        value = withContext(Dispatchers.IO) { fileDetails(context, uri) }
    }
    val info = details ?: return
    KernBottomSheet(onDismiss = onDismiss, title = info.name) {
        Column(Modifier.padding(horizontal = 22.dp)) {
            DocumentFormat.resolve(info.mimeType, info.name)?.let {
                InfoLine(stringResource(R.string.info_type), stringResource(it.labelRes))
            }
            info.size?.let { InfoLine(stringResource(R.string.info_size), fileSizeText(it)) }
            info.modified?.let {
                InfoLine(
                    stringResource(R.string.info_modified),
                    RelativeTime.format(it, System.currentTimeMillis(), LocalResources.current, LocalConfiguration.current.locales[0]),
                )
            }
            info.folder?.let { InfoLine(stringResource(R.string.info_location), it) }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = KernType.meta, color = KernTheme.colors.textMid, modifier = Modifier.width(80.dp))
        Text(value, style = KernType.body.copy(fontWeight = FontWeight.Normal), color = KernTheme.colors.text)
    }
}
