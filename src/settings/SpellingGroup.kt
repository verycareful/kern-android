// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.spell.Spelling
import androidx.compose.ui.Modifier
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernDivider
import dev.kern.shared.ui.KernToggle
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.layout.OptionRow
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The spelling switch, the language of files that name none, and a dictionary of the user's own. */
@Composable
internal fun SpellingGroup(spelling: Spelling) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    val refused = stringResource(R.string.spell_dictionary_refused)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val added = withContext(Dispatchers.IO) {
                try {
                    spelling.addDictionary(uris.map { DocumentIo.displayName(context, it) to DocumentIo.readBytes(context, it, MAX_DICTIONARY_BYTES) })
                } catch (e: IOException) {
                    false
                }
            }
            if (!added) Toast.makeText(context, refused, Toast.LENGTH_LONG).show()
        }
    }

    SettingsGroup(stringResource(R.string.settings_group_spelling)) {
        SettingsRow(
            icon = KernIcons.Text,
            label = stringResource(R.string.spell_check),
            sublabel = stringResource(R.string.spell_check_sub),
            trailing = { KernToggle(checked = spelling.enabled, onCheckedChange = spelling::updateEnabled) },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Doc,
            label = stringResource(R.string.spell_language),
            sublabel = languageName(spelling.language),
            onClick = { choosing = true },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Plus,
            label = stringResource(R.string.spell_add_dictionary),
            sublabel = stringResource(R.string.spell_add_dictionary_sub),
            onClick = { picker.launch(arrayOf("*/*")) },
        )
    }

    if (choosing) {
        val languages by produceState(emptyList<String>(), spelling.revision) {
            value = withContext(Dispatchers.IO) { spelling.languages() }
        }
        KernBottomSheet(onDismiss = { choosing = false }, title = stringResource(R.string.spell_language)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                languages.forEach { tag ->
                    OptionRow(languageName(tag), selected = tag == spelling.language) {
                        spelling.updateLanguage(tag)
                        choosing = false
                    }
                }
            }
        }
    }
}

/** Far more than any dictionary, so that a wrong file picked is not read whole. */
private const val MAX_DICTIONARY_BYTES = 64L shl 20

private fun languageName(tag: String): String = Locale.forLanguageTag(tag).let { it.getDisplayName(it) }.ifBlank { tag }
