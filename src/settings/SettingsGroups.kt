package dev.kern.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.kern.shared.DocumentFormat
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.theme.AccentColor
import dev.kern.shared.theme.Density
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.theme.ThemeMode
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernDivider
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.KernSegmented
import dev.kern.shared.ui.KernToggle
import dev.kern.shared.ui.SegmentItem
import dev.kern.R
import androidx.compose.ui.res.stringResource

// The grouped Settings sections (Appearance, Accent, Files, Privacy, About). They
// use the row/group primitives and shared constants from SettingsScreen.kt, the
// storage-access state from SettingsStorage.kt, and links from SettingsLinks.kt.

@Composable
internal fun AppearanceGroup(
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    density: Density,
    onDensity: (Density) -> Unit,
    textPercent: Int,
    onTextPercent: (Int) -> Unit,
    language: String,
    onOpenLanguage: () -> Unit,
) {
    var pickingTextSize by remember { mutableStateOf(false) }
    if (pickingTextSize) {
        TextSizeSheet(textPercent, onPick = { onTextPercent(it); pickingTextSize = false }, onDismiss = { pickingTextSize = false })
    }
    SettingsGroup(stringResource(R.string.settings_group_appearance)) {
        val themeIcon = if (KernTheme.colors.dark) KernIcons.Moon else KernIcons.Sun
        SettingsRow(
            icon = themeIcon,
            label = stringResource(R.string.settings_theme),
            sublabel = stringResource(R.string.settings_theme_sub),
            trailing = {
                KernSegmented(
                    items = ThemeMode.entries.map { SegmentItem(it.segmentLabel()) },
                    selectedIndex = ThemeMode.entries.indexOf(themeMode),
                    onSelect = { onThemeMode(ThemeMode.entries[it]) },
                )
            },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.List,
            label = stringResource(R.string.settings_density),
            sublabel = stringResource(R.string.settings_density_sub),
            trailing = {
                KernSegmented(
                    items = Density.entries.map { SegmentItem(it.segmentLabel()) },
                    selectedIndex = Density.entries.indexOf(density),
                    onSelect = { onDensity(Density.entries[it]) },
                )
            },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.FontSize,
            label = stringResource(R.string.settings_text_size),
            sublabel = "${stringResource(R.string.format_markdown)} \u00b7 ${stringResource(R.string.format_text)}",
            onClick = { pickingTextSize = true },
            trailing = { TrailingMeta(stringResource(R.string.common_zoom_percent, textPercent)) },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Globe,
            label = stringResource(R.string.settings_language),
            sublabel = language,
            onClick = onOpenLanguage,
            trailing = { TrailingIcon(KernIcons.Chevron) },
        )
    }
}

/** The text sizes to pick from; the list scrolls where it is taller than the screen. */
@Composable
private fun TextSizeSheet(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val colors = KernTheme.colors
    KernBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.settings_text_size)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup().padding(bottom = SheetBottomPadding)) {
            for (percent in KernSettings.TEXT_PERCENTS) {
                val selected = percent == current
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected, role = Role.RadioButton, onClick = { onPick(percent) })
                        .background(if (selected) colors.accentSoft else Color.Transparent)
                        .padding(horizontal = SheetRowSide, vertical = SheetRowEnd),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.common_zoom_percent, percent),
                        style = KernType.body,
                        color = if (selected) colors.accent else colors.text,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) Icon(KernIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(TrailingIconSize))
                }
            }
        }
    }
}

private val SheetBottomPadding = 20.dp
private val SheetRowSide = 22.dp
private val SheetRowEnd = 12.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccentGroup(accent: AccentColor, onAccent: (AccentColor) -> Unit) {
    val colors = KernTheme.colors
    SettingsGroup(stringResource(R.string.settings_group_accent)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = CardPadding, vertical = CardPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = RowGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.settings_accent_color), style = KernType.body, color = colors.text, modifier = Modifier.weight(1f))
                TrailingMeta(stringResource(accent.nameRes))
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SwatchGap),
                verticalArrangement = Arrangement.spacedBy(SwatchGap),
            ) {
                AccentColor.entries.forEach { entry ->
                    AccentSwatchButton(entry = entry, selected = entry == accent, onClick = { onAccent(entry) })
                }
            }
        }
    }
}

@Composable
private fun AccentSwatchButton(entry: AccentColor, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(AccentSwatch)
            .then(if (selected) Modifier.border(AccentRingWidth, entry.color, CircleShape).padding(AccentRingWidth) else Modifier)
            .clip(CircleShape)
            .background(entry.color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(KernIcons.Check, contentDescription = stringResource(entry.nameRes), tint = Color.White, modifier = Modifier.size(AccentCheckSize))
        }
    }
}

@Composable
internal fun FilesGroup(
    scanDocuments: Boolean,
    onScanDocuments: (Boolean) -> Unit,
    scanDownloads: Boolean,
    onScanDownloads: (Boolean) -> Unit,
) {
    val colors = KernTheme.colors
    SettingsGroup(stringResource(R.string.settings_group_files)) {
        SettingsRow(
            icon = KernIcons.Folder,
            label = stringResource(R.string.settings_scan_documents),
            sublabel = SCAN_DOCUMENTS_PATH,
            trailing = { KernToggle(checked = scanDocuments, onCheckedChange = onScanDocuments) },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Download,
            label = stringResource(R.string.settings_scan_downloads),
            sublabel = SCAN_DOWNLOADS_PATH,
            trailing = { KernToggle(checked = scanDownloads, onCheckedChange = onScanDownloads) },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Doc,
            label = stringResource(R.string.settings_in_place),
            sublabel = stringResource(R.string.settings_in_place_sub),
            trailing = { Icon(KernIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(TrailingIconSize)) },
        )
    }
}

@Composable
internal fun PrivacyGroup() {
    val colors = KernTheme.colors
    val grantedColor = KernTheme.formatColor(DocumentFormat.EXCEL)
    val (storageGranted, requestStorage) = rememberStorageAccess()
    SettingsGroup(stringResource(R.string.settings_group_privacy)) {
        // Locked off: Kern declares zero network permissions, so this is a guarantee, not a toggle.
        SettingsRow(
            icon = KernIcons.WifiOff,
            label = stringResource(R.string.settings_network),
            sublabel = stringResource(R.string.settings_network_sub),
            trailing = { KernToggle(checked = false, onCheckedChange = {}, locked = true) },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Lock,
            label = stringResource(R.string.settings_storage),
            sublabel = stringResource(if (storageGranted) R.string.settings_storage_scoped else R.string.settings_storage_grant),
            onClick = if (storageGranted) null else requestStorage,
            trailing = {
                TrailingMeta(
                    stringResource(if (storageGranted) R.string.settings_granted else R.string.settings_not_granted),
                    color = if (storageGranted) grantedColor else colors.danger,
                    bold = true,
                )
            },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Info,
            label = stringResource(R.string.settings_analytics),
            sublabel = stringResource(R.string.settings_analytics_sub),
            trailing = { KernToggle(checked = false, onCheckedChange = {}, locked = true) },
        )
    }
}

@Composable
internal fun AboutGroup(onShowLicense: () -> Unit, onShowNotices: () -> Unit) {
    val context = LocalContext.current
    SettingsGroup(stringResource(R.string.settings_group_about)) {
        SettingsRow(
            icon = KernIcons.Info,
            label = stringResource(R.string.settings_version),
            sublabel = stringResource(R.string.settings_version_alpha),
            trailing = { TrailingMeta(APP_VERSION, color = KernTheme.colors.textDim) },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Doc,
            label = stringResource(R.string.settings_license),
            sublabel = stringResource(R.string.settings_license_sub),
            onClick = onShowLicense,
            trailing = { TrailingMeta(LICENSE_LABEL) },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.List,
            label = stringResource(R.string.settings_notices),
            sublabel = stringResource(R.string.settings_notices_sub),
            onClick = onShowNotices,
            trailing = { TrailingIcon(KernIcons.Chevron) },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Github,
            label = stringResource(R.string.settings_source),
            sublabel = SOURCE_URL,
            onClick = { openUrl(context, SOURCE_URL) },
            trailing = { TrailingIcon(KernIcons.Link) },
        )
        KernDivider()
        SettingsRow(
            icon = KernIcons.Page,
            label = stringResource(R.string.settings_pdf_engine),
            sublabel = "kernkraft, AGPL-3.0",
            onClick = { openUrl(context, KERNKRAFT_URL) },
            trailing = { TrailingIcon(KernIcons.Chevron) },
        )
    }
}

@Composable
private fun ThemeMode.segmentLabel(): String = stringResource(
    when (this) {
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
        ThemeMode.AUTO -> R.string.theme_auto
    },
)

@Composable
private fun Density.segmentLabel(): String = stringResource(
    when (this) {
        Density.COMPACT -> R.string.density_compact
        Density.COZY -> R.string.density_cozy
    },
)
