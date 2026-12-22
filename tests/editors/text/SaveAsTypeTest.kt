// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import android.webkit.MimeTypeMap
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The type "Save as" asks the system for, which decides whether the file keeps its name. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SaveAsTypeTest {

    @Before
    fun knownTypes() {
        val known = shadowOf(MimeTypeMap.getSingleton())
        known.addExtensionMimeTypeMapping("txt", "text/plain")
        known.addExtensionMimeTypeMapping("md", "text/markdown")
        known.addExtensionMimeTypeMapping("json", "application/json")
        known.addExtensionMimeTypeMapping("ts", "video/mp2ts")
    }

    @Test
    fun aTextTypeTheSystemKnows_isGiven() {
        assertEquals("text/plain", SaveAsType.of("notes.txt"))
        assertEquals("text/plain", SaveAsType.of("NOTES.TXT"))
        assertEquals("text/markdown", SaveAsType.of("notes.md"))
    }

    @Test
    fun anyOtherName_goesAsPlainBytes_soNoExtensionIsAdded() {
        for (name in listOf("main.rs", "notes.mdx", "data.json", "main.ts", "Makefile", ".gitignore")) {
            assertEquals(name, "application/octet-stream", SaveAsType.of(name))
        }
    }
}
