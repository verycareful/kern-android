package dev.kern.settings

import dev.kern.i18n.AppLocale
import dev.kern.i18n.Languages
import java.text.Collator
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagePickerModelTest {

    /** Names as the platform would give them in a German interface, for the few tags a test asks about. */
    private val germanNames = mapOf("de" to "Deutsch", "ja" to "Japanisch", "de-AT" to "Österreichisches Deutsch")

    /** The scripts the platform assumes for the tags these tests store. */
    private val assumed = mapOf("de-AT" to "Latn", "de-LU" to "Latn", "sq-AL" to "Latn", "zh-HK" to "Hant", "xx" to "")

    private fun likely(tag: String) = assumed.getValue(tag)

    private fun model(names: Map<String, String> = emptyMap()) =
        LanguagePickerModel(uiLocale = Locale.ENGLISH, platformName = { names[it] ?: "" }, likelyScript = ::likely)

    /** The platform's country names: Albanian ones where it has them, nothing for `ZZ`. */
    private val countries = mapOf("AL" to listOf("Shqipëri", "Albania"), "LU" to listOf("LU", "Luxembourg"), "HK" to listOf("香港"))

    private fun settingsName(tag: String) =
        chosenLanguageName(tag, ::likely, countryNames = { region, _ -> countries[region] ?: listOf(region, "") })

    private fun state(query: String = "", picked: String = AppLocale.SYSTEM_DEFAULT, toggled: Set<String> = emptySet()) =
        model().state(query, picked, toggled)

    private fun LanguagePickerState.entry(tag: String) = entries.single { it.option.tag == tag }

    private fun LanguagePickerState.selectedTags() =
        entries.flatMap { listOf(it.option) + it.variants }.filter { it.selected }.map { it.tag }

    @Test
    fun `with no search the phone's language comes first and every language is listed`() {
        val state = state()
        assertTrue(state.showSystemDefault)
        assertTrue(state.systemDefaultSelected)
        assertEquals(Languages.all.size, state.entries.size)
        assertEquals(emptyList<String>(), state.selectedTags())
        assertNull(state.unlisted)
    }

    @Test
    fun `languages are sorted by the name shown first`() {
        val names = state().entries.map { it.option.name }
        assertEquals(names.sortedWith(Collator.getInstance(Locale.ENGLISH)), names)
    }

    @Test
    fun `a language shows its own name, or the English one where none is on record`() {
        assertEquals("Deutsch", state().entry("de").option.name)
        assertEquals("Tok Pisin", state().entry("tpi").option.name)
    }

    @Test
    fun `the chosen language is the only one ticked`() {
        val state = state(picked = "ta")
        assertEquals(listOf("ta"), state.selectedTags())
        assertFalse(state.systemDefaultSelected)
        assertFalse(state.entry("ta").expanded)
    }

    @Test
    fun `a chosen variant is ticked and its language opens to show it`() {
        val state = state(picked = "en-GB")
        assertEquals(listOf("en-GB"), state.selectedTags())
        assertTrue(state.entry("en").expanded)
    }

    @Test
    fun `a variant applied as its base is the one ticked`() {
        for ((picked, base) in listOf("als" to "sq", "als-AL" to "sq", "hyw" to "hy")) {
            val state = state(picked = picked)
            assertEquals(picked, listOf(picked.substringBefore('-')), state.selectedTags())
            assertTrue(picked, state.entry(base).expanded)
            assertEquals(picked, null, state.unlisted)
        }
    }

    @Test
    fun `a country picked on the system screen ticks its language`() {
        val state = state(picked = "sq-AL")
        assertEquals(listOf("sq"), state.selectedTags())
        assertNull(state.unlisted)
        assertFalse(state.systemDefaultSelected)
    }

    @Test
    fun `a stored tag no entry stands for is shown as it is and nothing else is ticked`() {
        for (tag in listOf("uz-Arab", "xx")) {
            val state = state(picked = tag)
            assertEquals(tag, state.unlisted)
            assertEquals(tag, emptyList<String>(), state.selectedTags())
            assertFalse(state.systemDefaultSelected)
        }
    }

    @Test
    fun `a search keeps only matching languages and drops the phone's language row`() {
        val state = state(query = "german")
        assertEquals(listOf("de"), state.entries.map { it.option.tag })
        assertFalse(state.showSystemDefault)
    }

    @Test
    fun `an unlisted tag is not part of search results`() {
        assertNull(state(query = "german", picked = "xx").unlisted)
    }

    @Test
    fun `a search finds the name in the interface language`() {
        val found = model(germanNames).state("japanisch", AppLocale.SYSTEM_DEFAULT, emptySet())
        assertEquals(listOf("ja"), found.entries.map { it.option.tag })
    }

    @Test
    fun `a search that only a variant answers opens its language`() {
        val state = state(query = "austria")
        assertTrue(state.entry("de").expanded)
    }

    @Test
    fun `a search the language itself answers leaves it closed`() {
        assertFalse(state(query = "german").entry("de").expanded)
    }

    @Test
    fun `tapping the arrow opens a closed language and closes an open one`() {
        assertTrue(state(toggled = setOf("de")).entry("de").expanded)
        assertFalse(state(picked = "en-GB", toggled = setOf("en")).entry("en").expanded)
    }

    @Test
    fun `a search that matches nothing lists nothing`() {
        assertEquals(emptyList<LanguageEntry>(), state(query = "qqqq").entries)
    }

    @Test
    fun `the interface language name is the second line, and is left out when it repeats the first`() {
        val entries = model(germanNames).state("", AppLocale.SYSTEM_DEFAULT, emptySet())
        assertEquals("Japanisch", entries.entry("ja").option.localName)
        assertNull(entries.entry("de").option.localName)
    }

    @Test
    fun `a language with a caveat carries the low confidence marker, and so do its variants`() {
        val state = state()
        assertTrue(state.entry("gil").option.lowConfidence)
        assertTrue(state.entry("ay").option.lowConfidence)
        val quechua = state.entry("quz")
        assertTrue(quechua.variants.isNotEmpty())
        assertTrue(quechua.variants.all { it.lowConfidence })
    }

    @Test
    fun `a language with no caveat carries no marker`() {
        val state = state()
        assertFalse(state.entry("de").option.lowConfidence)
        assertFalse(state.entry("en").option.lowConfidence)
        assertTrue(state.entry("en").variants.none { it.lowConfidence })
    }

    @Test
    fun `the note about the interface language shows only when the interface is in a flagged language`() {
        fun noteFor(tag: String) = LanguagePickerModel(
            uiLocale = Locale.forLanguageTag(tag),
            platformName = { "" },
            likelyScript = ::likely,
        ).state("", AppLocale.SYSTEM_DEFAULT, emptySet()).interfaceLowConfidence
        assertTrue(noteFor("gil"))
        assertTrue(noteFor("ay"))
        assertFalse(noteFor("de"))
        assertFalse(noteFor("en"))
    }

    @Test
    fun `the settings row names the chosen language or variant in that language`() {
        assertEquals("Deutsch", settingsName("de"))
        assertEquals("English (United Kingdom)", settingsName("en-GB"))
        assertEquals("Tok Pisin", settingsName("tpi"))
    }

    @Test
    fun `the settings row names a variant applied as its base`() {
        assertEquals("Albanian (Tosk)", settingsName("als"))
        assertEquals("Albanian (Tosk) · Shqipëri", settingsName("als-AL"))
    }

    @Test
    fun `the settings row adds the country picked on the system screen`() {
        val albanian = Languages.all.single { it.tag == "sq" }.displayName
        assertEquals("$albanian · Shqipëri", settingsName("sq-AL"))
        val traditional = Languages.all.single { it.tag == "zh-Hant" }.displayName
        assertEquals("$traditional · 香港", settingsName("zh-HK"))
    }

    @Test
    fun `a country without a name in the language takes the next name on offer`() {
        assertEquals("Deutsch · Luxembourg", settingsName("de-LU"))
    }

    @Test
    fun `a country with no name at all is left out rather than shown as a code`() {
        assertEquals("Deutsch", settingsName("de-Latn-ZZ"))
    }

    @Test
    fun `a variant that already names its country is not given it again`() {
        assertEquals("Deutsch (Österreich)", settingsName("de-AT-u-nu-latn"))
    }

    @Test
    fun `the settings row shows a tag no entry stands for as it is`() {
        assertEquals("xx", settingsName("xx"))
    }

    @Test
    fun `a name the platform does not have falls back to English`() {
        assertEquals("Tuvaluan", nameOrEnglish("", "tvl", "Tuvaluan"))
        assertEquals("Tuvaluan", nameOrEnglish("tvl", "tvl", "Tuvaluan"))
        assertEquals("Tuvaluan", nameOrEnglish("tvl (Tuvalu)", "tvl", "Tuvaluan"))
        assertEquals("Hebrew", nameOrEnglish("iw", "he", "Hebrew"))
    }

    @Test
    fun `a name with a raw region or script code in it falls back to English`() {
        assertEquals("Spanish (Caribbean)", nameOrEnglish("Spanisch (029)", "es-029", "Spanish (Caribbean)"))
        assertEquals("Serbian (Latin)", nameOrEnglish("Serbisch (Latn)", "sr-Latn", "Serbian (Latin)"))
        assertEquals("German (Austria)", nameOrEnglish("German (AT)", "de-AT", "German (Austria)"))
    }

    @Test
    fun `a real name is kept even when a word in it is spelt like a code`() {
        assertEquals("alemán de Suiza", nameOrEnglish("alemán de Suiza", "de-CH", "German (Switzerland)"))
        assertEquals("Japanisch", nameOrEnglish("Japanisch", "ja", "Japanese"))
    }
}
