// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import org.junit.Assert.assertEquals
import org.junit.Test

class SlideAnimationSheetTest {

    @Test
    fun the_engines_names_read_as_words() {
        assertEquals("Fly in", timingName("flyIn"))
        assertEquals("Page curl double", timingName("pageCurlDouble"))
        assertEquals("None", timingName("none"))
    }
}
