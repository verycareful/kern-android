// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.io

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SystemFontFilesTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun only_font_files_are_found_in_a_fixed_order() {
        val a = temp.newFolder("a")
        val b = temp.newFolder("b")
        File(a, "Roboto.ttf").writeText("x")
        File(a, "readme.txt").writeText("x")
        File(a, "Noto.TTC").writeText("x")
        File(b, "Serif.otf").writeText("x")
        File(b, "sub").mkdir()
        File(File(b, "sub"), "Deep.ttf").writeText("x")
        val found = SystemFontFiles.filesIn(listOf(a, b, File(temp.root, "missing")))
        assertEquals(
            listOf(File(a, "Noto.TTC"), File(a, "Roboto.ttf"), File(b, "Serif.otf")).map { it.path },
            found,
        )
    }}
