package dev.kern.i18n

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tags Android's app language screen stores once a country is picked, matched with the likely
 * script data of the device the test runs on.
 */
@RunWith(AndroidJUnit4::class)
class RegionPickInstrumentedTest {

    private fun closest(tag: String) = Languages.closest(tag, ::likelyScript)

    @Test
    fun stored_tags_tick_the_language_they_belong_to() {
        val expected = mapOf(
            "sq-AL" to "sq",
            "als-AL" to "als",
            "tl-PH" to "tl",
            "qwh-PE" to "qwh",
            "de-LU" to "de",
            "af-NA" to "af",
            "zh-Hant-HK" to "zh-Hant",
            "zh-Hant-TW" to "zh-Hant-TW",
            "zh-HK" to "zh-Hant",
            "sr-Latn-RS" to "sr-Latn",
            "ps-PK-u-nu-latn" to "ps",
            "pa-PK" to null,
        )
        assertEquals(expected, expected.keys.associateWith(::closest))
    }

    @Test
    fun every_listed_language_is_found_again_under_a_country_it_does_not_list() {
        // A country no language lists (Antarctica), with the entry's own script spelt out.
        val missed = Languages.all.filter { language ->
            val code = LanguageTags.languageOf(language.tag)
            closest("$code-${language.script}-AQ") != language.tag
        }
        assertEquals(emptyList<String>(), missed.map { it.tag })
    }
}
