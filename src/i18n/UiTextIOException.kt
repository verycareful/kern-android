package dev.kern.i18n

import java.io.IOException

/** A failure that carries its explanation as a [UiText], so a screen can say it in the language the app is showing. */
interface HasUiText {
    val text: UiText
}

/**
 * The message a [HasUiText] failure gives logs and code that reads it: verbatim text as it is, so a library's
 * own message survives, and otherwise the resource and its arguments.
 */
fun UiText.logText(): String = (this as? UiText.Verbatim)?.text ?: toString()

/** An I/O failure whose explanation is a [UiText]. */
class UiTextIOException(override val text: UiText) : IOException(text.logText()), HasUiText

/**
 * What to show for this failure: the [UiText] it carries when it carries one, otherwise the message the system
 * or a library gave, word for word, otherwise null.
 */
fun Throwable.uiReasonOrNull(): UiText? = (this as? HasUiText)?.text ?: message?.let(::uiVerbatim)

/** [uiReasonOrNull], or [noMessage] for a failure that gave no message. */
fun Throwable.uiReason(noMessage: UiText): UiText = uiReasonOrNull() ?: noMessage
