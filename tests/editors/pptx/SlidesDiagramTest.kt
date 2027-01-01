// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.DiagramOp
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

/** SmartArt: inserting it and its text pane, over a fake engine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesDiagramTest {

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

    private fun SlidesEditorViewModel.pane() = diagrams.rows(diagrams.data()!!).map { it.item.text }

    @Test
    fun the_text_pane_and_the_drawing_agree() {
        val vm = opened("one")
        vm.objects.insertDiagram("list")
        assertEquals("diagram", vm.objects.single?.kind)
        val first = vm.diagrams.data()!!.items.first()
        vm.diagrams.pick(first)
        vm.diagrams.text = "Plan"
        vm.diagrams.apply(DiagramOp.SetText(first.id, vm.diagrams.text))
        assertEquals(listOf("Plan", "Two"), vm.pane())
        vm.diagrams.apply(DiagramOp.Remove(first.id))
        assertEquals(listOf("Two"), vm.pane())
        assertEquals(null, vm.diagrams.picked)
    }
}
