package dev.kern.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageSearchTest {

    private fun tags(query: String) = LanguageSearch.search(query).map { it.tag }

    @Test
    fun an_empty_query_returns_every_language_in_order() {
        assertEquals(Languages.all, LanguageSearch.search(""))
        assertEquals(Languages.all, LanguageSearch.search("   "))
    }

    @Test
    fun finds_by_english_name_endonym_and_tag() {
        assertTrue("de" in tags("german"))
        assertTrue("de" in tags("deutsch"))
        assertTrue("pcm" in tags("pcm"))
    }

    @Test
    fun finds_by_a_variant_name_or_tag() {
        assertTrue("de" in tags("austria"))
        assertTrue("sq" in tags("gheg"))
        assertTrue("es" in tags("es-029"))
    }

    @Test
    fun ignores_case_and_accents() {
        assertTrue("mi" in tags("MAORI"))
        assertTrue("es" in tags("espanol"))
        assertTrue("fr" in tags("FRANCAIS"))
    }

    @Test
    fun names_that_start_with_the_query_come_first() {
        val result = tags("ger")
        assertEquals("de", result.first())
    }

    @Test
    fun a_query_nothing_matches_gives_an_empty_list() {
        assertEquals(emptyList<String>(), tags("zzzzqq"))
    }

    @Test
    fun searches_the_list_it_is_given() {
        val only = listOf(Language("xx", "Latn", ReviewTier.MACHINE, "Testish", "Testisch"))
        assertEquals(listOf("xx"), LanguageSearch.search("testis", only).map { it.tag })
        assertEquals(emptyList<String>(), LanguageSearch.search("german", only).map { it.tag })
    }
}
