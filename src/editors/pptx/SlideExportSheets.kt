// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.Paper
import dev.kern.slidesbridge.PdfOptions
import dev.kern.slidesbridge.PrintLayout
import java.util.Locale

internal const val EXPORT_RANGE_TAG = "slideExportRange"

private val PER_PAGE = listOf(1, 2, 3, 4, 6, 9)
private val PICTURE_WIDTHS = listOf(1280, 1920, 3840)
private val LETTER_COUNTRIES = setOf("US", "CA")

private enum class ExportFormat { PDF, PNG, JPEG }

/** The paper the phone's country prints on. */
private fun localPaper(): Paper = if (Locale.getDefault().country in LETTER_COUNTRIES) Paper.LETTER else Paper.A4

/** The deck as a PDF or its slides as pictures; [onChosen] then asks where to put them. */
@Composable
internal fun ExportSheet(vm: SlidesEditorViewModel, onChosen: (ExportChoice) -> Unit, onDismiss: () -> Unit) {
    var format by rememberSaveable { mutableStateOf(ExportFormat.PDF) }
    var layout by rememberSaveable { mutableStateOf(PrintLayout.SLIDES) }
    var perPage by rememberSaveable { mutableIntStateOf(PdfOptions().perPage) }
    var paper by rememberSaveable { mutableStateOf(localPaper()) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var frames by rememberSaveable { mutableStateOf(false) }
    var grey by rememberSaveable { mutableStateOf(false) }
    var width by rememberSaveable { mutableIntStateOf(PICTURE_WIDTHS[1]) }
    // Empty names every slide, which suits a PDF; a picture starts as the slide shown.
    var range by rememberSaveable { mutableStateOf("") }
    val indices = slideIndices(range, vm.slides.size)

    ScrollingSheet(stringResource(R.string.slides_export), onDismiss) {
        SheetLabel(stringResource(R.string.slides_export_format))
        val formats = listOf(
            ExportFormat.PDF to R.string.slides_export_pdf,
            ExportFormat.PNG to R.string.slides_export_png,
            ExportFormat.JPEG to R.string.slides_export_jpeg,
        )
        formats.forEach { (value, label) ->
            OptionRow(stringResource(label), selected = format == value) {
                // The range follows the format only while the user has not typed one of their own.
                val shown = (vm.currentSlide + 1).toString()
                if (value != ExportFormat.PDF && range.isEmpty()) range = shown
                if (value == ExportFormat.PDF && range == shown) range = ""
                format = value
            }
        }
        if (format == ExportFormat.PDF) {
            LayoutChoices(layout, { layout = it }, perPage, { perPage = it })
            if (layout != PrintLayout.SLIDES) {
                SheetLabel(stringResource(R.string.slides_print_paper))
                OptionRow(stringResource(R.string.page_a4), selected = paper == Paper.A4) { paper = Paper.A4 }
                OptionRow(stringResource(R.string.page_letter), selected = paper == Paper.LETTER) { paper = Paper.LETTER }
            }
        } else {
            SheetLabel(stringResource(R.string.slides_export_width))
            Choices(PICTURE_WIDTHS, width, { stringResource(R.string.slides_export_width_px, it) }) { width = it }
        }
        SheetLabel(stringResource(R.string.slides_export_range))
        OutlinedTextField(
            value = range,
            onValueChange = { range = it },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).testTag(EXPORT_RANGE_TAG),
        )
        if (indices == null) Note(stringResource(R.string.slides_export_range_wrong))
        OptionRow(stringResource(R.string.slides_print_hidden), selected = hidden) { hidden = !hidden }
        if (format == ExportFormat.PDF) {
            OptionRow(stringResource(R.string.slides_print_frames), selected = frames) { frames = !frames }
            OptionRow(stringResource(R.string.slides_print_grey), selected = grey) { grey = !grey }
        }
        if (vm.protected) Note(stringResource(R.string.slides_export_unprotected))
        if (indices != null) {
            SheetActionRow(KernIcons.Check, stringResource(R.string.slides_export), {
                val ids = indices.map { vm.slides[it] }
                val choice = if (format == ExportFormat.PDF) {
                    val wanted = if (range.isBlank()) null else ids.map { it.id }
                    ExportChoice.Pdf(PdfOptions(layout, perPage, wanted, hidden, frames, grey, paper))
                } else {
                    val kind = if (format == ExportFormat.PNG) PictureKind.PNG else PictureKind.JPEG
                    ExportChoice.Pictures(ids.filter { hidden || !it.hidden }.map { it.id }, kind, width)
                }
                onChosen(choice)
            })
        }
    }
}

/** The layout of a print job; [onPrint] hands it to Android's print dialog. */
@Composable
internal fun PrintSheet(vm: SlidesEditorViewModel, onPrint: (PdfOptions) -> Unit, onDismiss: () -> Unit) {
    var layout by rememberSaveable { mutableStateOf(PrintLayout.SLIDES) }
    var perPage by rememberSaveable { mutableIntStateOf(PdfOptions().perPage) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var frames by rememberSaveable { mutableStateOf(false) }
    var grey by rememberSaveable { mutableStateOf(false) }
    ScrollingSheet(stringResource(R.string.slides_print), onDismiss) {
        LayoutChoices(layout, { layout = it }, perPage, { perPage = it })
        OptionRow(stringResource(R.string.slides_print_hidden), selected = hidden) { hidden = !hidden }
        OptionRow(stringResource(R.string.slides_print_frames), selected = frames) { frames = !frames }
        OptionRow(stringResource(R.string.slides_print_grey), selected = grey) { grey = !grey }
        SheetActionRow(KernIcons.Print, stringResource(R.string.slides_print), {
            onPrint(PdfOptions(layout, perPage, null, hidden, frames, grey, localPaper()))
        })
    }
}

/** Opens Android's print dialog on the deck laid out as [options] say. */
internal fun print(context: Context, vm: SlidesEditorViewModel, options: PdfOptions) {
    val size = vm.opened ?: return
    val name = vm.fileName.substringBeforeLast('.')
    val media = if (options.paper == Paper.LETTER) PrintAttributes.MediaSize.NA_LETTER else PrintAttributes.MediaSize.ISO_A4
    // Slides are printed on their side where they are wider than tall; the paper layouts stand upright.
    val landscape = options.layout == PrintLayout.SLIDES && size.width > size.height
    val attributes = PrintAttributes.Builder()
        .setMediaSize(if (landscape) media.asLandscape() else media.asPortrait())
        .build()
    context.getSystemService(PrintManager::class.java).print(name, vm.printAdapter(name, options), attributes)
}

@Composable
private fun LayoutChoices(layout: PrintLayout, onLayout: (PrintLayout) -> Unit, perPage: Int, onPerPage: (Int) -> Unit) {
    SheetLabel(stringResource(R.string.slides_print_layout))
    val layouts = listOf(
        PrintLayout.SLIDES to R.string.slides_print_slides,
        PrintLayout.HANDOUTS to R.string.slides_print_handouts,
        PrintLayout.NOTES to R.string.slides_print_notes,
        PrintLayout.OUTLINE to R.string.slides_print_outline,
    )
    layouts.forEach { (value, label) -> OptionRow(stringResource(label), selected = layout == value) { onLayout(value) } }
    if (layout == PrintLayout.HANDOUTS) {
        SheetLabel(stringResource(R.string.slides_print_per_page))
        Choices(PER_PAGE, perPage, { it.toString() }, onPerPage)
    }
}

/** A row of numbers, the chosen one in the accent colour. */
@Composable
private fun Choices(values: List<Int>, chosen: Int, label: @Composable (Int) -> String, onPick: (Int) -> Unit) {
    val colors = KernTheme.colors
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        values.forEach { value ->
            TextButton(onClick = { onPick(value) }) {
                Text(label(value), style = KernType.body, color = if (value == chosen) colors.accent else colors.textMid)
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = KernType.meta, color = KernTheme.colors.textMid, modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp))
}
