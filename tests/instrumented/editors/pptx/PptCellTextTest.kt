package dev.kern.editors.pptx

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Each paragraph of a slide table's cell takes one line, an empty one too. */
@RunWith(AndroidJUnit4::class)
class PptCellTextTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun lineCount(vararg paragraphs: String): Int {
        var layout: TextLayoutResult? = null
        val cell = paragraphs.map { PptDocument.CellParagraph(it, PptDocument.ParagraphLook("l")) }
        compose.setContent { BasicText(PptRichText.cellText(cell), onTextLayout = { layout = it }) }
        compose.waitForIdle()
        return layout!!.lineCount
    }

    @Test
    fun two_paragraphs_take_two_lines() = assertEquals(2, lineCount("one", "two"))

    @Test
    fun an_empty_paragraph_takes_a_line() = assertEquals(3, lineCount("one", "", "two"))
}
