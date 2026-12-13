package dev.kern.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType

/** A one line search box with a magnifier, a [hint] while empty and a button that clears it. */
@Composable
fun KernSearchField(query: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val colors = KernTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = KernTheme.density.screenPadding)
            .height(46.dp)
            .border(1.dp, colors.border, RoundedCornerShape(KernRadius.field))
            .background(colors.surface, RoundedCornerShape(KernRadius.field))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(KernIcons.Search, contentDescription = null, tint = colors.textMid, modifier = Modifier.size(19.dp))
        Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            if (query.isEmpty()) {
                Text(hint, color = colors.textMid, style = KernType.body.copy(fontWeight = FontWeight.Normal))
            }
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = KernType.body.copy(color = colors.text, fontWeight = FontWeight.Normal),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            KernIconButton(KernIcons.Close, stringResource(R.string.browser_clear_search), { onChange("") }, iconSize = 18.dp)
        }
    }
}
