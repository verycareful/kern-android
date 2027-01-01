// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.editors.epub.BookChoice
import dev.kern.editors.pdf.PageSizeChoice
import dev.kern.editors.pptx.DeckChoice
import dev.kern.editors.pptx.SLIDE_SIZES
import dev.kern.i18n.UiText
import dev.kern.i18n.asString
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.FileBadge
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.DeckTheme
import java.io.File
import kotlinx.coroutines.launch

internal const val CREATE_NAME_TAG = "createName"

/** A folder a new file can go in, shown by [label], such as `Documents/Notes`. */
data class CreateFolder(val directory: File, val label: String)

/**
 * The Create sheet: first the kind of file, then its name and folder. The file is named before
 * anything is typed into it. A name that is refused stays in the field with the reason under it.
 *
 * @param folders where a file can go, the one to start with first.
 * @param create makes the file; [onCreated] is called with it.
 * @param canMakePdf whether PDF is among the kinds offered.
 * @param canMakeBook whether EPUB is.
 */
@Composable
fun CreateSheet(
    folders: List<CreateFolder>,
    create: suspend (NewFileKind, File, String, NewFileChoice?) -> NewFileResult,
    onCreated: (NewFileResult.Created) -> Unit,
    onDismiss: () -> Unit,
    deckThemes: suspend () -> List<DeckTheme> = { emptyList() },
    canMakePdf: Boolean = false,
    canMakeBook: Boolean = false,
) {
    val themes by produceState(emptyList<DeckTheme>()) { value = deckThemes() }
    var themeName by rememberSaveable { mutableStateOf("") }
    var wide by rememberSaveable { mutableStateOf(true) }
    val locale = LocalConfiguration.current.locales[0]
    var pageSize by rememberSaveable { mutableStateOf(PageSizeChoice.usualFor(locale)) }
    var bookTitle by rememberSaveable { mutableStateOf("") }
    var bookAuthor by rememberSaveable { mutableStateOf("") }
    var bookLanguage by rememberSaveable { mutableStateOf(locale.toLanguageTag()) }
    var kind by rememberSaveable { mutableStateOf<NewFileKind?>(null) }
    var typed by rememberSaveable { mutableStateOf("") }
    var folderPath by rememberSaveable { mutableStateOf("") }
    var choosingFolder by rememberSaveable { mutableStateOf(false) }
    var refusal by remember { mutableStateOf<UiText?>(null) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val untitled = stringResource(R.string.create_untitled)
    val folder = folders.firstOrNull { it.directory.path == folderPath } ?: folders.firstOrNull()

    val chosen = kind
    val title = when {
        chosen == null -> stringResource(R.string.create_title)
        choosingFolder -> stringResource(R.string.create_folder)
        else -> stringResource(R.string.create_new_title, stringResource(chosen.labelRes))
    }
    KernBottomSheet(onDismiss = onDismiss, title = title) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when {
                chosen == null -> for (option in NewFileKind.entries.filter {
                    (it != NewFileKind.POWERPOINT || themes.isNotEmpty()) && (it != NewFileKind.PDF || canMakePdf) &&
                        (it != NewFileKind.EPUB || canMakeBook)
                }) {
                    SheetActionRow(
                        KernIcons.Doc,
                        stringResource(option.labelRes),
                        onClick = {
                            kind = option
                            typed = untitled
                            refusal = null
                        },
                        sublabel = if (option == NewFileKind.TEXT) {
                            stringResource(R.string.create_text_or_code_hint)
                        } else {
                            ".${option.extension}"
                        },
                        trailing = { FileBadge(option.format, size = 30.dp) },
                    )
                }

                choosingFolder -> for (option in folders) {
                    SheetActionRow(
                        KernIcons.Folder,
                        option.label,
                        onClick = {
                            folderPath = option.directory.path
                            choosingFolder = false
                            refusal = null
                        },
                        trailing = {
                            if (option == folder) {
                                Icon(KernIcons.Check, contentDescription = null, tint = KernTheme.colors.accent, modifier = Modifier.size(18.dp))
                            }
                        },
                    )
                }

                folder != null -> {
                    fun submit() {
                        if (creating) return
                        creating = true
                        scope.launch {
                            val choice = when (chosen) {
                                NewFileKind.POWERPOINT -> {
                                    val theme = themes.firstOrNull { it.name == themeName } ?: themes.first()
                                    val (width, height) = SLIDE_SIZES[if (wide) 0 else 1].second
                                    DeckChoice(theme.name, width, height)
                                }
                                NewFileKind.PDF -> pageSize
                                // A book with no title takes the name of its file.
                                NewFileKind.EPUB -> BookChoice(
                                    bookTitle.trim().ifEmpty { typed.trim().removeSuffix(".${NewFileKind.EPUB.extension}") },
                                    bookAuthor.trim(),
                                    bookLanguage.trim(),
                                )
                                else -> null
                            }
                            val result = create(chosen, folder.directory, typed, choice)
                            creating = false
                            when (result) {
                                is NewFileResult.Created -> onCreated(result)
                                is NewFileResult.Refused -> refusal = result.reason
                            }
                        }
                    }
                    NameField(chosen, typed, onChange = { typed = it; refusal = null }, onDone = ::submit)
                    refusal?.let {
                        Text(
                            it.asString(),
                            style = KernType.caption,
                            color = KernTheme.colors.danger,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                        )
                    }
                    if (chosen == NewFileKind.POWERPOINT) {
                        DeckLook(themes, themeName.ifEmpty { themes.firstOrNull()?.name.orEmpty() }, wide, { themeName = it }, { wide = it })
                    }
                    if (chosen == NewFileKind.PDF) PageSizes(pageSize) { pageSize = it }
                    if (chosen == NewFileKind.EPUB) {
                        BookField(R.string.create_book_title, bookTitle) { bookTitle = it; refusal = null }
                        BookField(R.string.create_book_author, bookAuthor) { bookAuthor = it; refusal = null }
                        BookField(R.string.create_book_language, bookLanguage) { bookLanguage = it; refusal = null }
                    }
                    SheetActionRow(
                        KernIcons.Folder,
                        stringResource(R.string.create_folder),
                        onClick = { choosingFolder = true },
                        sublabel = folder.label,
                    )
                    CreateButton(enabled = !creating, onClick = ::submit)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** One thing a new book says of itself. */
@Composable
private fun BookField(@StringRes label: Int, typed: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        typed,
        onChange,
        singleLine = true,
        label = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 2.dp),
    )
}

/** The paper size of a new PDF's page. */
@Composable
private fun PageSizes(selected: PageSizeChoice, onSelect: (PageSizeChoice) -> Unit) {
    Text(
        stringResource(R.string.create_page_size),
        style = KernType.caption,
        color = KernTheme.colors.textMid,
        modifier = Modifier.padding(horizontal = 22.dp),
    )
    PageSizeChoice.entries.forEach { size ->
        OptionRow(stringResource(size.labelRes), selected = size == selected) { onSelect(size) }
    }
}

/** The theme and size of a new presentation. */
@Composable
private fun DeckLook(
    themes: List<DeckTheme>,
    selected: String,
    wide: Boolean,
    onTheme: (String) -> Unit,
    onWide: (Boolean) -> Unit,
) {
    val colors = KernTheme.colors
    Text(stringResource(R.string.slides_theme), style = KernType.caption, color = colors.textMid, modifier = Modifier.padding(horizontal = 22.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        themes.forEach { theme -> ThemeCard(theme, theme.name == selected) { onTheme(theme.name) } }
    }
    SLIDE_SIZES.forEachIndexed { index, (label, _) ->
        OptionRow(stringResource(label), selected = wide == (index == 0)) { onWide(index == 0) }
    }
}

/** A theme as its background, its name in its text colour and its accents. */
@Composable
private fun ThemeCard(theme: DeckTheme, selected: Boolean, onClick: () -> Unit) {
    val colors = KernTheme.colors
    fun colour(at: Int) = theme.colours.getOrNull(at)?.let { Color(android.graphics.Color.parseColor("#$it")) } ?: Color.Gray
    // The theme's colours in their order: dark 1, light 1, dark 2, light 2, then six accents.
    val background = colour(if (theme.dark) 0 else 1)
    val text = colour(if (theme.dark) 1 else 0)
    Column(
        Modifier
            .width(112.dp)
            .clip(RoundedCornerShape(KernRadius.innerSmall))
            .background(background)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.accent else colors.borderSoft, RoundedCornerShape(KernRadius.innerSmall))
            .clickable(onClick = onClick)
            .semantics { contentDescription = theme.name }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(theme.name, style = KernType.chip, color = text, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            (4..9).forEach { Box(Modifier.size(11.dp).clip(CircleShape).background(colour(it))) }
        }
    }
}

@Composable
private fun NameField(kind: NewFileKind, typed: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    val colors = KernTheme.colors
    val label = stringResource(R.string.create_name)
    // The suggested name starts selected, so typing replaces it.
    var value by remember(kind) { mutableStateOf(TextFieldValue(typed, TextRange(0, typed.length))) }
    Text(label, style = KernType.caption, color = colors.textMid, modifier = Modifier.padding(horizontal = 22.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 6.dp)
            .heightIn(min = 46.dp)
            .border(1.dp, colors.border, RoundedCornerShape(KernRadius.field))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = {
                value = it
                if (it.text != typed) onChange(it.text)
            },
            singleLine = true,
            textStyle = KernType.body.copy(color = colors.text, fontWeight = FontWeight.Normal),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.weight(1f).testTag(CREATE_NAME_TAG).semantics { contentDescription = label },
        )
        if (kind != NewFileKind.TEXT) {
            Text(".${kind.extension}", style = KernType.meta, color = colors.textDim)
        }
    }
}

@Composable
private fun CreateButton(enabled: Boolean, onClick: () -> Unit) {
    val colors = KernTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(KernRadius.field))
            .background(colors.accent)
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 46.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.browser_create), style = KernType.body, color = colors.accentOn)
    }
}
