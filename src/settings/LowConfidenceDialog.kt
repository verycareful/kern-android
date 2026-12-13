package dev.kern.settings

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.kern.R
import dev.kern.i18n.Language
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import java.util.Locale

/**
 * The first-launch question for a phone set to a language whose translation is the least
 * trustworthy: keep it, or use English. Each text shows in English first and then in the
 * language itself, so a person who reads only one of them is still asked. Each calls the language
 * by the name its reader knows: the English name in the English text, its own name in its own.
 */
@Composable
internal fun LowConfidenceDialog(language: Language, onKeep: () -> Unit, onUseEnglish: () -> Unit) {
    val colors = KernTheme.colors
    val context = LocalContext.current
    val english = remember(context) { englishContext(context) }
    val name = language.displayName
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        containerColor = colors.surface,
        title = {
            Column {
                Text(english.getString(R.string.low_confidence_title, language.englishName))
                Text(stringResource(R.string.low_confidence_title, name), modifier = Modifier.padding(top = 4.dp))
            }
        },
        text = {
            Column {
                Text(english.getString(R.string.low_confidence_body, language.englishName), style = KernType.body, color = colors.text)
                Text(
                    stringResource(R.string.low_confidence_body, name),
                    style = KernType.body,
                    color = colors.text,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth()) {
                DialogChoice(
                    own = stringResource(R.string.low_confidence_keep, name),
                    english = english.getString(R.string.low_confidence_keep, language.englishName),
                    onClick = onKeep,
                )
                DialogChoice(
                    own = stringResource(R.string.low_confidence_english),
                    english = english.getString(R.string.low_confidence_english),
                    onClick = onUseEnglish,
                )
            }
        },
    )
}

/** A button whose text is in the language of the interface, with the English one under it. */
@Composable
private fun DialogChoice(own: String, english: String, onClick: () -> Unit) {
    val colors = KernTheme.colors
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column {
            Text(own, color = colors.accent)
            if (own != english) Text(english, style = KernType.meta, color = colors.textMid)
        }
    }
}

/** [context] with English resources, whatever language the app is in. */
private fun englishContext(context: Context): Context {
    val configuration = Configuration(context.resources.configuration)
    configuration.setLocale(Locale.ENGLISH)
    return context.createConfigurationContext(configuration)
}
