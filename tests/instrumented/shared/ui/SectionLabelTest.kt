package dev.kern.shared.ui

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.kern.shared.theme.KernTheme
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A section label is capitalised by the language of the screen it is on. */
@RunWith(AndroidJUnit4::class)
class SectionLabelTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun capitals_follow_the_configuration_locale() {
        compose.setContent {
            val turkish = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag("tr")) }
            CompositionLocalProvider(LocalConfiguration provides turkish) {
                KernTheme { SectionLabel("izinler") }
            }
        }
        compose.onNodeWithText("İZİNLER").assertIsDisplayed()
    }
}
