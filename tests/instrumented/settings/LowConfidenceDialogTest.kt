package dev.kern.settings

import android.content.Context
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.i18n.Language
import dev.kern.i18n.Languages
import dev.kern.i18n.ReviewTier
import dev.kern.shared.theme.KernTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The first-launch question for a phone set to a lowest confidence language: every text in
 * English and in the language, each button calling its own answer, and Back leaving it open.
 * The interface language is set on the composition's context, configuration and resources, as
 * the activity's wrapped context carries it.
 */
@RunWith(AndroidJUnit4::class)
class LowConfidenceDialogTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var kept = 0
    private var english = 0

    private val mooré: Language get() = requireNotNull(Languages.find("mos"))

    private fun Context.inLanguage(tag: String): Context {
        val configuration = Configuration(resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(tag))
        return createConfigurationContext(configuration)
    }

    private fun show(language: Language, interfaceTag: String) {
        compose.setContent {
            val context = LocalContext.current.inLanguage(interfaceTag)
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides context.resources.configuration,
                LocalResources provides context.resources,
            ) {
                KernTheme {
                    LowConfidenceDialog(language, onKeep = { kept++ }, onUseEnglish = { english++ })
                }
            }
        }
    }

    /** The dialog's texts in the language of [tag]: English calls a language by its English name. */
    private fun texts(language: Language, tag: String): List<String> {
        val context = compose.activity.inLanguage(tag)
        val name = if (tag == "en") language.englishName else language.displayName
        return listOf(
            context.getString(R.string.low_confidence_title, name),
            context.getString(R.string.low_confidence_body, name),
            context.getString(R.string.low_confidence_keep, name),
            context.getString(R.string.low_confidence_english),
        )
    }

    @Test
    fun every_text_shows_in_english_and_in_the_language() {
        show(mooré, "mos")
        val inEnglish = texts(mooré, "en")
        val inMooré = texts(mooré, "mos")
        inEnglish.zip(inMooré).forEach { (en, own) -> assertNotEquals("Mooré text is the English one", en, own) }
        assertEquals("Kern in Mooré", inEnglish[0])
        assertEquals("Zĩ Mooré", inMooré[2])
        (inEnglish + inMooré).forEach { compose.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun the_english_lines_call_the_language_by_its_english_name() {
        val tamazight = requireNotNull(Languages.find("zgh"))
        show(tamazight, "zgh")
        compose.onNodeWithText("Kern in Standard Moroccan Tamazight").assertIsDisplayed()
        compose.onNodeWithText("Keep Standard Moroccan Tamazight").assertIsDisplayed()
        texts(tamazight, "zgh").forEach {
            assertTrue("own text without the own name: $it", "Tamazight" !in it)
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun keep_answers_keep_only() {
        show(mooré, "mos")
        compose.onNodeWithText("Zĩ Mooré").performClick()
        assertEquals(1, kept)
        assertEquals(0, english)
    }

    @Test
    fun the_english_line_under_keep_answers_keep_too() {
        show(mooré, "mos")
        compose.onNodeWithText("Keep Mooré").performClick()
        assertEquals(1, kept)
        assertEquals(0, english)
    }

    @Test
    fun use_english_answers_use_english_only() {
        show(mooré, "mos")
        compose.onNodeWithText("Rɩk English").performClick()
        assertEquals(0, kept)
        assertEquals(1, english)
    }

    @Test
    fun back_leaves_the_question_open_and_unanswered() {
        show(mooré, "mos")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.onNodeWithText("Kern in Mooré").assertIsDisplayed()
        assertEquals(0, kept)
        assertEquals(0, english)
    }

    @Test
    fun a_button_in_the_same_words_in_both_languages_shows_them_once() {
        show(mooré, "en")
        compose.onAllNodesWithText("Keep Mooré").assertCountEquals(1)
        compose.onAllNodesWithText("Use English").assertCountEquals(1)
    }

    @Test
    fun every_lowest_confidence_language_has_its_own_text() {
        val asked = Languages.all.filter { it.review == ReviewTier.LOWEST_CONFIDENCE }
        assertEquals(13, asked.size)
        var current by mutableStateOf(asked.first())
        compose.setContent {
            val context = LocalContext.current.inLanguage(current.tag)
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides context.resources.configuration,
                LocalResources provides context.resources,
            ) {
                KernTheme { LowConfidenceDialog(current, onKeep = {}, onUseEnglish = {}) }
            }
        }
        asked.forEach { language ->
            current = language
            compose.waitForIdle()
            val inEnglish = texts(language, "en")
            val own = texts(language, language.tag)
            assertTrue("${language.tag} keep button is the English one", own[2] != inEnglish[2])
            (inEnglish + own).forEach { compose.onAllNodesWithText(it)[0].assertIsDisplayed() }
        }
    }
}
