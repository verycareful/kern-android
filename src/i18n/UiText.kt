package dev.kern.i18n

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * Text a screen shows, held as a resource reference until the moment it is drawn, so a
 * view model or model class can name a message without owning a [Context] and the text
 * follows the language the app is showing.
 */
sealed interface UiText {
    /** A string resource with positional format arguments. An argument may itself be a [UiText]. */
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText

    /**
     * A plural resource. [count] selects the quantity form and is also passed as the first
     * format argument, followed by [args].
     */
    data class Quantity(@PluralsRes val id: Int, val count: Int, val args: List<Any> = emptyList()) : UiText

    /** Text that is not ours to translate: a file name, or a message a library produced. */
    data class Verbatim(val text: String) : UiText

    /** Several texts, one to a line. */
    data class Lines(val lines: List<UiText>) : UiText
}

fun uiText(@StringRes id: Int, vararg args: Any): UiText = UiText.Res(id, args.toList())

fun uiQuantity(@PluralsRes id: Int, count: Int, vararg args: Any): UiText = UiText.Quantity(id, count, args.toList())

fun uiVerbatim(text: String): UiText = UiText.Verbatim(text)

/** The text in the language of [context]. */
fun UiText.asString(context: Context): String = when (this) {
    is UiText.Res -> context.getString(id, *args.resolved(context))
    is UiText.Quantity -> context.resources.getQuantityString(id, count, count, *args.resolved(context))
    is UiText.Verbatim -> text
    is UiText.Lines -> lines.joinToString("\n") { it.asString(context) }
}

/** The text in the language the screen is showing. */
@Composable
fun UiText.asString(): String = asString(LocalContext.current)

private fun List<Any>.resolved(context: Context): Array<Any> =
    map { if (it is UiText) it.asString(context) else it }.toTypedArray()
