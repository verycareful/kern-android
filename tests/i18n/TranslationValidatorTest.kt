package dev.kern.i18n

import android.icu.text.PluralRules
import dev.kern.i18n.TranslationProblem.Kind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every translation in `res/` passes the validator, and the validator catches each fault it is
 * for: every fixture below is a good German or Arabic file with one fault put in.
 *
 * Plural categories come from the platform's ICU, the rules Android itself picks a form by.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TranslationValidatorTest {

    private val validator = TranslationValidator(Languages.all) { PluralRules.forLocale(it).keywords }

    private val english = folder("values", """
        <string name="app_name" translatable="false">Kern</string>
        <string name="format_pdf" translatable="false">PDF</string>
        <string name="greeting">Hello</string>
        <string name="open_in_kern">Open %1${'$'}s in Kern as a PDF</string>
        <string name="moved">Moved %1${'$'}s to %2${'$'}s</string>
        <string name="zoom">%1${'$'}d%%</string>
        <string name="ratio">%1${'$'}.1f times</string>
        <string name="meta">"  ·  %1${'$'}s"</string>
        <plurals name="files">
            <item quantity="one">%1${'$'}d file</item>
            <item quantity="other">%1${'$'}d files</item>
        </plurals>
    """)

    private val german = """
        <string name="greeting">Hallo</string>
        <string name="open_in_kern">%1${'$'}s in Kern als PDF öffnen</string>
        <string name="moved">Nach %2${'$'}s verschoben: %1${'$'}s</string>
        <string name="zoom">%1${'$'}d %%</string>
        <string name="ratio">%1${'$'}.1f-mal</string>
        <string name="meta">"  ·  %1${'$'}s"</string>
        <plurals name="files">
            <item quantity="one">%1${'$'}d Datei</item>
            <item quantity="other">%1${'$'}d Dateien</item>
        </plurals>
    """

    private val arabic = """
        <string name="greeting">مرحبا</string>
        <string name="open_in_kern">فتح %1${'$'}s في Kern كملف PDF</string>
        <string name="moved">نُقل %1${'$'}s إلى %2${'$'}s</string>
        <string name="zoom">%1${'$'}d٪</string>
        <string name="ratio">%1${'$'}.1f مرة</string>
        <string name="meta">"  ·  %1${'$'}s"</string>
        <plurals name="files">
            <item quantity="zero">لا ملفات</item>
            <item quantity="one">ملف واحد</item>
            <item quantity="two">ملفان</item>
            <item quantity="few">%1${'$'}d ملفات</item>
            <item quantity="many">%1${'$'}d ملفًا</item>
            <item quantity="other">%1${'$'}d ملف</item>
        </plurals>
    """

    private fun folder(name: String, body: String) =
        ResourceFolder(name, mapOf("strings.xml" to "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>$body</resources>"))

    private fun problems(vararg folders: ResourceFolder) = validator.validate(english, folders.toList())

    /** German with [old] replaced by [new]; fails if [old] is not in the file. */
    private fun germanWith(old: String, new: String): ResourceFolder {
        assertTrue("fixture text not found: $old", old in german)
        return folder("values-de", german.replace(old, new))
    }

    private fun assertOnly(kind: Kind, folder: ResourceFolder) {
        val found = problems(folder)
        assertEquals(found.joinToString("\n"), listOf(kind), found.map { it.kind })
    }

    @Test
    fun `the translations of the app pass`() {
        val found = validator.validate(File("res"))
        assertEquals(found.joinToString("\n"), emptyList<TranslationProblem>(), found)
    }

    @Test
    fun `good translations pass, with reordered placeholders and plural forms that write the number out`() {
        val found = problems(folder("values-de", german), folder("values-ar", arabic))
        assertEquals(found.joinToString("\n"), emptyList<TranslationProblem>(), found)
    }

    @Test
    fun `a variant folder carries only the text that differs from its base language`() {
        val found = problems(folder("values-de-rCH", """<string name="greeting">Grüezi</string>"""))
        assertEquals(found.joinToString("\n"), emptyList<TranslationProblem>(), found)
    }

    @Test
    fun `a folder that is no language of the registry is refused`() {
        assertOnly(Kind.UNKNOWN_FOLDER, folder("values-xx", german))
    }

    @Test
    fun `a folder named with the current Hebrew code instead of the one Android reads is refused`() {
        assertOnly(Kind.UNKNOWN_FOLDER, folder("values-he", german))
    }

    @Test
    fun `a folder for a variant applied as its base language is refused`() {
        assertOnly(Kind.UNKNOWN_FOLDER, folder("values-b+als", german))
    }

    @Test
    fun `a file that is not well formed XML is refused`() {
        assertOnly(Kind.UNPARSABLE, germanWith("Hallo", "Hallo & Tschüss"))
    }

    @Test
    fun `a missing key is found`() {
        assertOnly(Kind.MISSING_KEY, germanWith("""<string name="greeting">Hallo</string>""", ""))
    }

    @Test
    fun `a key the English file lacks is found`() {
        assertOnly(Kind.EXTRA_KEY, germanWith("<string name=\"greeting\">", "<string name=\"farewell\">Tschüss</string><string name=\"greeting\">"))
    }

    @Test
    fun `a key defined twice is found`() {
        assertOnly(Kind.DUPLICATE_KEY, germanWith("<string name=\"greeting\">", "<string name=\"greeting\">Hallo</string><string name=\"greeting\">"))
    }

    @Test
    fun `a key marked untranslatable is found`() {
        assertOnly(Kind.UNTRANSLATABLE_KEY, germanWith("<string name=\"greeting\">", "<string name=\"app_name\">Kern</string><string name=\"greeting\">"))
    }

    @Test
    fun `a string given as plurals is found`() {
        assertOnly(Kind.WRONG_TYPE, germanWith("""<string name="greeting">Hallo</string>""",
            """<plurals name="greeting"><item quantity="one">Hallo</item><item quantity="other">Hallo</item></plurals>"""))
    }

    @Test
    fun `an empty text is found`() {
        assertOnly(Kind.EMPTY, germanWith(">Hallo<", "> <"))
    }

    @Test
    fun `a dropped placeholder is found`() {
        assertOnly(Kind.PLACEHOLDERS, germanWith("Nach %2\$s verschoben", "Verschoben"))
    }

    @Test
    fun `a placeholder of another type is found`() {
        assertOnly(Kind.PLACEHOLDERS, germanWith("%1\$.1f-mal", "%1\$d-mal"))
    }

    @Test
    fun `a plural form that adds a placeholder is found`() {
        assertOnly(Kind.PLACEHOLDERS, germanWith("%1\$d Datei<", "%1\$d Datei in %2\$s<"))
    }

    @Test
    fun `an unnumbered placeholder is found`() {
        assertOnly(Kind.UNNUMBERED_PLACEHOLDER, germanWith("Nach %2\$s", "Nach %s"))
    }

    @Test
    fun `a lone percent sign is found`() {
        assertOnly(Kind.STRAY_PERCENT, germanWith("%1\$d %%", "%1\$d %"))
    }

    @Test
    fun `a percent sign before a placeholder must be doubled`() {
        assertOnly(Kind.STRAY_PERCENT, germanWith("%1\$d %%", "%%1\$d %"))
    }

    @Test
    fun `a missing plural category is found`() {
        assertOnly(Kind.PLURAL_CATEGORIES, folder("values-ar", arabic.replace("""<item quantity="two">ملفان</item>""", "")))
    }

    @Test
    fun `an extra plural category is found`() {
        assertOnly(Kind.PLURAL_CATEGORIES, germanWith("<item quantity=\"one\">", "<item quantity=\"few\">%1\$d Dateien</item><item quantity=\"one\">"))
    }

    @Test
    fun `an unescaped apostrophe is found`() {
        assertOnly(Kind.ESCAPING, germanWith(">Hallo<", ">Wie geht's<"))
    }

    @Test
    fun `an unescaped double quote is found`() {
        assertOnly(Kind.ESCAPING, germanWith(">Hallo<", ">\"Hallo\"<"))
    }

    @Test
    fun `a double quote inside a text the English writes between quotes is found`() {
        assertOnly(Kind.ESCAPING, germanWith("\"  ·  %1${'$'}s\"", "\"  ·  \"%1${'$'}s\"\""))
    }

    @Test
    fun `a text starting with an unescaped at sign is found`() {
        assertOnly(Kind.ESCAPING, germanWith(">Hallo<", ">@Hallo<"))
    }

    @Test
    fun `an unknown escape is found`() {
        assertOnly(Kind.ESCAPING, germanWith(">Hallo<", ">Hallo\\x<"))
    }

    @Test
    fun `escaped apostrophes, quotes and at signs pass`() {
        val found = problems(germanWith(">Hallo<", ">\\@Wie geht\\'s, \\\"Welt\\\"\\n\\u00e4<"))
        assertEquals(found.joinToString("\n"), emptyList<TranslationProblem>(), found)
    }

    @Test
    fun `markup the English lacks is found`() {
        assertOnly(Kind.MARKUP, germanWith(">Hallo<", "><b>Hallo</b><"))
    }

    @Test
    fun `a dropped name is found`() {
        assertOnly(Kind.NAME_CHANGED, germanWith("als PDF öffnen", "als Dokument öffnen"))
    }

    @Test
    fun `a name written in another script is found`() {
        assertOnly(Kind.NAME_CHANGED, folder("values-ar", arabic.replace("في Kern", "في كيرن")))
    }

    @Test
    fun `language folders are told from other qualifiers`() {
        listOf("values-de", "values-iw", "values-pt-rBR", "values-b+sr+Latn", "values-b+pcm").forEach {
            assertTrue(it, TranslationValidator.isLanguageFolder(it))
        }
        listOf("values", "values-night", "values-v26", "values-car", "values-ldrtl", "values-sw600dp").forEach {
            assertFalse(it, TranslationValidator.isLanguageFolder(it))
        }
    }

    @Test
    fun `every language of the registry has a plural rule set that includes other`() {
        for (language in Languages.all) {
            assertTrue(language.tag, "other" in PluralRules.forLocale(language.locale).keywords)
        }
    }

    private val tieredValidator = TranslationValidator(
        listOf(
            Language("de", "Latn", ReviewTier.MACHINE, "German", "Deutsch"),
            Language("ay", "Latn", ReviewTier.LOW_CONFIDENCE, "Aymara", null),
            Language("mg", "Latn", ReviewTier.LOWEST_CONFIDENCE, "Malagasy", null),
        ),
        tieredKeys = mapOf("caveat" to ReviewTier.LOW_CONFIDENCE, "popup" to ReviewTier.LOWEST_CONFIDENCE),
    ) { PluralRules.forLocale(it).keywords }

    private val tieredEnglish = folder("values", """
        <string name="greeting">Hello</string>
        <string name="caveat">Careful</string>
        <string name="popup">Really careful</string>
    """)

    private fun tiered(name: String, vararg keys: String): ResourceFolder =
        folder(name, keys.joinToString("") { "<string name=\"$it\">Text</string>" })

    private fun tieredProblems(vararg folders: ResourceFolder) =
        tieredValidator.validate(tieredEnglish, folders.toList()).map { Triple(it.folder, it.kind, it.key) }

    @Test
    fun `a key for flagged languages is not asked of an ordinary language`() {
        assertEquals(emptyList<Any>(), tieredProblems(tiered("values-de", "greeting")))
    }

    @Test
    fun `a language with low confidence carries the low key and not the lowest one`() {
        assertEquals(emptyList<Any>(), tieredProblems(tiered("values-ay", "greeting", "caveat")))
        assertEquals(
            listOf(Triple("values-ay", Kind.MISSING_KEY, "caveat")),
            tieredProblems(tiered("values-ay", "greeting")),
        )
    }

    @Test
    fun `a language with the lowest confidence carries both keys`() {
        assertEquals(emptyList<Any>(), tieredProblems(tiered("values-mg", "greeting", "caveat", "popup")))
        assertEquals(
            listOf(Triple("values-mg", Kind.MISSING_KEY, "popup")),
            tieredProblems(tiered("values-mg", "greeting", "caveat")),
        )
    }

    @Test
    fun `a key a language has no use for is refused there`() {
        val problems = tieredValidator.validate(tieredEnglish, listOf(tiered("values-de", "greeting", "caveat")))
        assertEquals(listOf(Kind.NOT_FOR_THIS_LANGUAGE), problems.map { it.kind })
        val ay = tieredValidator.validate(tieredEnglish, listOf(tiered("values-ay", "greeting", "caveat", "popup")))
        assertEquals(listOf(Kind.NOT_FOR_THIS_LANGUAGE), ay.map { it.kind })
    }
}
