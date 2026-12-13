package dev.kern.i18n

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The device's own casing data, which differs between Android versions. */
@RunWith(AndroidJUnit4::class)
class CapitalsInstrumentedTest {

    private fun capitals(text: String, tag: String) = Capitals.of(text, Locale.forLanguageTag(tag))

    @Test
    fun greek_capitals_are_composed_characters() {
        assertEquals(
            "ΠΡΟΣΦΑΤΑ Ή ΜΑΪΟΥ ΑΫΛΟ",
            capitals("Πρόσφατα ή Μαΐου άυλο", "el"),
        )
    }

    @Test
    fun georgian_letters_are_never_capitalised() {
        assertEquals("ქართული", capitals("ქართული", "ka"))
    }
}
