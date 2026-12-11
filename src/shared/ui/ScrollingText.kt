package dev.kern.shared.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle

/**
 * One line of app text that is never cut short: text wider than the space it is given is clipped at the
 * edge and a sideways drag shows the rest. A translation can run longer than the English it replaces, and
 * this keeps every word of it reachable. A tap still reaches a clickable parent; only a drag scrolls.
 * In a right to left layout the scroll starts at the right edge, where the text begins.
 */
@Composable
fun ScrollingText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
) {
    Text(
        text = text,
        modifier = modifier.horizontalScroll(rememberScrollState()),
        color = color,
        style = style,
        maxLines = 1,
        softWrap = false,
    )
}
