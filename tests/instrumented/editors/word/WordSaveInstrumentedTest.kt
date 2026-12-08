package dev.kern.editors.word

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.ByteArrayOutputStream
import java.io.File
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Saving Word documents on Android's own runtime, and typing through the real text field. */
@RunWith(AndroidJUnit4::class)
class WordSaveInstrumentedTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application
    private lateinit var document: File
    private lateinit var vm: WordEditorViewModel

    @Before
    fun prepare() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        app = instrumentation.targetContext.applicationContext as Application
        document = File(app.cacheDir, "word-save-test.docx")
        instrumentation.runOnMainSync { vm = WordEditorViewModel(app) }
    }

    @After
    fun deleteDocument() {
        document.delete()
    }

    /** "plain " + bold "bold" + a link, then a 2x2 table. */
    private fun sample(): ByteArray = ByteArrayOutputStream().also { out ->
        XWPFDocument().use { doc ->
            doc.createParagraph().also { p ->
                p.createRun().setText("plain ")
                p.createRun().also { it.setText("bold"); it.isBold = true }
                p.createHyperlinkRun("https://example.com").setText(" link")
            }
            val table = doc.createTable(2, 2)
            listOf("a", "b", "c", "d").forEachIndexed { i, text -> table.getRow(i / 2).getCell(i % 2).setText(text) }
            doc.write(out)
        }
    }.toByteArray()

    private fun open(bytes: ByteArray, marker: String) {
        document.writeBytes(bytes)
        val settings = KernSettings.create(app)
        val route = Uri.fromFile(document).toString()
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) {
                KernTheme { WordEditorScreen(route, vm = vm) }
            }
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithText(marker, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun savingEdits_onAndroid_keepsTheRest() {
        val original = sample()
        val runs = (WordDocument.read(original).blocks[0] as WordDocument.ParagraphBlock).runs
        val styled = WordRichText.mergeEdit(WordRichText.toAnnotated(runs), "plainer bold link")
        val table = WordDocument.TableEdit.of((WordDocument.read(original).blocks[1] as WordDocument.TableBlock).rows)
            .insertRow(1).insertColumn(1).deleteColumn(0).setCell(1, 0, "new")
        val saved = WordDocument.applyEditsAndSerialize(
            original,
            edits = mapOf(0 to WordRichText.toRuns(styled)),
            tableEdits = mapOf(1 to table),
        )
        val blocks = WordDocument.read(saved).blocks
        val paragraph = blocks[0] as WordDocument.ParagraphBlock
        assertEquals("plainer bold link", paragraph.text)
        assertEquals("bold", paragraph.runs.single { it.style.bold }.text)
        assertEquals(listOf(listOf("", "b"), listOf("new", ""), listOf("", "d")), (blocks[1] as WordDocument.TableBlock).rows)
        XWPFDocument(saved.inputStream()).use { assertEquals(1, it.hyperlinks.size) }
    }

    @Test
    fun typingInAParagraph_keepsItsFormatting() {
        open(sample(), "plain")
        compose.onNode(hasText("plain bold link") and hasSetTextAction()).performTextInput("!")
        compose.waitForIdle()
        val runs = WordRichText.toRuns(vm.fields.getValue(0).annotatedString)
        assertEquals(listOf(true), runs.filter { "bold" in it.text }.map { it.style.bold })
    }

    @Test
    fun mergedTable_hasItsColumnButtonsOffAndSaysWhy() {
        val merged = ByteArrayOutputStream().also { out ->
            XWPFDocument().use { doc ->
                val table = doc.createTable(2, 2)
                table.getRow(0).getCell(0).setText("wide")
                table.getRow(0).removeCell(1)
                table.getRow(0).getCell(0).ctTc.addNewTcPr().addNewGridSpan().`val` = java.math.BigInteger.valueOf(2)
                doc.write(out)
            }
        }.toByteArray()
        open(merged, "wide")
        compose.onNodeWithContentDescription(app.getString(R.string.word_table_edit)).performClick()
        compose.onNodeWithContentDescription(app.getString(R.string.word_col_left_desc)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(app.getString(R.string.word_col_right_desc)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(app.getString(R.string.word_row_below_desc)).assertIsEnabled()
        compose.onNodeWithText(app.getString(R.string.word_table_columns_locked)).assertExists()
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
