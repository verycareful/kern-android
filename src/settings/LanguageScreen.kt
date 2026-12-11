package dev.kern.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.i18n.AppLocale
import dev.kern.i18n.Languages
import dev.kern.i18n.likelyScript
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernDivider
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.KernSearchField
import java.util.Locale

private val LanguageRowMinHeight = 52.dp
private val VariantIndent = 20.dp

/**
 * The language picker: a search field over the phone's language and every language the app
 * offers, each with its regional variants under an arrow. Choosing one restarts the Activity,
 * which comes back to this screen in the chosen language.
 */
@Composable
fun LanguageScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val colors = KernTheme.colors
    val context = LocalContext.current
    val uiLocale = LocalConfiguration.current.locales[0]
    val model = remember(uiLocale) {
        LanguagePickerModel(
            uiLocale,
            platformName = { Locale.forLanguageTag(it).getDisplayName(uiLocale) },
            likelyScript = ::likelyScript,
        )
    }
    var query by rememberSaveable { mutableStateOf("") }
    var toggled by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    // Held here because the system does not restart the Activity when the new choice resolves to
    // the locale already in use, and the tick still has to move.
    var current by remember { mutableStateOf(AppLocale.current(context)) }
    val state = model.state(query, current, toggled.toSet())
    val choose: (String) -> Unit = { tag ->
        AppLocale.set(context.activity(), tag)
        current = Languages.find(tag)?.appliedTag(tag) ?: tag
    }

    Column(modifier.fillMaxSize().background(colors.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        SettingsHeader(title = stringResource(R.string.settings_language), onBack = onBack)
        KernSearchField(query, { query = it }, stringResource(R.string.language_search_hint), Modifier.padding(vertical = 8.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "note") {
                Text(
                    stringResource(R.string.language_translation_note),
                    style = KernType.meta,
                    color = colors.textMid,
                    modifier = Modifier.padding(horizontal = CardPadding, vertical = 8.dp),
                )
            }
            if (state.interfaceLowConfidence) {
                item(key = "low-confidence-note") {
                    Text(
                        stringResource(R.string.language_low_confidence_note),
                        style = KernType.meta,
                        color = colors.textMid,
                        modifier = Modifier.padding(horizontal = CardPadding, vertical = 8.dp),
                    )
                }
            }
            if (state.showSystemDefault) {
                item(key = "system") {
                    LanguageRow(
                        name = stringResource(R.string.language_system_default),
                        detail = stringResource(R.string.language_system_default_sub),
                        selected = state.systemDefaultSelected,
                        onClick = { choose(AppLocale.SYSTEM_DEFAULT) },
                    )
                    KernDivider()
                }
            }
            state.unlisted?.let { tag ->
                item(key = "unlisted") {
                    // Shown so the choice in use is never hidden. There is nothing to switch to by tapping it.
                    LanguageRow(name = tag, detail = stringResource(R.string.language_unlisted_sub), selected = true, onClick = {})
                    KernDivider()
                }
            }
            if (state.entries.isEmpty()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.language_no_match),
                        style = KernType.body,
                        color = colors.textMid,
                        modifier = Modifier.padding(CardPadding),
                    )
                }
            }
            for (entry in state.entries) {
                item(key = entry.option.tag) {
                    LanguageRow(
                        option = entry.option,
                        onClick = { choose(entry.option.tag) },
                        trailing = if (entry.variants.isEmpty()) {
                            null
                        } else {
                            {
                                VariantsArrow(entry) {
                                    val tag = entry.option.tag
                                    toggled = ArrayList(if (tag in toggled) toggled - tag else toggled + tag)
                                }
                            }
                        },
                    )
                }
                if (entry.expanded) {
                    items(entry.variants, key = { "variant:${it.tag}" }) { variant ->
                        LanguageRow(option = variant, onClick = { choose(variant.tag) }, indent = VariantIndent)
                    }
                }
                item(key = "divider:${entry.option.tag}") { KernDivider() }
            }
        }
    }
}

@Composable
private fun VariantsArrow(entry: LanguageEntry, onClick: () -> Unit) {
    KernIconButton(
        icon = if (entry.expanded) KernIcons.ChevronDown else KernIcons.Chevron,
        contentDescription = stringResource(
            if (entry.expanded) R.string.language_hide_variants else R.string.language_show_variants,
            entry.option.name,
        ),
        onClick = onClick,
    )
}

@Composable
private fun LanguageRow(
    option: LanguageOption,
    onClick: () -> Unit,
    indent: Dp = 0.dp,
    trailing: (@Composable () -> Unit)? = null,
) = LanguageRow(
    name = option.name,
    detail = option.localName,
    marker = if (option.lowConfidence) stringResource(R.string.language_low_confidence) else null,
    selected = option.selected,
    // Tapping the ticked row changes nothing. The tick can stand for a stored tag with a country
    // the row does not name, which applying the row's own tag would drop.
    onClick = { if (!option.selected) onClick() },
    indent = indent,
    trailing = trailing,
)

/** One choice: its name, an optional second line, a tick when it is the one in use. */
@Composable
private fun LanguageRow(
    name: String,
    detail: String?,
    selected: Boolean,
    onClick: () -> Unit,
    indent: Dp = 0.dp,
    trailing: (@Composable () -> Unit)? = null,
    marker: String? = null,
) {
    val colors = KernTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = LanguageRowMinHeight)
            .padding(start = CardPadding + indent, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RowGap),
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = KernType.body, color = if (selected) colors.accent else colors.text)
            if (detail != null) {
                Text(detail, style = KernType.meta, color = colors.textMid, modifier = Modifier.padding(top = 2.dp))
            }
            if (marker != null) {
                Text(marker, style = KernType.meta, color = colors.textMid, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (selected) {
            Icon(KernIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(TrailingIconSize))
        }
        trailing?.invoke()
    }
}

/** The Activity this context belongs to. */
private fun Context.activity(): Activity =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().first()
