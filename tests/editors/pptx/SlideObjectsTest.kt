// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import android.view.KeyCharacterMap
import android.view.KeyEvent
import dev.kern.slidesbridge.ConnectorEnd
import dev.kern.slidesbridge.ConnectorDetails
import dev.kern.slidesbridge.Joint
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.NewEffects
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.OutlinePoint
import dev.kern.slidesbridge.SlideEdit
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** Selecting, moving and changing the objects of a slide, over a fake engine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlideObjectsTest {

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
            { file, _ -> FakeSlidesDeck(file, listOf("Hello world"), pictured = true).also { deck = it } },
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

    private fun SlidesEditorViewModel.tapPicture() = tap(PICTURE_BOX.x + 10f, PICTURE_BOX.y + 10f)

    private fun press(vm: SlidesEditorViewModel, code: Int, meta: Int = 0) {
        vm.key(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0))
        idle()
    }

    private fun ops() = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().map { it.op }

    @Test
    fun a_tap_on_a_picture_selects_it_and_a_tap_off_every_object_lets_it_go() {
        val vm = opened()
        assertFalse(vm.tapPicture())
        assertEquals(listOf(PICTURE_SHAPE), vm.objects.selected)
        assertNull(vm.editor)
        assertNotNull(vm.objects.details)
        vm.tap(20f, 20f)
        assertTrue(vm.objects.selected.isEmpty())
        assertNull(vm.objects.details)
    }

    @Test
    fun typing_into_a_shape_selects_it_so_it_can_be_moved() {
        val vm = opened()
        assertTrue(vm.tap(TEXT_BOX.x + 10f, TEXT_BOX.y + 5f))
        assertEquals(listOf(TEXT_SHAPE), vm.objects.selected)
    }

    @Test
    fun several_objects_are_selected_while_picking() {
        val vm = opened()
        vm.tapPicture()
        vm.objects.picking = true
        vm.tap(TEXT_BOX.x + 10f, TEXT_BOX.y + 5f)
        assertNull(vm.editor)
        assertEquals(listOf(PICTURE_SHAPE, TEXT_SHAPE), vm.objects.selected)
        vm.tapPicture()
        assertEquals(listOf(TEXT_SHAPE), vm.objects.selected)
    }

    @Test
    fun the_delete_key_removes_the_selected_object_and_arrows_nudge_it() {
        val vm = opened()
        vm.tapPicture()
        press(vm, KeyEvent.KEYCODE_DPAD_RIGHT)
        press(vm, KeyEvent.KEYCODE_FORWARD_DEL)
        assertEquals(
            listOf(ObjectOp.Move(listOf(PICTURE_SHAPE), 5f, 0f), ObjectOp.Delete(listOf(PICTURE_SHAPE))),
            ops(),
        )
        assertTrue(vm.objects.selected.isEmpty())
        assertTrue(vm.dirty)
    }

    @Test
    fun a_copied_object_is_pasted_and_selected() {
        val vm = opened()
        vm.tapPicture()
        press(vm, KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON)
        press(vm, KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON)
        assertEquals(listOf(PICTURE_SHAPE), deck.copied)
        assertEquals(1, vm.objects.selected.size)
        assertFalse(PICTURE_SHAPE in vm.objects.selected)
    }

    @Test
    fun a_drag_moves_the_object_and_holds_to_the_slide_middle() {
        val vm = opened()
        vm.tapPicture()
        vm.objects.startMove()
        // The picture's left edge, 600, is dragged to within reach of the guide at 480.
        vm.objects.move(-117f, 7f, 8f)
        vm.objects.drop()
        assertEquals(listOf(ObjectOp.Move(listOf(PICTURE_SHAPE), -120f, 7f)), ops())
    }

    @Test
    fun a_new_text_box_is_made_in_the_middle_and_typed_into() {
        val vm = opened()
        vm.addTextBox()
        val made = ops().single() as ObjectOp.InsertTextBox
        assertEquals(480f, made.at.centreX, 0.5f)
        assertEquals(270f, made.at.centreY, 0.5f)
        assertEquals(made.let { vm.objects.selected.single() }, vm.editor!!.target.shape)
    }

    @Test
    fun an_effect_changed_keeps_the_others() {
        val vm = opened()
        vm.tapPicture()
        vm.objects.effects { it.copy(reflection = true) }
        assertEquals(ObjectOp.SetEffects(listOf(PICTURE_SHAPE), NewEffects(reflection = true)), ops().single())
    }

    @Test
    fun a_point_of_a_custom_outline_is_dragged_while_editing_points() {
        val vm = opened()
        val corner = OutlinePoint(0, 1, 0, 0f, 0f)
        deck.points = listOf(corner)
        vm.tapPicture()
        vm.objects.editingPoints = true
        vm.objects.pickPoint(0)
        assertEquals(corner, vm.objects.pickedPoint)
        vm.objects.movePoint(0, PICTURE_BOX.x + 20f, PICTURE_BOX.y + 30f)
        vm.objects.drop()
        assertEquals(listOf(ObjectOp.MovePoint(PICTURE_SHAPE, corner.copy(x = 20f, y = 30f))), ops())
        vm.objects.clear()
        assertFalse(vm.objects.editingPoints)
    }

    @Test
    fun two_objects_are_joined_at_their_nearest_sites() {
        val vm = opened()
        // Each box's own points: the text's right and top middles, the picture's left and right middles. On the slide the
        // text's right and the picture's left are nearest, though their numbers within each box are not.
        deck.connections = mapOf(TEXT_SHAPE to listOf(400f to 100f, 200f to 0f), PICTURE_SHAPE to listOf(0f to 50f, 200f to 50f))
        vm.objects.select(listOf(TEXT_SHAPE, PICTURE_SHAPE))
        assertEquals(ObjectOp.InsertJoined("straightConnector1", Joint(TEXT_SHAPE, 0), Joint(PICTURE_SHAPE, 0)), vm.objects.joining())
        deck.connections = mapOf(TEXT_SHAPE to listOf(0f to 0f))
        assertEquals(null, vm.objects.joining())
    }

    @Test
    fun a_lines_end_dragged_near_a_point_of_an_object_joins_it_there() {
        val vm = opened()
        deck.connections = mapOf(PICTURE_SHAPE to listOf(0f to 50f, 200f to 50f))
        vm.objects.insertLine()
        val line = vm.objects.single!!.shape
        deck.connector = ConnectorDetails(listOf(100f to 500f, 300f to 500f), null, null)
        vm.objects.refresh()
        vm.objects.dragEnd(1, PICTURE_BOX.x + 4f, PICTURE_BOX.y + 47f, 8f)
        assertEquals(Joint(PICTURE_SHAPE, 0), (vm.objects.drag as ObjectDrag.End).joined)
        vm.objects.drop()
        assertEquals(ObjectOp.SetConnectorEnds(line, null, ConnectorEnd.Site(Joint(PICTURE_SHAPE, 0))), ops().last())
        vm.objects.dragEnd(0, 40f, 30f, 8f)
        vm.objects.drop()
        assertEquals(ObjectOp.SetConnectorEnds(line, ConnectorEnd.At(40f, 30f), null), ops().last())
    }

    @Test
    fun undo_keeps_the_selection_true() {
        val vm = opened()
        vm.tapPicture()
        vm.objects.delete()
        vm.undo()
        assertTrue(vm.objects.selected.isEmpty())
    }
}
