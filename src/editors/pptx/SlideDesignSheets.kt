// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.DateText
import dev.kern.slidesbridge.DesignOp
import dev.kern.slidesbridge.HeaderFooter

private val PLACEHOLDERS = listOf(
    "title" to R.string.slides_master_ph_title,
    "body" to R.string.slides_master_ph_body,
    "pic" to R.string.slides_master_ph_pic,
    "chart" to R.string.slides_master_ph_chart,
    "tbl" to R.string.slides_master_ph_tbl,
    "dgm" to R.string.slides_master_ph_dgm,
    "dt" to R.string.slides_master_ph_dt,
    "ftr" to R.string.slides_master_ph_ftr,
    "sldNum" to R.string.slides_master_ph_num,
)

/** PowerPoint's form of a date that follows the day: day, month and year in figures. */
private const val AUTO_DATE = "datetime1"

/** Opens a master or layout, and, in master view, changes the list of them. */
@Composable
internal fun MastersSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit, onThemes: () -> Unit) {
    val design = vm.design
    val shown = vm.masterPage
    val width = vm.opened?.width ?: return
    val height = vm.opened?.height ?: return
    var name by rememberSaveable { mutableStateOf("") }
    ScrollingSheet(stringResource(R.string.slides_masters), onDismiss) {
        design.masters().forEach { master ->
            OptionRow(master.name, selected = shown == master.page) {
                vm.openPage(master.page)
                onDismiss()
            }
            master.layouts.forEach { layout ->
                OptionRow("\u2003" + layout.name, selected = shown == layout.page) {
                    vm.openPage(layout.page)
                    onDismiss()
                }
            }
        }
        val master = design.masterOf(shown)
        if (vm.readOnly || shown == null || master == null) return@ScrollingSheet
        SheetField(stringResource(R.string.slides_master_name), name, singleLine = true) { name = it }
        if (name.isNotBlank()) {
            SheetActionRow(KernIcons.Plus, stringResource(R.string.slides_master_add_layout), {
                design.apply(DesignOp.AddLayout(master.page, name.trim()))
            })
            SheetActionRow(KernIcons.Rename, stringResource(R.string.slides_master_rename), { design.apply(DesignOp.Rename(shown, name.trim())) })
        }
        SheetActionRow(KernIcons.Copy, stringResource(R.string.slides_master_add), { design.apply(DesignOp.AddMaster(master.page)) })
        SheetActionRow(KernIcons.Fill, stringResource(R.string.slides_themes), onThemes)
        SheetActionRow(KernIcons.Trash, stringResource(R.string.slides_master_delete), {
            design.apply(DesignOp.Delete(shown))
            onDismiss()
        }, danger = true)
        SheetLabel(stringResource(R.string.slides_master_placeholder))
        PLACEHOLDERS.forEach { (kind, label) ->
            OptionRow(stringResource(label), selected = false) {
                val at = Box(width / 4, height / 4, width / 2, height / 4)
                design.apply(DesignOp.AddPlaceholder(shown, kind, at))
                onDismiss()
            }
        }
    }
}

/** A theme for the shown master (or the first): one of Kern's, one from a file, or the colours and fonts by hand. */
@Composable
internal fun ThemesSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val design = vm.design
    val master = design.masterOf(vm.masterPage) ?: return
    val themes = remember { design.themes() }
    var colour by rememberSaveable { mutableStateOf<String?>(null) }
    var heading by rememberSaveable(master.heading) { mutableStateOf(master.heading) }
    var body by rememberSaveable(master.body) { mutableStateOf(master.body) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.applyThemeFile(it, master.page) }
    }
    ScrollingSheet(stringResource(R.string.slides_themes), onDismiss) {
        themes.forEach { theme ->
            OptionRow(theme.name, selected = false) {
                design.apply(DesignOp.ApplyTheme(master.page, theme.name))
                onDismiss()
            }
        }
        SheetActionRow(KernIcons.Page, stringResource(R.string.slides_theme_file), { picker.launch(arrayOf("*/*")) })
        SheetLabel(stringResource(R.string.slides_theme_colours))
        master.colours.forEach { (name, value) ->
            OptionRow("$name  #$value", selected = colour == name) { colour = name }
            if (colour == name) {
                Swatches {
                    design.apply(DesignOp.SetColour(master.page, name, it))
                    colour = null
                }
            }
        }
        SheetField(stringResource(R.string.slides_theme_heading), heading, singleLine = true) { heading = it }
        SheetField(stringResource(R.string.slides_theme_body), body, singleLine = true) { body = it }
        if (heading.isNotBlank() && body.isNotBlank()) {
            SheetActionRow(KernIcons.Check, stringResource(R.string.slides_theme_fonts_set), {
                design.apply(DesignOp.SetFonts(master.page, heading.trim(), body.trim()))
            })
        }
    }
}

/** The date, slide number and footer, for the shown slide or all of them, and the same for notes pages with a header. */
@Composable
internal fun HeaderFooterSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val slide = vm.slideId ?: return
    val now = remember { vm.design.headerFooter(slide) } ?: return
    var kind by rememberSaveable { mutableStateOf(now.slide.date?.let { if (it is DateText.Auto) 1 else 2 } ?: 0) }
    var dateText by rememberSaveable { mutableStateOf((now.slide.date as? DateText.Fixed)?.text.orEmpty()) }
    var number by rememberSaveable { mutableStateOf(now.slide.number) }
    var footer by rememberSaveable { mutableStateOf(now.slide.footer.orEmpty()) }
    var header by rememberSaveable { mutableStateOf(now.notes.header.orEmpty()) }
    var hideOnTitle by rememberSaveable { mutableStateOf(now.slide.hideOnTitle) }
    fun settings() = HeaderFooter(
        date = when (kind) {
            1 -> (now.slide.date as? DateText.Auto) ?: DateText.Auto(AUTO_DATE)
            2 -> DateText.Fixed(dateText)
            else -> null
        },
        number = number,
        footer = footer.ifEmpty { null },
        hideOnTitle = hideOnTitle,
    )
    ScrollingSheet(stringResource(R.string.slides_header_footer), onDismiss) {
        listOf(R.string.slides_hf_date_none, R.string.slides_hf_date_auto, R.string.slides_hf_date_fixed).forEachIndexed { index, label ->
            OptionRow(stringResource(label), selected = kind == index) { kind = index }
        }
        if (kind == 2) SheetField(stringResource(R.string.slides_hf_date_text), dateText, singleLine = true) { dateText = it }
        OptionRow(stringResource(R.string.slides_hf_number), selected = number) { number = !number }
        SheetField(stringResource(R.string.slides_hf_footer), footer, singleLine = true) { footer = it }
        OptionRow(stringResource(R.string.slides_hf_hide_title), selected = hideOnTitle) { hideOnTitle = !hideOnTitle }
        SheetActionRow(KernIcons.Check, stringResource(R.string.slides_hf_apply), {
            vm.design.setHeaderFooter(listOf(slide), settings())
            onDismiss()
        })
        SheetActionRow(KernIcons.Check, stringResource(R.string.slides_hf_apply_all), {
            vm.design.setHeaderFooter(null, settings())
            onDismiss()
        })
        SheetField(stringResource(R.string.slides_hf_header), header, singleLine = true) { header = it }
        SheetActionRow(KernIcons.Note, stringResource(R.string.slides_hf_apply_notes), {
            vm.design.setNotesHeaderFooter(settings().copy(header = header.ifEmpty { null }, hideOnTitle = false))
            onDismiss()
        })
    }
}
