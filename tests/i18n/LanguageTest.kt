package dev.kern.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageTest {

    private fun language(tag: String, script: String, vararg variants: LanguageVariant, endonym: String? = null) =
        Language(tag, script, ReviewTier.MACHINE, "English name", endonym, variants.toList())

    @Test
    fun direction_follows_the_script() {
        assertEquals(TextDirection.RTL, language("ar", "Arab").direction)
        assertEquals(TextDirection.RTL, language("he", "Hebr").direction)
        assertEquals(TextDirection.RTL, language("dv", "Thaa").direction)
        assertEquals(TextDirection.LTR, language("de", "Latn").direction)
        assertEquals(TextDirection.LTR, language("hi", "Deva").direction)
    }

    @Test
    fun display_name_is_the_endonym_where_there_is_one() {
        assertEquals("Deutsch", language("de", "Latn", endonym = "Deutsch").displayName)
        assertEquals("English name", language("pau", "Latn").displayName)
    }

    @Test
    fun a_language_covers_its_own_tag_and_its_variants_whatever_the_spelling() {
        val de = language("de", "Latn", LanguageVariant("de-AT", "Austrian", null))
        assertTrue(de.covers("de"))
        assertTrue(de.covers("DE-at"))
        assertFalse(de.covers("de-CH"))
        assertFalse(de.covers("fr"))
    }

    @Test
    fun a_variant_is_applied_as_itself_when_it_shares_the_language_code() {
        val de = language("de", "Latn", LanguageVariant("de-AT", "Austrian", null))
        assertEquals("de-AT", de.appliedTag("de-AT"))
        assertEquals("de", de.appliedTag("de"))
    }

    @Test
    fun a_variant_with_another_language_code_is_applied_as_the_base() {
        val sq = language("sq", "Latn", LanguageVariant("als", "Tosk", null))
        assertEquals("sq", sq.appliedTag("als"))
    }

    @Test
    fun resource_qualifier_names_the_folder_of_the_base_tag() {
        assertEquals("b+pcm", language("pcm", "Latn").resourceQualifier)
        assertEquals("tr", language("tr", "Latn").resourceQualifier)
    }
}
