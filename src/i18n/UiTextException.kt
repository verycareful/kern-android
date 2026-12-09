package dev.kern.i18n

/**
 * A failure whose explanation is a [UiText], so the screen that shows it can say it in the
 * language the app is showing. [message] is the same sentence for logs and tests.
 */
class UiTextException(override val text: UiText, message: String) : IllegalArgumentException(message), HasUiText
