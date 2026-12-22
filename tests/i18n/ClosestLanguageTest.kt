package dev.kern.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which listed language or variant stands for a stored tag the app does not list as it is. */
class ClosestLanguageTest {

    /** The scripts the platform assumes for the tags these tests ask about. */
    private val assumed = mapOf(
        "de-LU" to "Latn", "de-AT" to "Latn", "sq-AL" to "Latn", "ps-PK" to "Arab", "zh-HK" to "Hant",
        "zh-CN" to "Hans", "zh-MO" to "Hant", "pa-PK" to "Arab", "es-EC" to "Latn", "xx" to "",
    )

    private fun closest(tag: String) = Languages.closest(tag, likelyScript = { assumed.getValue(it) })

    @Test
    fun `a country of a variant with another language code stands for that variant`() {
        // The variant's code names it on its own, so no script has to be assumed.
        fun variant(tag: String) = Languages.closest(tag, likelyScript = { error("asked about $it") })
        assertEquals("als", variant("als-AL"))
        assertEquals("tl", variant("tl-PH"))
        assertEquals("swb-Latn", variant("swb-KM"))
        assertEquals("qwh", variant("qwh-PE"))
        assertEquals("pbu", variant("pbu-PK-u-nu-latn"))
        assertEquals("als", variant("als-Latn-AL"))
    }

    @Test
    fun `a listed tag stands for itself`() {
        assertEquals("de", closest("de"))
        assertEquals("de-AT", closest("de-AT"))
        assertEquals("sr-Latn", closest("sr-Latn"))
    }

    @Test
    fun `a country the app does not list stands for its language`() {
        assertEquals("sq", closest("sq-AL"))
        assertEquals("de", closest("de-LU"))
        assertEquals("es", closest("es-EC"))
    }

    @Test
    fun `a tag that carries its script goes to the entry written in that script`() {
        assertEquals("sr-Latn", closest("sr-Latn-RS"))
        assertEquals("sr", closest("sr-Cyrl-RS"))
        assertEquals("zh-Hant", closest("zh-Hant-HK"))
        assertEquals("uz-Cyrl", closest("uz-Cyrl-UZ"))
    }

    @Test
    fun `a tag without a script takes the one the platform assumes for it`() {
        assertEquals("zh-Hant", closest("zh-HK"))
        assertEquals("zh-Hans-CN", closest("zh-CN"))
        assertEquals("zh-Hant", closest("zh-MO"))
    }

    @Test
    fun `a number or calendar choice does not change which entry it is`() {
        assertEquals("ps", closest("ps-PK-u-nu-latn"))
        assertEquals("de-AT", closest("de-AT-u-nu-latn"))
    }

    @Test
    fun `a variant is chosen when its country matches`() {
        assertEquals("zh-Hant-TW", closest("zh-Hant-TW-u-ca-roc"))
        assertEquals("de-AT", closest("de-Latn-AT"))
    }

    @Test
    fun `another script or an unknown language has no entry`() {
        assertNull(closest("pa-PK"))
        assertNull(closest("uz-Arab-AF"))
        assertNull(closest("xx"))
        assertNull(closest(""))
    }

    @Test
    fun `no language is listed twice in the same script`() {
        val keys = Languages.all.map { LanguageTags.languageOf(it.tag) to it.script }
        assertEquals(keys.distinct(), keys)
    }

    @Test
    fun `a country of a variant with another language code is applied under the base's code`() {
        assertEquals("sq-AL", Languages.underBaseCode("als-AL"))
        assertEquals("fil-PH", Languages.underBaseCode("tl-PH"))
        assertEquals("ps-PK-u-nu-latn", Languages.underBaseCode("pbu-PK-u-nu-latn"))
        assertEquals("sq-AL", Languages.underBaseCode("sq-AL"))
        assertEquals("de-LU", Languages.underBaseCode("de-LU"))
        assertEquals("", Languages.underBaseCode(""))
    }
}
