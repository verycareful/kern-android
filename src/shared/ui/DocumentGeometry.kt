package dev.kern.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/** The direction the app's language reads, remembered where [DocumentGeometry] replaces it. */
private val LocalAppLayoutDirection = compositionLocalOf<LayoutDirection?> { null }

/**
 * Lays out content whose positions come from a document, such as a page or a slide: x is measured from
 * the left, and dragging right moves right, whichever way the app's language reads. A right to left
 * layout would mirror `Modifier.offset` and start alignment, which shows the document back to front
 * and makes a handle move against the finger.
 *
 * [rightToLeft] is for a part of a document that the file itself says runs from the right, such as a
 * paragraph or a table: start is then the right side.
 *
 * Text inside still runs by its own letters. Kern's own words and controls placed inside go in
 * [AppDirection].
 */
@Composable
fun DocumentGeometry(rightToLeft: Boolean = false, content: @Composable () -> Unit) {
    val app = LocalAppLayoutDirection.current ?: LocalLayoutDirection.current
    CompositionLocalProvider(
        LocalAppLayoutDirection provides app,
        LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content,
    )
}

/** Gives Kern's own controls inside [DocumentGeometry] the direction of the app's language again. */
@Composable
fun AppDirection(content: @Composable () -> Unit) {
    val app = LocalAppLayoutDirection.current ?: LocalLayoutDirection.current
    CompositionLocalProvider(LocalLayoutDirection provides app, content = content)
}
