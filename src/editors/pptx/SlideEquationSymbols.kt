// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

/** The palette of the equation field: what a key shows, and the UnicodeMath it types. */
internal val EQUATION_SYMBOLS: List<Pair<String, String>> = listOf(
    "a/b" to "/", "x\u207F" to "^", "x\u2099" to "_", "( )" to "()", "\u221A" to "\u221A", "\u2211" to "\u2211",
    "\u220F" to "\u220F", "\u222B" to "\u222B", "\u25A0" to "\u25A0(&@&)", "\u2592" to "\u2592", "\u00B1" to "\u00B1",
    "\u00D7" to "\u00D7", "\u00F7" to "\u00F7", "\u22C5" to "\u22C5", "\u2264" to "\u2264", "\u2265" to "\u2265",
    "\u2260" to "\u2260", "\u2248" to "\u2248", "\u221E" to "\u221E", "\u2192" to "\u2192", "\u2208" to "\u2208",
    "\u2202" to "\u2202", "\u2207" to "\u2207", "\u03B1" to "\u03B1", "\u03B2" to "\u03B2", "\u03B8" to "\u03B8",
    "\u03BB" to "\u03BB", "\u03BC" to "\u03BC", "\u03C0" to "\u03C0", "\u03C3" to "\u03C3", "\u0394" to "\u0394",
    "\u03A9" to "\u03A9",
)
