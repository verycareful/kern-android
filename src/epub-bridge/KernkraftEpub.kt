// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.epubbridge

import java.nio.ByteBuffer

/**
 * Kotlin side of kernkraft's book engine. Each `nativeXxx` declaration is bound by name to the
 * `Java_dev_kern_epubbridge_KernkraftEpub_nativeXxx` export of `libkernkraft_jni.so` (see README.md in this folder).
 * Every call is one JSON object in and one out; [KernkraftBook] builds the requests and reads the answers.
 */
object KernkraftEpub {

    private const val LIBRARY = "kernkraft_jni"

    /** Whether the library is in this build. It loads on first use. */
    val available: Boolean by lazy { runCatching { System.loadLibrary(LIBRARY) }.isSuccess }

    @JvmStatic external fun nativeOpen(request: String): String

    @JvmStatic external fun nativeCreate(request: String): String

    @JvmStatic external fun nativeClose(request: String): String

    @JvmStatic external fun nativeBlocks(request: String): String

    @JvmStatic external fun nativeImageInfo(request: String): String

    @JvmStatic external fun nativeImage(request: String, buffer: ByteBuffer): String

    @JvmStatic external fun nativeEdit(request: String): String

    @JvmStatic external fun nativeUndo(request: String): String

    @JvmStatic external fun nativeRedo(request: String): String

    @JvmStatic external fun nativeReplace(request: String): String

    @JvmStatic external fun nativeSave(request: String): String
}
