// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.kern.shared.io.DocumentIo
import dev.kern.slidesbridge.DeckTheme
import dev.kern.slidesbridge.DesignOp
import dev.kern.slidesbridge.HeaderFooter
import dev.kern.slidesbridge.HeaderFooterState
import dev.kern.slidesbridge.MasterPage
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.SlideOp
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import java.io.File
import java.io.IOException
import java.util.UUID

private val THEME_EXTENSIONS = setOf("thmx", "potx", "pptx")

/** Masters, layouts and themes, and what slides show besides their content. All of it is read from the engine. */
class SlideDesign internal constructor(
    private val deck: () -> SlidesDeck?,
    private val change: (List<SlideEdit>) -> Boolean,
    private val report: (SlidesException) -> Unit,
) {
    private var revision by mutableIntStateOf(0)

    fun changed() {
        revision++
    }

    fun masters(): List<MasterPage> {
        revision
        return ask { it.design() }.orEmpty()
    }

    fun themes(): List<DeckTheme> = ask { it.deckThemes() }.orEmpty()

    /** The master that [page] is, or that holds it; the first one where no page is shown. */
    fun masterOf(page: Int?): MasterPage? = masters().let { all ->
        all.firstOrNull { m -> m.page == page || m.layouts.any { it.page == page } } ?: all.firstOrNull()
    }

    fun headerFooter(slide: Int): HeaderFooterState? = ask { it.headerFooter(slide) }

    fun apply(op: DesignOp): Boolean = change(listOf(SlideEdit.Design(op)))

    fun setHeaderFooter(slides: List<Int>?, settings: HeaderFooter) = change(listOf(SlideEdit.Slides(SlideOp.SetHeaderFooter(slides, settings))))

    fun setNotesHeaderFooter(settings: HeaderFooter) = change(listOf(SlideEdit.Slides(SlideOp.SetNotesHeaderFooter(settings))))

    /** A copy of the picked theme file in [folder], under its own kind of name, which the engine goes by. */
    internal fun themeCopy(context: Context, source: Uri, folder: File): File {
        val name = DocumentIo.displayName(context, source).orEmpty()
        val extension = name.substringAfterLast('.', "").lowercase().takeIf { it in THEME_EXTENSIONS } ?: "thmx"
        val copy = File(folder, "theme-${UUID.randomUUID()}.$extension")
        val stream = context.contentResolver.openInputStream(source) ?: throw IOException(name)
        stream.use { input -> copy.outputStream().use(input::copyTo) }
        return copy
    }

    private fun <T> ask(question: (SlidesDeck) -> T): T? {
        val open = deck() ?: return null
        return try {
            question(open)
        } catch (e: SlidesException) {
            report(e)
            null
        }
    }
}
