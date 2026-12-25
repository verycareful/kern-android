package dev.kern.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.kern.Destinations
import dev.kern.shared.DocumentFormat
import dev.kern.shared.io.DocumentIo

/**
 * Resolves an inbound Intent (typically ACTION_VIEW / ACTION_EDIT from "Open with")
 * into what the app starts on, so external launches land directly on the editor.
 *
 * Stub: the URI is passed through encoded for now. Persistable-permission handling
 * and actual file loading arrive with each format's editor milestone.
 */
object IntentHandler {

    sealed interface Opened {
        /** The file opens in the editor of [format], at [route]. */
        data class Editor(val format: DocumentFormat, val route: String) : Opened

        /** A .doc, .xls or .ppt file, which no editor reads: the file list opens and says so. */
        data object OldOffice : Opened
    }

    fun resolve(context: Context, intent: Intent?): Opened? {
        if (intent == null) return null
        if (intent.action != Intent.ACTION_VIEW && intent.action != Intent.ACTION_EDIT) return null

        val uri: Uri = intent.data ?: return null
        val name = nameOf(context, uri)
        val format = DocumentFormat.resolve(intent.type, name)
            ?: return Opened.OldOffice.takeIf { DocumentFormat.isOldOffice(intent.type, name) }

        val encoded = Uri.encode(uri.toString())
        return Opened.Editor(format, "${Destinations.routeFor(format)}/$encoded")
    }

    /** The file's name, which a content address mostly does not end in. */
    private fun nameOf(context: Context, uri: Uri): String? = try {
        DocumentIo.displayName(context, uri)
    } catch (_: SecurityException) {
        // No leave to ask the provider: the editor opening the file reports that.
        uri.lastPathSegment
    }
}
