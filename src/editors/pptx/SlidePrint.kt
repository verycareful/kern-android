// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import dev.kern.slidesbridge.Paper
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The shorter side of A4 is 8268 thousandths of an inch and of Letter 8500; anything this wide is laid out as Letter. */
private const val LETTER_FROM_MILS = 8400

/** The engine's paper nearest to the one picked in the print dialog. */
internal fun paperOf(size: PrintAttributes.MediaSize?): Paper {
    if (size == null) return Paper.A4
    return if (minOf(size.widthMils, size.heightMils) >= LETTER_FROM_MILS) Paper.LETTER else Paper.A4
}

/**
 * A deck handed to Android's print dialog. The paper picked there is the paper of handouts, notes pages and the outline;
 * the dialog scales slides to it. The dialog picks pages out of the whole PDF itself.
 */
class SlidePrintAdapter(
    private val name: String,
    private val copy: (Paper) -> PrintCopy?,
    private val cancel: (job: Long) -> Unit,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) : PrintDocumentAdapter() {

    private var paper = Paper.A4

    override fun onLayout(
        oldAttributes: PrintAttributes,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal.isCanceled) {
            callback.onLayoutCancelled()
            return
        }
        val wanted = paperOf(newAttributes.mediaSize)
        val changed = oldAttributes.mediaSize == null || wanted != paper
        paper = wanted
        val info = PrintDocumentInfo.Builder("$name.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
            .build()
        callback.onLayoutFinished(info, changed)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal,
        callback: WriteResultCallback,
    ) {
        val printing = copy(paper)
        if (printing == null) {
            callback.onWriteFailed(null)
            return
        }
        cancellationSignal.setOnCancelListener { cancel(printing.job) }
        scope.launch(NonCancellable) {
            val result = withContext(io) {
                runCatching { FileOutputStream(destination.fileDescriptor).use(printing::writeTo) }
            }
            when {
                cancellationSignal.isCanceled -> callback.onWriteCancelled()
                result.isSuccess -> callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                else -> callback.onWriteFailed(result.exceptionOrNull()?.message)
            }
        }
    }
}
