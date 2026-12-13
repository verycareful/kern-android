package dev.kern.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LanguageTagsTest {

    @Test
    fun old_language_codes_become_the_current_ones() {
        assertEquals("he", LanguageTags.canonical("iw"))
        assertEquals("id", LanguageTags.canonical("in"))
        assertEquals("he-IL", LanguageTags.canonical("iw-IL"))
        assertEquals("yi", LanguageTags.canonical("ji"))
    }

    @Test
    fun a_string_that_is_not_a_tag_is_empty() {
        assertEquals("", LanguageTags.canonical(""))
        assertEquals("", LanguageTags.canonical("not a tag"))
    }

    @Test
    fun the_language_is_the_first_subtag_in_lower_case() {
        assertEquals("zh", LanguageTags.languageOf("zh-Hans-CN"))
        assertEquals("pcm", LanguageTags.languageOf("PCM"))
        assertEquals("he", LanguageTags.languageOf("iw"))
    }

    @Test
    fun resource_qualifier_uses_the_short_form_only_where_android_accepts_it() {
        assertEquals("de", LanguageTags.resourceQualifier("de"))
        assertEquals("pt-rBR", LanguageTags.resourceQualifier("pt-BR"))
        assertEquals("b+pcm", LanguageTags.resourceQualifier("pcm"))
        assertEquals("b+zh+Hans", LanguageTags.resourceQualifier("zh-Hans"))
        assertEquals("b+zh+Hans+CN", LanguageTags.resourceQualifier("zh-Hans-CN"))
        assertEquals("b+es+029", LanguageTags.resourceQualifier("es-029"))
        assertEquals("b+sr+Latn", LanguageTags.resourceQualifier("sr-Latn"))
        assertEquals("iw", LanguageTags.resourceQualifier("he"))
        assertEquals("iw", LanguageTags.resourceQualifier("iw"))
        assertEquals("in", LanguageTags.resourceQualifier("id"))
        assertEquals("iw-rIL", LanguageTags.resourceQualifier("he-IL"))
    }

    @Test
    fun resource_qualifier_rejects_a_string_that_is_not_a_tag() {
        assertThrows(IllegalArgumentException::class.java) { LanguageTags.resourceQualifier("not a tag") }
    }
}
