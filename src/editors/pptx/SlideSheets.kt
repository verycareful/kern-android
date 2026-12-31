// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.ColourRef
import dev.kern.slidesbridge.NewFill

/** The sheets about slides. */
enum class SlideSheet { LIST, ACTIONS, ADD, LAYOUT, BACKGROUND, SIZE, NOTES, COMMENTS, MASTERS, THEMES, HEADER_FOOTER, SECTION }

/** The slide sizes PowerPoint offers: widescreen and standard, in points. */
internal val SLIDE_SIZES = listOf(R.string.slides_widescreen to (960f to 540f), R.string.slides_standard to (720f to 540f))

/** [sheet] is what is open, [about] the slide, by place in the list, that the actions are of. */
@Composable
internal fun SlideSheets(vm: SlidesEditorViewModel, sheet: SlideSheet?, about: Int, onSheet: (SlideSheet?, Int) -> Unit) {
    val close = { onSheet(null, about) }
    when (sheet) {
        SlideSheet.LIST -> SlideList(vm, onDismiss = close, onActions = { onSheet(SlideSheet.ACTIONS, it) })
        SlideSheet.ACTIONS -> ActionsSheet(vm, about, close, onSheet)
        SlideSheet.ADD -> LayoutSheet(vm, stringResource(R.string.ppt_add_slide), close) { vm.addSlide(it) }
        SlideSheet.LAYOUT -> LayoutSheet(vm, stringResource(R.string.slides_change_layout), close) { vm.changeLayout(about, it) }
        SlideSheet.BACKGROUND -> BackgroundSheet(vm, about, close)
        SlideSheet.SIZE -> SizeChoiceSheet(vm, close)
        SlideSheet.NOTES -> NotesSheet(vm, close)
        SlideSheet.COMMENTS -> CommentsSheet(vm, close)
        SlideSheet.MASTERS -> MastersSheet(vm, close) { onSheet(SlideSheet.THEMES, about) }
        SlideSheet.THEMES -> ThemesSheet(vm, close)
        SlideSheet.SECTION -> SectionSheet(vm, about, close)
        SlideSheet.HEADER_FOOTER -> HeaderFooterSheet(vm, close)
        null -> Unit
    }
}

/** Every slide as a small picture; a tap goes to it, and its button opens what can be done to it. */
@Composable
private fun SlideList(vm: SlidesEditorViewModel, onDismiss: () -> Unit, onActions: (Int) -> Unit) {
    val colors = KernTheme.colors
    val size = vm.opened ?: return
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ppt_slides_title)) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            itemsIndexed(vm.slides) { index, slide ->
                val selected = index == vm.currentSlide
                val number = stringResource(R.string.slides_slide_number, index + 1)
                val label = if (slide.hidden) stringResource(R.string.slides_hidden_slide, number) else number
                vm.sectionStarting(index)?.let { SheetLabel(it.name) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            vm.goToSlide(index)
                            onDismiss()
                        }
                        .semantics { contentDescription = label }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "${index + 1}",
                        style = KernType.meta.copy(fontWeight = FontWeight.SemiBold),
                        color = if (selected) colors.accent else colors.textDim,
                        modifier = Modifier.width(32.dp),
                    )
                    LaunchedEffect(slide.id, slide.id in vm.pictures.thumbnails) { vm.thumbnail(slide.id) }
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(size.width / size.height)
                            .background(Color.White)
                            .border(if (selected) 2.dp else 1.dp, if (selected) colors.accent else colors.borderSoft),
                    ) {
                        vm.pictures.thumbnails[slide.id]?.let {
                            Image(
                                it.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                alpha = if (slide.hidden) 0.4f else 1f,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    KernIconButton(KernIcons.More, stringResource(R.string.ppt_slide_actions_title, index + 1), onClick = { onActions(index) })
                }
            }
        }
    }
}

@Composable
private fun ActionsSheet(vm: SlidesEditorViewModel, index: Int, onDismiss: () -> Unit, onSheet: (SlideSheet?, Int) -> Unit) {
    val slide = vm.slides.getOrNull(index) ?: return
    fun act(action: () -> Unit) {
        action()
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.ppt_slide_actions_title, index + 1), onDismiss) {
        if (!vm.readOnly) {
            SheetActionRow(KernIcons.Plus, stringResource(R.string.ppt_add_slide), { onSheet(SlideSheet.ADD, index) })
            SheetActionRow(KernIcons.Copy, stringResource(R.string.ppt_action_duplicate), { act { vm.duplicateSlide(index) } })
            if (index > 0) {
                SheetActionRow(KernIcons.ArrowUp, stringResource(R.string.slides_move_up), { act { vm.moveSlide(index, index - 1) } })
            }
            if (index < vm.slides.lastIndex) {
                SheetActionRow(KernIcons.ArrowDown, stringResource(R.string.slides_move_down), { act { vm.moveSlide(index, index + 1) } })
            }
            OptionRow(stringResource(R.string.slides_hide_slide), selected = slide.hidden) { act { vm.hideSlide(index, !slide.hidden) } }
            SheetActionRow(KernIcons.Layout, stringResource(R.string.slides_change_layout), { onSheet(SlideSheet.LAYOUT, index) })
            SheetActionRow(KernIcons.Undo, stringResource(R.string.slides_reset_slide), { act { vm.resetSlide(index) } })
            SheetActionRow(KernIcons.Fill, stringResource(R.string.slides_background), { onSheet(SlideSheet.BACKGROUND, index) })
            if (vm.sectionStarting(index) == null) {
                SheetActionRow(KernIcons.Plus, stringResource(R.string.slides_section_add), { onSheet(SlideSheet.SECTION, index) })
            } else {
                SheetActionRow(KernIcons.Note, stringResource(R.string.slides_section_rename), { onSheet(SlideSheet.SECTION, index) })
                SheetActionRow(KernIcons.Trash, stringResource(R.string.slides_section_remove), { act { vm.setSection(index, null) } })
            }
        }
        SheetActionRow(KernIcons.Layout, stringResource(R.string.slides_master_view), { onSheet(SlideSheet.MASTERS, index) })
        if (!vm.readOnly) {
            SheetActionRow(KernIcons.Fill, stringResource(R.string.slides_themes), { onSheet(SlideSheet.THEMES, index) })
            SheetActionRow(KernIcons.Page, stringResource(R.string.slides_header_footer), { onSheet(SlideSheet.HEADER_FOOTER, index) })
        }
        SheetActionRow(KernIcons.Copy, stringResource(R.string.slides_copy_slide), { act { vm.copySlide(index) } })
        if (!vm.readOnly) {
            SheetActionRow(KernIcons.Paste, stringResource(R.string.slides_paste_slide), { act { vm.pasteSlide(index + 1) } })
            SheetActionRow(KernIcons.Page, stringResource(R.string.slides_slide_size), { onSheet(SlideSheet.SIZE, index) })
            if (vm.slides.size > 1) {
                SheetActionRow(KernIcons.Trash, stringResource(R.string.ppt_action_delete), { act { vm.deleteSlide(index) } }, danger = true)
            }
        }
    }
}

/** The name of the section at slide [index], typed; OK starts or renames it. */
@Composable
private fun SectionSheet(vm: SlidesEditorViewModel, index: Int, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(vm.sectionStarting(index)?.name.orEmpty()) }
    ScrollingSheet(stringResource(R.string.slides_section_name), onDismiss) {
        SheetField(stringResource(R.string.slides_section_name), name, singleLine = true) { name = it }
        SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), {
            if (name.isNotBlank()) {
                vm.setSection(index, name.trim())
                onDismiss()
            }
        })
    }
}

@Composable
private fun LayoutSheet(vm: SlidesEditorViewModel, title: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    ScrollingSheet(title, onDismiss) {
        vm.layouts().forEach { layout ->
            OptionRow(layout.name, selected = false) {
                onPick(layout.id)
                onDismiss()
            }
        }
    }
}

@Composable
private fun BackgroundSheet(vm: SlidesEditorViewModel, index: Int, onDismiss: () -> Unit) {
    fun set(fill: NewFill?) {
        vm.setBackground(index, fill)
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.slides_background), onDismiss) {
        Swatches { set(NewFill.Solid(ColourRef.Rgb(it))) }
        SheetLabel(stringResource(R.string.slides_gradient))
        Swatches { set(NewFill.Gradient(listOf(0.0 to ColourRef.Rgb("FFFFFF"), 1.0 to ColourRef.Rgb(it)), 90.0)) }
        PictureFills(vm, emptyList(), onDismiss)
        OptionRow(stringResource(R.string.slides_follow_layout), selected = false) { set(null) }
    }
}

@Composable
private fun SizeChoiceSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val now = vm.opened ?: return
    ScrollingSheet(stringResource(R.string.slides_slide_size), onDismiss) {
        SLIDE_SIZES.forEach { (name, size) ->
            OptionRow(stringResource(name), selected = now.width == size.first && now.height == size.second) {
                vm.setSlideSize(size.first, size.second)
                onDismiss()
            }
        }
    }
}

/** The speaker notes of the shown slide, kept when the sheet closes. */
@Composable
private fun NotesSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val slide = vm.slideId ?: return
    var notes by rememberSaveable { mutableStateOf(vm.content?.notes.orEmpty()) }
    fun keep() {
        vm.setNotes(slide, notes)
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.slides_notes), ::keep) {
        if (vm.readOnly) {
            Text(notes, style = KernType.body, color = KernTheme.colors.text, modifier = Modifier.padding(horizontal = 22.dp))
        } else {
            SheetField(stringResource(R.string.slides_notes), notes, singleLine = false) { notes = it }
            SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), ::keep)
        }
    }
}
