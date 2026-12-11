package dev.kern.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LowConfidenceNoticeTest {

    private val assumed = mapOf("gil-KI" to "Latn", "de-DE" to "Latn", "xx" to "")

    private fun likely(tag: String) = assumed.getValue(tag)

    private fun ask(
        chosen: String = AppLocale.SYSTEM_DEFAULT,
        phone: String = "gil",
        answered: String = "",
    ) = LowConfidenceNotice.languageToAsk(chosen, phone, answered, ::likely)?.tag

    @Test
    fun a_phone_in_one_of_the_lowest_confidence_languages_is_asked() {
        assertEquals("gil", ask())
    }

    @Test
    fun a_regional_form_of_such_a_language_is_asked_about_the_language() {
        assertEquals("gil", ask(phone = "gil-KI"))
    }

    @Test
    fun a_language_picked_in_the_app_or_on_the_system_screen_is_not_asked_about() {
        assertNull(ask(chosen = "gil"))
    }

    @Test
    fun a_language_with_only_low_confidence_is_not_asked_about() {
        assertNull(ask(phone = "ay"))
    }

    @Test
    fun a_language_with_no_caveat_is_not_asked_about() {
        assertNull(ask(phone = "de"))
        assertNull(ask(phone = "de-DE"))
    }

    @Test
    fun a_language_the_registry_does_not_list_is_not_asked_about() {
        assertNull(ask(phone = "xx"))
    }

    @Test
    fun the_question_is_asked_once_per_language() {
        assertNull(ask(answered = "gil"))
        assertEquals("ve", ask(phone = "ve", answered = "gil"))
    }
}
