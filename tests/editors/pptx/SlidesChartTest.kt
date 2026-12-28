// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.ChartData
import dev.kern.slidesbridge.ChartOp
import dev.kern.slidesbridge.ChartStacking
import dev.kern.slidesbridge.SlideEdit
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Charts: inserting one and editing its data grid, over a fake engine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesChartTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck

    @Before
    fun makeDocument() {
        app.getSharedPreferences("kern_settings", 0).edit().clear().commit()
        document = temp.newFile("talk.pptx").apply { writeText("as it was") }
    }

    private fun opened(vararg texts: String): SlidesEditorViewModel {
        val vm = SlidesEditorViewModel(
            app,
            { file, _ -> FakeSlidesDeck(file, texts.toList()).also { deck = it } },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return vm
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            idle()
            Thread.sleep(5)
        }
    }

    @Test
    fun a_typed_cell_is_one_edit_with_a_number_where_it_reads_as_one() {
        val vm = opened("one")
        vm.objects.insertChart("column", ChartStacking.NONE)
        assertEquals("chart", vm.objects.single?.kind)
        val before = deck.edits.size
        vm.charts.pick(1, 1, 4.0)
        assertEquals("4", vm.charts.text)
        vm.charts.text = "7.5"
        vm.charts.setPicked()
        assertEquals(before + 1, deck.edits.size)
        assertEquals(ChartOp.SetCell("B2", 7.5), (deck.edits.last().single() as SlideEdit.Chart).op)
        assertEquals(7.5, vm.charts.data()!!.cells[1][1])
    }

    @Test
    fun the_grid_names_cells_and_reads_what_is_typed() {
        assertEquals(listOf("A", "Z", "AA", "AB", "BA"), listOf(0, 25, 26, 27, 52).map(::columnName))
        assertEquals(null, cellValue(""))
        assertEquals("NaN", cellValue("NaN"))
        assertEquals("North", cellValue("North"))
        assertEquals("Sheet1!A1:C2", usedRange(ChartData("Sheet1", listOf(listOf(null, 1.0, null), listOf(null, null, "x"), listOf(null)))))
        assertEquals(null, usedRange(ChartData("Sheet1", listOf(listOf(null)))))
    }
}
