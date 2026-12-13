package dev.kern.editors.pdf

import android.app.Application
import android.content.res.Configuration
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.File
import java.util.Locale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

private const val NARROW_WIDTH_DP = 360

/** Gives the screen the width of a narrow phone while the activity is launched, then puts it back. */
class NarrowScreen : ExternalResource() {
    private var override: String? = null

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command),
        ).bufferedReader().use { it.readText() }

    override fun before() {
        override = Regex("Override density: (\\d+)").find(shell("wm density"))?.groupValues?.get(1)
        val metrics = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics
        val shortSide = minOf(metrics.widthPixels, metrics.heightPixels)
        shell("wm density ${shortSide * 160 / NARROW_WIDTH_DP}")
    }

    override fun after() {
        shell("wm density ${override ?: "reset"}")
    }
}

/** The labels under the Organise pages sheet's three actions on a narrow phone. */
@RunWith(AndroidJUnit4::class)
class OrganisePagesActionsWidthTest {

    @get:Rule(order = 0)
    val screen = NarrowScreen()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val actions = listOf(
        ROTATE_LEFT_TAG to R.string.organise_rotate_left,
        ROTATE_RIGHT_TAG to R.string.organise_rotate_right,
        DELETE_TAG to R.string.organise_delete,
    )

    private fun show(language: String) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val pdf = TestPdfs.makeSized(File(app.cacheDir, "organise-width-test.pdf"), listOf(200, 210))
        lateinit var vm: PdfEditorViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            vm = PdfEditorViewModel(app)
            vm.start("file://${pdf.absolutePath}")
        }
        compose.waitUntil(20_000) { !vm.loading }
        val settings = KernSettings.create(app)
        compose.setContent {
            val configuration = Configuration(LocalConfiguration.current)
            configuration.setLocale(Locale.forLanguageTag(language))
            val context = LocalContext.current.createConfigurationContext(configuration)
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides configuration,
                LocalResources provides context.resources,
                LocalKernSettings provides settings,
            ) {
                KernTheme { OrganisePagesSheet(vm, onDismiss = {}) }
            }
        }
        compose.waitForIdle()
    }

    private fun assertLabelsKeepTheirWords(language: String) {
        show(language)
        val configuration = Configuration(compose.activity.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(language))
        val resources = compose.activity.createConfigurationContext(configuration).resources
        for ((tag, id) in actions) {
            val label = resources.getString(id)
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse("$language: '$label' is cut off below", layout.didOverflowHeight)
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                assertTrue(
                    "$language: '$label' breaks inside a word after '${label.substring(0, end)}'",
                    label[end - 1].isWhitespace() || label.getOrNull(end)?.isWhitespace() == true,
                )
            }
        }
    }

    @Test
    fun english_labels_keep_their_words() = assertLabelsKeepTheirWords("en")

    @Test
    fun spanish_labels_keep_their_words() = assertLabelsKeepTheirWords("es")
}
