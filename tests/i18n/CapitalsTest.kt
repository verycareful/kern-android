package dev.kern.i18n

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35])
class CapitalsTest {

    private fun capitals(text: String, tag: String) = Capitals.of(text, Locale.forLanguageTag(tag))

    @Test
    fun turkish_and_azerbaijani_keep_the_dot_on_the_capital_i() {
        assertEquals("İZİNLER IŞIK", capitals("izinler ışık", "tr"))
        assertEquals("İZİNLƏR", capitals("izinlər", "az"))
    }

    @Test
    fun other_languages_use_the_capital_i_without_a_dot() {
        assertEquals("PINNED", capitals("Pinned", "en"))
    }

    @Test
    fun greek_drops_accents_but_keeps_the_word_for_or_and_marks_separate_vowels() {
        assertEquals(
            "ΠΡΟΣΦΑΤΑ Ή ΜΑΪΟΥ ΑΫΛΟ",
            capitals("Πρόσφατα ή Μαΐου άυλο", "el"),
        )
    }

    @Test
    fun georgian_letters_are_never_capitalised() {
        assertEquals("ქართული", capitals("ქართული", "ka"))
        assertEquals("ქართული", capitals("ქართული", "en"))
    }

    @Test
    fun the_rest_of_a_label_with_georgian_letters_is_still_capitalised() {
        assertEquals("PDF ქართული FILES · 3", capitals("pdf ქართული files · 3", "ka"))
    }
}
