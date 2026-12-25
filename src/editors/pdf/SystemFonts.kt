package dev.kern.editors.pdf

import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiText
import dev.kern.pdfbridge.KernkraftPdf
import dev.kern.shared.io.SystemFontFiles
import java.io.File
import java.io.IOException

/**
 * The system's font files ([SystemFontFiles]), handed to the PDF engine once for the whole process so that text it
 * sets in a face of its own (an edit of text whose font cannot show the new letters) has faces to choose from.
 */
internal object SystemFonts {

    private var registered = false

    /**
     * Hands the engine the system's fonts if that has not been done in this process. Gives why it could not, or
     * null when the fonts are in; a failure is tried again at the next call. Only the changing of text needs the
     * fonts, so a failure is for the caller to tell the user about when they change text, not to stop a file opening.
     */
    @Synchronized
    fun register(folders: List<File> = SystemFontFiles.FOLDERS): UiText? {
        if (registered) return null
        return try {
            KernkraftPdf.setSystemFonts(SystemFontFiles.filesIn(folders))
            registered = true
            null
        } catch (e: IOException) {
            e.uiReason(uiText(R.string.pdf_fonts_not_indexed))
        }
    }
}
