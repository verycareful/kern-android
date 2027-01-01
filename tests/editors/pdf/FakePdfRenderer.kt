// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

/**
 * The framework renderer's stand-in under Robolectric, which cannot read a PDF: any file opens
 * as [PAGES] blank portrait pages. For tests of what surrounds the pages.
 */
@Implements(PdfRenderer::class)
class FakePdfRenderer {

    @Suppress("unused", "TestFunctionName", "UNUSED_PARAMETER")
    @Implementation
    protected fun __constructor__(input: ParcelFileDescriptor) = Unit

    @Implementation
    protected fun getPageCount(): Int = PAGES

    @Implementation
    protected fun openPage(index: Int): PdfRenderer.Page = Shadow.newInstanceOf(PdfRenderer.Page::class.java)

    @Implementation
    protected fun close() = Unit

    companion object {
        const val PAGES = 2
    }
}

@Implements(PdfRenderer.Page::class)
class FakePdfPage {

    @Implementation
    protected fun getWidth(): Int = WIDTH

    @Implementation
    protected fun getHeight(): Int = HEIGHT

    @Suppress("UNUSED_PARAMETER")
    @Implementation
    protected fun render(destination: Bitmap, clip: Rect?, transform: Matrix?, mode: Int) = Unit

    @Implementation
    protected fun close() = Unit

    private companion object {
        const val WIDTH = 300
        const val HEIGHT = 400
    }
}
