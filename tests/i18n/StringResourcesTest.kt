package dev.kern.i18n

import android.content.Context
import org.robolectric.RuntimeEnvironment
import dev.kern.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every string and plural of the app resolves with arguments of the kind its placeholders ask
 * for, so a wrong placeholder or a missing positional index fails here and not on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StringResourcesTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private val placeholder = Regex("%(\\d+)\\$([sdf]|\\.\\d+f)")

    /** American spellings of words the app writes the British way. `LICENSE` in capitals is the file of that name. */
    private val americanSpelling = Regex("(?i)\\b(colors?|colored|center(ed)?|license[sd]?|cozy|gray|favorites?|organiz\\w*)\\b")

    /** Every string and every plural form the app can show, by resource name. */
    private fun allTexts(): List<Pair<String, String>> =
        ids(R.string::class.java).map { (name, id) -> name to context.resources.getString(id) } +
            ids(R.plurals::class.java).flatMap { (name, id) ->
                listOf(1, 2).map { name to context.resources.getQuantityString(id, it) }
            }

    private fun ids(clazz: Class<*>): Map<String, Int> =
        clazz.fields.filter { it.type == Int::class.javaPrimitiveType }.associate { it.name to it.getInt(null) }

    /** One argument per placeholder, of the type the placeholder names, in positional order. */
    private fun argsFor(raw: String): Array<Any> {
        val found = placeholder.findAll(raw).map { it.groupValues[1].toInt() to it.groupValues[2] }.toList()
        val count = found.maxOfOrNull { it.first } ?: 0
        return Array(count) { index ->
            when (found.firstOrNull { it.first == index + 1 }?.second) {
                "d" -> 7
                "s" -> "x"
                null -> "x"
                else -> 1.5
            }
        }
    }

    @Test
    fun every_string_resolves_with_arguments_of_the_right_kind() {
        for ((name, id) in ids(R.string::class.java)) {
            val raw = context.resources.getString(id)
            val text = context.getString(id, *argsFor(raw))
            assertTrue("string $name resolved to nothing", text.isNotBlank())
        }
    }

    @Test
    fun the_english_text_is_british() {
        for ((name, text) in allTexts()) {
            val american = americanSpelling.findAll(text).map { it.value }.filter { it != "LICENSE" }.toList()
            assertTrue("$name is spelled the American way: $american in $text", american.isEmpty())
        }
    }

    @Test
    fun a_string_without_placeholders_has_no_percent_sign() {
        for ((name, id) in ids(R.string::class.java)) {
            val raw = context.resources.getString(id)
            if (!placeholder.containsMatchIn(raw)) assertTrue("string $name has a stray percent sign: $raw", '%' !in raw)
        }
    }

    @Test
    fun placeholders_are_numbered_so_a_translation_can_reorder_them() {
        for ((name, id) in ids(R.string::class.java)) {
            val raw = context.resources.getString(id)
            assertTrue("string $name has an unnumbered placeholder: $raw", Regex("%[sdf]").find(raw) == null)
        }
    }

    @Test
    fun every_plural_resolves_for_a_range_of_counts() {
        for ((name, id) in ids(R.plurals::class.java)) {
            for (count in listOf(0, 1, 2, 3, 5, 11, 100)) {
                val raw = context.resources.getQuantityString(id, count, count)
                val args = argsFor(raw)
                val text = context.resources.getQuantityString(id, count, *(if (args.isEmpty()) arrayOf<Any>(count) else args.also { it[0] = count }))
                assertTrue("plural $name resolved to nothing for $count", text.isNotBlank())
            }
        }
    }

    @Test
    fun ui_text_resolves_nested_arguments() {
        val text = uiText(R.string.find_replaced_and_skipped, uiQuantity(R.plurals.find_replaced, 4), uiQuantity(R.plurals.find_skipped_formula_cells, 1))
        assertEquals("Replaced 4 matches, skipped 1 formula cell", text.asString(context))
        assertEquals("Replaced 1 match", uiQuantity(R.plurals.find_replaced, 1).asString(context))
        assertEquals("a.pdf", uiVerbatim("a.pdf").asString(context))
    }

    @Test
    fun lines_resolve_one_to_a_line() {
        val text = UiText.Lines(listOf(uiQuantity(R.plurals.find_replaced, 1), uiVerbatim("a.pdf")))
        assertEquals("Replaced 1 match\na.pdf", text.asString(context))
    }
}
