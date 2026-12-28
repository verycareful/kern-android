// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.SlideEdit
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import org.robolectric.annotation.GraphicsMode

/** Putting 3-D models on slides and turning them, over a fake engine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlidesModelTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck

    @Before
    fun makeDocument() {
        document = temp.newFile("talk.pptx").apply { writeText("as it was") }
    }

    private fun opened(): SlidesEditorViewModel {
        val vm = SlidesEditorViewModel(
            app,
            { file, _ -> FakeSlidesDeck(file, listOf("Hello world")).also { deck = it } },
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

    /** The editor with a model put on the first slide and selected, and the model's shape. */
    private fun withModel(): Pair<SlidesEditorViewModel, Int> {
        val vm = opened()
        val file = temp.newFile("cube.glb").apply { writeText("a cube") }
        vm.insertModel(Uri.fromFile(file))
        idle()
        return vm to vm.objects.selected.single()
    }

    private fun ops() = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().map { it.op }

    private fun turns() = ops().filterIsInstance<ObjectOp.RotateModel>()

    @Test
    fun a_picked_model_is_put_on_the_slide_from_a_copy_that_is_then_deleted() {
        val (vm, shape) = withModel()
        assertEquals(listOf("a cube"), deck.modelsInserted)
        val insert = ops().single() as ObjectOp.InsertShape
        assertEquals(960f * 0.6f, insert.at.width, 0.01f)
        assertEquals(540f * 0.6f, insert.at.height, 0.01f)
        assertEquals("model", vm.objects.layer(shape)?.kind)
        assertTrue(app.cacheDir.walk().none { it.name.startsWith("model-") })
    }

    @Test
    fun turning_draws_small_and_settles_sharp() {
        val (vm, shape) = withModel()
        val key = PictureKey(256, 100L + shape)
        val before = vm.pictures.whole.getValue(key).revision
        vm.models.drag(shape, 30.0, 0.0)
        idle()
        val look = deck.looks.single()
        assertTrue(look.moving)
        assertEquals(30.0 to 0.0, look.drag)
        assertNotNull(vm.models.turned?.picture)
        assertTrue(turns().isEmpty())
        vm.models.drop()
        idle()
        // The layer's own picture, painted whole after the turn, takes over from the drag's small frames.
        assertNull(vm.models.turned)
        val after = vm.pictures.whole.getValue(key)
        assertTrue(after.revision > before)
        assertNull(after.area)
    }

    @Test
    fun a_turn_is_one_undo_step() {
        val (vm, shape) = withModel()
        vm.models.drag(shape, 10.0, 0.0)
        idle()
        vm.models.drag(shape, 25.0, -5.0)
        idle()
        vm.models.drag(shape, 40.0, -10.0)
        idle()
        vm.models.drop()
        idle()
        assertEquals(listOf(ObjectOp.RotateModel(shape, 40.0, -10.0)), turns())
        assertEquals(1, deck.edits.count { edit -> edit.any { it is SlideEdit.Objects && it.op is ObjectOp.RotateModel } })
    }

    @Test
    fun a_drag_given_up_or_back_where_it_began_changes_nothing() {
        val (vm, shape) = withModel()
        vm.models.drag(shape, 30.0, 0.0)
        idle()
        vm.models.cancel()
        assertNull(vm.models.turned)
        vm.models.drag(shape, 30.0, 0.0)
        vm.models.drag(shape, 0.0, 0.0)
        idle()
        vm.models.drop()
        assertNull(vm.models.turned)
        assertTrue(turns().isEmpty())
    }

    @Test
    fun a_view_sets_the_turns_and_reset_goes_back_to_the_front() {
        val (vm, shape) = withModel()
        vm.models.setView(shape, ModelView.LEFT)
        idle()
        assertEquals(ObjectOp.SetView(shape, listOf(0.0, 90.0, 0.0)), ops().last())
        assertTrue(ModelView.LEFT.matches(vm.models.info(shape)!!.turns))
        vm.models.setView(shape, ModelView.FRONT)
        idle()
        assertEquals(ObjectOp.SetView(shape, listOf(0.0, 0.0, 0.0)), ops().last())
    }

    @Test
    fun a_view_matches_turns_a_whole_turn_apart() {
        assertTrue(ModelView.RIGHT.matches(listOf(360.0, -90.0, 0.0)))
        assertTrue(!ModelView.FRONT.matches(listOf(0.0, 180.0, 0.0)))
    }

    @Test
    fun a_drag_is_turned_back_with_a_turned_or_mirrored_shape() {
        val box = Box(0f, 0f, 100f, 100f)
        fun layer(rotation: Float, flip: Boolean) =
            LayerInfo(1, LayerOrigin.SLIDE, 5, 1, box, box, rotation, flip, false, "model", "", "")
        // Straight: right turns about the screen's vertical, down about its horizontal, half a degree a dp.
        assertEquals(20.0 to 10.0, modelTurn(layer(0f, false), Offset(80f, 40f), 2f))
        // Mirrored across: the model's right is the screen's left.
        assertEquals(-20.0 to 10.0, modelTurn(layer(0f, true), Offset(80f, 40f), 2f))
        // Turned a quarter: the screen's right is the model's up.
        val (up, right) = modelTurn(layer(90f, false), Offset(80f, 0f), 2f)
        assertEquals(0.0, up, 0.001)
        assertEquals(-20.0, right, 0.001)
    }
}
