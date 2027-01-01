// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.io

import java.io.File

/**
 * The font files of the system, for the engines that set text with them. An engine reads family, style and weight from
 * the files; this only finds them.
 */
object SystemFontFiles {

    val FOLDERS: List<File> = listOf("/system/fonts", "/system_ext/fonts", "/product/fonts", "/vendor/fonts").map(::File)
    private val EXTENSIONS = setOf("ttf", "otf", "ttc")

    /** The font files directly inside [folders], sorted so an engine is given them in a fixed order. */
    fun filesIn(folders: List<File>): List<String> =
        folders.flatMap { folder -> folder.listFiles().orEmpty().toList() }
            .filter { it.isFile && it.extension.lowercase() in EXTENSIONS }
            .map { it.path }
            .sorted()
}
