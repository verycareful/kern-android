package dev.kern.i18n

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * `res/xml/locales_config.xml` is what Android's per app language screen offers. It is written by
 * hand, because the build can only generate it from resource folders and the variants have none,
 * so it is held to the registry here.
 */
class LocaleConfigTest {

    private val android = "http://schemas.android.com/apk/res/android"

    private fun parse(path: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File(path)).documentElement

    private fun listed(): List<String> {
        val nodes = parse("res/xml/locales_config.xml").getElementsByTagName("locale")
        return (0 until nodes.length).map { (nodes.item(it) as Element).getAttributeNS(android, "name") }
    }

    @Test
    fun `the system is offered every language and variant of the registry, once each`() {
        val registry = Languages.all.flatMap { language -> listOf(language.tag) + language.variants.map { it.tag } }
        val listed = listed()
        assertEquals("tags listed twice", emptyList<String>(), listed.groupBy { it }.filter { it.value.size > 1 }.keys.toList())
        assertEquals(registry.sorted(), listed.sorted())
    }

    @Test
    fun `the default strings are declared as English`() {
        assertEquals("en", parse("res/xml/locales_config.xml").getAttributeNS(android, "defaultLocale"))
    }

    @Test
    fun `the manifest points the system at the list`() {
        val application = parse("AndroidManifest.xml").getElementsByTagName("application").item(0) as Element
        assertTrue(application.getAttributeNS(android, "localeConfig") == "@xml/locales_config")
    }
}
