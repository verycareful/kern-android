package dev.kern.i18n

import java.text.Bidi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {

    private val all = Languages.all

    @Test
    fun every_tag_is_well_formed_and_already_canonical() {
        for (language in all) {
            assertEquals("tag of ${language.englishName}", LanguageTags.canonical(language.tag), language.tag)
            for (variant in language.variants) {
                assertEquals("tag of ${variant.englishName}", LanguageTags.canonical(variant.tag), variant.tag)
            }
        }
    }

    @Test
    fun no_tag_appears_twice_among_languages_and_variants() {
        val tags = all.flatMap { listOf(it.tag) + it.variants.map { v -> v.tag } }
        assertEquals("duplicates: ${tags.groupBy { it }.filterValues { it.size > 1 }.keys}", tags.size, tags.toSet().size)
    }

    @Test
    fun no_two_languages_share_a_resource_folder() {
        val folders = all.map { it.resourceQualifier }
        assertEquals("duplicates: ${folders.groupBy { it }.filterValues { it.size > 1 }.keys}", folders.size, folders.toSet().size)
    }

    @Test
    fun a_script_written_into_the_tag_is_the_script_of_the_entry() {
        for (language in all) {
            val inTag = language.tag.split('-').drop(1).firstOrNull { it.length == 4 }
            if (inTag != null) assertEquals(language.tag, inTag, language.script)
        }
    }

    @Test
    fun names_are_filled_in_and_a_missing_endonym_is_null_not_empty() {
        for (language in all) {
            assertTrue(language.tag, language.englishName.isNotBlank())
            assertTrue(language.tag, language.endonym == null || language.endonym.isNotBlank())
            for (variant in language.variants) {
                assertTrue(variant.tag, variant.englishName.isNotBlank())
                assertTrue(variant.tag, variant.endonym == null || variant.endonym.isNotBlank())
            }
        }
    }

    @Test
    fun the_right_to_left_languages_are_exactly_these() {
        val expected = setOf("ar", "ur", "fa", "ps", "ckb", "pnb-Arab", "azb-Arab", "he", "dv")
        assertEquals(expected, all.filter { it.direction == TextDirection.RTL }.map { it.tag }.toSet())
    }

    @Test
    fun an_endonym_starts_in_the_direction_the_registry_gives() {
        for (language in all) {
            val name = language.endonym ?: continue
            val leftToRight = Bidi(name, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()
            assertEquals("direction of ${language.tag}", language.direction == TextDirection.LTR, leftToRight)
        }
    }

    private val lowestConfidence = setOf(
        "mh", "sg", "pau", "gil", "ve", "tvl", "nr", "zgh", "shi", "tzm", "mg", "gn", "mos",
    )

    private val lowConfidence = setOf(
        "ay", "azb-Arab", "bm", "bi", "ny", "nso", "nd", "quz", "sm", "om", "dz", "dv", "fj", "ts", "to", "tn",
        "uz-Cyrl", "crs", "sn", "st", "ss", "kab", "ti", "lo", "lb", "rn", "rw", "km",
    )

    @Test
    fun the_languages_with_the_lowest_confidence_are_these_thirteen() {
        val tags = all.filter { it.review == ReviewTier.LOWEST_CONFIDENCE }.map { it.tag }.toSet()
        assertEquals(lowestConfidence, tags)
    }

    @Test
    fun the_languages_with_low_confidence_are_these_twenty_eight() {
        val tags = all.filter { it.review == ReviewTier.LOW_CONFIDENCE }.map { it.tag }.toSet()
        assertEquals(lowConfidence, tags)
    }

    @Test
    fun every_other_language_carries_no_caveat() {
        val flagged = lowestConfidence + lowConfidence
        for (language in all.filter { it.tag !in flagged }) {
            assertEquals(language.tag, ReviewTier.MACHINE, language.review)
        }
    }

    @Test
    fun find_returns_the_language_for_a_base_tag_or_a_variant() {
        assertEquals("de", Languages.find("de-CH")?.tag)
        assertEquals("sq", Languages.find("aln")?.tag)
        assertEquals("sw", Languages.find("swb-Latn")?.tag)
        assertEquals("sr-Latn", Languages.find("sr-Latn")?.tag)
        assertEquals("sr", Languages.find("sr")?.tag)
        assertNotNull(Languages.find("pcm"))
        assertEquals(null, Languages.find("xx"))
    }

    @Test
    fun the_maintainers_list_is_all_there() {
        val names = all.flatMap { listOf(it.englishName) + it.variants.map { v -> v.englishName } }.joinToString("|")
        for (wanted in listOf("Hausa", "Tok Pisin", "Bislama", "Tuvaluan", "Gilbertese", "Mooré", "Palauan", "Tetum", "Dzongkha")) {
            assertTrue("missing $wanted", names.contains(wanted))
        }
        assertTrue("fewer languages than the list names: ${all.size}", all.size >= 120)
    }
}
