package dev.kern.shared.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The formula bar shows the formula of a formula cell without letting it be typed over, and says why. */
@RunWith(AndroidJUnit4::class)
class GridEditorFormulaTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    private fun show(formula: Boolean) {
        val settings = KernSettings.create(app)
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) {
                KernTheme {
                    GridEditorScreen(
                        title = "grid",
                        file = null,
                        dirty = false,
                        loading = false,
                        error = null,
                        hue = Color.Red,
                        rows = listOf(listOf("A1*2")),
                        selectedRow = 0,
                        selectedCol = 0,
                        selectedValue = "A1*2",
                        onSelect = { _, _ -> },
                        onEditSelected = {},
                        onSave = {},
                        exportMimeType = "text/csv",
                        exportFileName = "grid.csv",
                        onExportToUri = { _, _ -> },
                        onAddRow = {},
                        onAddColumn = {},
                        selectedIsFormula = formula,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private val note get() = app.getString(R.string.grid_formula_read_only)

    /** The formula bar is the screen's one text field. */
    private fun fieldIsEditable(): Boolean = compose
        .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
        .fetchSemanticsNode()
        .config.getOrElse(SemanticsProperties.IsEditable) { hasSetText() }

    private fun hasSetText(): Boolean = compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aFormulaCellCannotBeTypedOverAndSaysSo() {
        show(formula = true)
        assertEquals(false, fieldIsEditable())
        compose.onNodeWithText(note).assertExists()
    }

    @Test
    fun anOrdinaryCellCanBeTypedIn() {
        show(formula = false)
        assertEquals(true, fieldIsEditable())
        compose.onNodeWithText(note).assertDoesNotExist()
    }
}
