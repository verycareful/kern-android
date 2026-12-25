// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.spellbridge

/**
 * Kotlin side of kernkraft's spelling checker. Each `nativeXxx` declaration is bound by name to the
 * `Java_dev_kern_spellbridge_KernkraftSpell_nativeXxx` export of `libkernkraft_jni.so`, built as
 * `src/pdf-bridge/README.md` says. Every call is one JSON object in and one out. The English dictionaries are
 * inside the library.
 */
object KernkraftSpell {

    private const val LIBRARY = "kernkraft_jni"

    /** Whether the library is in this build. It loads on first use. */
    val available: Boolean by lazy { runCatching { System.loadLibrary(LIBRARY) }.isSuccess }

    @JvmStatic external fun nativeSetDictionaries(request: String): String

    @JvmStatic external fun nativeLanguages(request: String): String

    @JvmStatic external fun nativeCheck(request: String): String

    @JvmStatic external fun nativeSuggest(request: String): String

    @JvmStatic external fun nativeSetWords(request: String): String
}
