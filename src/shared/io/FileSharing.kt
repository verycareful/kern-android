// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.io

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import dev.kern.R
import java.io.File

/**
 * Hands the file at [uri] to another app to read. [fallbackType] is its MIME type when neither
 * the provider nor the name gives one. Returns false when the file cannot be handed over.
 */
fun shareFile(context: Context, uri: Uri, fallbackType: String): Boolean = try {
    // Another app may not be given a file:// URI, so a local file goes through Kern's provider.
    val shared = if (uri.scheme == "file") {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(requireNotNull(uri.path)))
    } else {
        uri
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = context.contentResolver.getType(shared) ?: fallbackType
        putExtra(Intent.EXTRA_STREAM, shared)
        clipData = ClipData.newRawUri(null, shared)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, context.getString(R.string.browser_action_share)))
    true
} catch (_: IllegalArgumentException) {
    // The provider serves only external storage.
    false
} catch (_: SecurityException) {
    // The grant on a picked or "Open with" file does not allow passing it on.
    false
} catch (_: ActivityNotFoundException) {
    false
}
