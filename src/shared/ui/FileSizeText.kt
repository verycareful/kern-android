// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.kern.R
import kotlin.math.roundToInt

/** A file size as the app writes it: bytes, whole kilobytes, or megabytes and gigabytes with one decimal. */
@Composable
fun fileSizeText(bytes: Long): String {
    if (bytes < 1024) return stringResource(R.string.size_bytes, bytes)
    val kb = bytes / 1024.0
    if (kb < 1024) return stringResource(R.string.size_kb, kb.roundToInt())
    val mb = kb / 1024.0
    return if (mb < 1024) stringResource(R.string.size_mb, mb) else stringResource(R.string.size_gb, mb / 1024.0)
}
