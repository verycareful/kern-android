package dev.kern.editors.markdown

import java.io.File
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Markdown saves no direction, so each piece of text goes by its first letter. A list, quote or
 * alert states the direction it gets that way, which puts its indent and bar on the right side.
 */
class MarkdownDirectionTest {

    private fun dirs(source: String, selector: String) =
        Jsoup.parseBodyFragment(MarkdownRenderer().render(source).body).select(selector).map { it.attr("dir") }

    @Test
    fun aList_readsTheWayItsFirstLetterDoes() {
        assertEquals(listOf("rtl"), dirs("- 1 שלום\n- hello", "ul"))
        assertEquals(listOf("ltr"), dirs("1. hello\n2. שלום", "ol"))
        assertEquals(listOf("rtl", "ltr"), dirs("- **שלום**\n  - hello", "ul"))
    }

    @Test
    fun aQuoteAndAnAlert_readTheWayTheirFirstLetterDoes() {
        assertEquals(listOf("rtl"), dirs("> مرحبا", "blockquote"))
        assertEquals(listOf("ltr"), dirs("> hello", "blockquote"))
        assertEquals(listOf("rtl"), dirs("> [!NOTE]\n> مرحبا", ".markdown-alert"))
    }

    @Test
    fun aListWithNoLetters_statesNoDirection() {
        assertEquals(listOf(""), dirs("- 1\n- 2", "ul"))
    }

    @Test
    fun theStylesheet_letsEachTextGoByItsFirstLetter_andPutsIndentsOnTheLeadingSide() {
        val css = File("assets/preview/preview.css").readText()
        assertTrue(css.contains("unicode-bidi: plaintext"))
        for (side in listOf("padding-left", "border-left", "margin-left")) assertFalse(side, css.contains(side))
    }
}
