// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.ParagraphChange
import dev.kern.slidesbridge.RunChange
import dev.kern.slidesbridge.Spacing
import dev.kern.slidesbridge.TextCaps
import dev.kern.slidesbridge.TextHighlight
import java.text.NumberFormat

/** Where PowerPoint puts superscript and subscript, as a percentage of the size. */
private const val SUPERSCRIPT = 30.0
private const val SUBSCRIPT = -25.0

private val LETTER_SPACINGS = listOf(-2, -1, 0, 1, 3, 6)
private val LINE_SPACINGS = listOf(100, 115, 150, 200, 250, 300)
private val PARAGRAPH_GAPS = listOf(0, 6, 12, 18, 24)

/** The theme's heading and body fonts, as a run names them. */
private const val HEADING_FONT = "+mj-lt"
private const val BODY_FONT = "+mn-lt"

/** The font of the typed or selected text, and how its letters stand. */
@Composable
internal fun FontSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val style = vm.overlay.style
    fun apply(change: RunChange) {
        vm.style(change)
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.slides_font), onDismiss) {
        var typeface by remember { mutableStateOf(style.typeface?.takeUnless { it.startsWith("+") }.orEmpty()) }
        SheetField(stringResource(R.string.slides_font), typeface, singleLine = true) { typeface = it }
        if (typeface.isNotBlank()) {
            SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), { apply(RunChange(typeface = typeface.trim())) })
        }
        OptionRow(stringResource(R.string.slides_theme_heading), selected = style.typeface == HEADING_FONT) {
            apply(RunChange(typeface = HEADING_FONT))
        }
        OptionRow(stringResource(R.string.slides_theme_body), selected = style.typeface == BODY_FONT) {
            apply(RunChange(typeface = BODY_FONT))
        }
        SheetLabel(stringResource(R.string.pdf_kind_highlight))
        Swatches { apply(RunChange(highlight = TextHighlight.Of(it))) }
        OptionRow(stringResource(R.string.slides_no_highlight), selected = false) {
            apply(RunChange(highlight = TextHighlight.None))
        }
        val raised = (style.baseline ?: 0.0) > 0
        val lowered = (style.baseline ?: 0.0) < 0
        OptionRow(stringResource(R.string.slides_superscript), selected = raised) {
            apply(RunChange(baseline = if (raised) 0.0 else SUPERSCRIPT))
        }
        OptionRow(stringResource(R.string.slides_subscript), selected = lowered) {
            apply(RunChange(baseline = if (lowered) 0.0 else SUBSCRIPT))
        }
        listOf(
            R.string.slides_small_caps to TextCaps.SMALL,
            R.string.slides_all_caps to TextCaps.ALL,
            R.string.slides_no_caps to TextCaps.NONE,
        ).forEach { (label, caps) ->
            OptionRow(stringResource(label), selected = false) { apply(RunChange(caps = caps)) }
        }
        SheetLabel(stringResource(R.string.slides_letter_spacing))
        Choices(LETTER_SPACINGS.map { stringResource(R.string.fmt_font_size_pt, it) }, selected = -1) {
            apply(RunChange(spacing = LETTER_SPACINGS[it].toDouble()))
        }
    }
}

/** Line spacing, the gaps before and after, and the direction of the typed paragraphs. */
@Composable
internal fun ParagraphSpacing(onChange: (ParagraphChange) -> Unit) {
    val number = NumberFormat.getNumberInstance().apply { minimumFractionDigits = 1 }
    SheetLabel(stringResource(R.string.slides_line_spacing))
    Choices(LINE_SPACINGS.map { number.format(it / 100.0) }, selected = -1) {
        onChange(ParagraphChange(line = Spacing.Percent(LINE_SPACINGS[it].toDouble())))
    }
    val gaps = PARAGRAPH_GAPS.map { stringResource(R.string.fmt_font_size_pt, it) }
    SheetLabel(stringResource(R.string.slides_space_before))
    Choices(gaps, selected = -1) { onChange(ParagraphChange(before = Spacing.Points(PARAGRAPH_GAPS[it].toDouble()))) }
    SheetLabel(stringResource(R.string.slides_space_after))
    Choices(gaps, selected = -1) { onChange(ParagraphChange(after = Spacing.Points(PARAGRAPH_GAPS[it].toDouble()))) }
    OptionRow(stringResource(R.string.slides_left_to_right), selected = false) { onChange(ParagraphChange(rtl = false)) }
    OptionRow(stringResource(R.string.slides_right_to_left), selected = false) { onChange(ParagraphChange(rtl = true)) }
}
