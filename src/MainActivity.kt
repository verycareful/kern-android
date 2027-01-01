package dev.kern

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.kern.browser.IntentHandler
import dev.kern.i18n.AppLocale
import dev.kern.i18n.LowConfidenceNotice
import dev.kern.i18n.likelyScript
import dev.kern.settings.LowConfidenceDialog
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme

/**
 * The single Activity. Hosts the Compose NavHost and resolves any inbound
 * "Open with" intent into a direct-to-editor start destination.
 */
class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLocale.migrateToSystem(this)
        enableEdgeToEdge()

        // If launched via "Open with", jump straight to the right editor.
        val opened = IntentHandler.resolve(this, intent)
        val deepLink = opened as? IntentHandler.Opened.Editor
        val settings = KernSettings.create(applicationContext)
        val toAsk = LowConfidenceNotice.languageToAsk(
            chosen = AppLocale.current(this),
            phoneTag = resources.configuration.locales[0].toLanguageTag(),
            answeredTag = AppLocale.lowConfidenceAnswered(this),
            likelyScript = ::likelyScript,
        )

        setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) {
                KernTheme(
                    themeMode = settings.themeMode,
                    accent = settings.accent,
                    density = settings.density,
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        KernNavHost(
                            startDestination = deepLink?.route ?: Destinations.BROWSER,
                            oldOfficeRefused = opened == IntentHandler.Opened.OldOffice,
                        )
                        var asking by remember { mutableStateOf(toAsk) }
                        asking?.let { language ->
                            LowConfidenceDialog(
                                language,
                                onKeep = {
                                    AppLocale.answerLowConfidence(this@MainActivity, language.tag)
                                    asking = null
                                },
                                onUseEnglish = {
                                    AppLocale.answerLowConfidence(this@MainActivity, language.tag)
                                    asking = null
                                    AppLocale.set(this@MainActivity, "en")
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
