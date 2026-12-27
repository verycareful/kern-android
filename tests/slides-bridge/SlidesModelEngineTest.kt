// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import dev.kern.editors.pptx.ModelView
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 3-D models sent to the engine itself: a request it cannot read, or an answer the bridge cannot read, fails here, and
 * so does a named view that does not show the side it names. Skipped like [KernkraftDeckEngineTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlidesModelEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun fresh(): KernkraftDeck {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = File(temp.root, "new.pptx")
        KernkraftDeck.newDeck(KernkraftDeck.themes().first().name, 960f, 540f, file.path)
        return KernkraftDeck.open(file.path, "dd/MM/yyyy")
    }

    private val buffer = ByteBuffer.allocateDirect(4 * 1025 * 1025)

    /** Which of red, green and blue the middle of the model [shape] shows, seen as [look] says: `r`, `rg` and so on. */
    private fun KernkraftDeck.middle(slide: Int, shape: Int, look: ModelLook = ModelLook(moving = true)): String {
        buffer.clear()
        val shot = modelPicture(slide, shape, look, 1L, buffer)
        val at = (shot.picture.height / 2 * shot.picture.width + shot.picture.width / 2) * 4
        val channels = listOf('r', 'g', 'b').mapIndexed { i, name -> name to (buffer.get(at + i).toInt() and 0xFF) }
        assertTrue("nothing is drawn in the middle: $channels", buffer.get(at + 3).toInt() != 0)
        val most = channels.maxOf { it.second }
        return channels.filter { it.second * 2 > most }.joinToString("") { it.first.toString() }
    }

    @Test
    fun a_model_is_put_in_turned_viewed_and_taken_back_one_step_at_a_time() {
        fresh().use { deck ->
            val slide = deck.opened.slides.first().id
            val model = File(temp.root, "box.glb").apply { writeBytes(box()) }
            val shape = deck.insertModel(slide, model.path, Box(280f, 70f, 400f, 400f)).shapes.single()
            assertEquals("model", deck.slide(slide).layers.single { it.shape == shape }.kind)
            val info = deck.modelInfo(slide, shape)
            assertEquals(listOf(0.0, 0.0, 0.0), info.turns)
            assertEquals(listOf(ModelAnimation("still", 1000.0)), info.animations)

            // Each face has its own colour, so a view shows which side it brought to the front.
            assertEquals("b", deck.middle(slide, shape))
            val shows = mapOf(
                ModelView.BACK to "rb",
                ModelView.LEFT to "r",
                ModelView.RIGHT to "rg",
                ModelView.TOP to "g",
                ModelView.BOTTOM to "gb",
                ModelView.FRONT to "b",
            )
            for ((view, colour) in shows) {
                deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.SetView(shape, view.turns))))
                assertEquals(view.name, colour, deck.middle(slide, shape))
            }

            // A drag to the right brings the left side round, and a drag down brings the top down to the front.
            assertEquals("r", deck.middle(slide, shape, ModelLook(drag = 90.0 to 0.0, moving = true)))
            assertEquals("g", deck.middle(slide, shape, ModelLook(drag = 0.0 to 90.0, moving = true)))
            deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.RotateModel(shape, 90.0, 0.0))))
            assertEquals("r", deck.middle(slide, shape))
            deck.undo()
            assertEquals(listOf(0.0, 0.0, 0.0), deck.modelInfo(slide, shape).turns)
            assertEquals("b", deck.middle(slide, shape, ModelLook(animation = 0, ms = 500.0, moving = true)))
        }
    }

    /**
     * A binary glTF 2.0 file of a cube of side 2 with a colour to each face: the front (+z) blue, the back magenta, the
     * left (-x) red, the right yellow, the top (+y) green and the bottom cyan, with an animation that holds it still for
     * a second.
     */
    private fun box(): ByteArray {
        // Each face's four corners, the colour it has, and its least and greatest corner.
        val faces = listOf(
            Face(floats(-1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f), "0,0,1", "-1,-1,1", "1,1,1"),
            Face(floats(-1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f, -1f), "1,0,0", "-1,-1,-1", "-1,1,1"),
            Face(floats(-1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, -1f, -1f, 1f, -1f), "0,1,0", "-1,1,-1", "1,1,1"),
            Face(floats(1f, -1f, -1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f), "1,0,1", "-1,-1,-1", "1,1,-1"),
            Face(floats(1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f), "1,1,0", "1,-1,-1", "1,1,1"),
            Face(floats(-1f, -1f, -1f, 1f, -1f, -1f, 1f, -1f, 1f, -1f, -1f, 1f), "0,1,1", "-1,-1,-1", "1,-1,1"),
        )
        val indices = shorts(0, 1, 2, 0, 2, 3, 0, 0)
        val times = floats(0f, 1f)
        val places = floats(0f, 0f, 0f, 0f, 0f, 0f)
        val parts = faces.map { it.corners } + listOf(indices, times, places)
        val offsets = parts.runningFold(0) { at, part -> at + part.size }
        val views = parts.indices.joinToString(",") { """{"buffer":0,"byteOffset":${offsets[it]},"byteLength":${parts[it].size}}""" }
        val count = faces.size
        val nodes = faces.indices.joinToString(",") { """{"mesh":$it}""" }
        val meshes = faces.indices.joinToString(",") {
            """{"primitives":[{"attributes":{"POSITION":$it},"indices":$count,"material":$it}]}"""
        }
        val materials = faces.joinToString(",") {
            """{"pbrMetallicRoughness":{"baseColorFactor":[${it.colour},1],"metallicFactor":0},"doubleSided":true}"""
        }
        val corners = faces.indices.joinToString(",") {
            """{"bufferView":$it,"componentType":5126,"count":4,"type":"VEC3","min":[${faces[it].min}],"max":[${faces[it].max}]}"""
        }
        val json = """{"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[${faces.indices.joinToString(",")}]}],
            "nodes":[$nodes],"meshes":[$meshes],"materials":[$materials],
            "accessors":[$corners,
                {"bufferView":$count,"componentType":5123,"count":6,"type":"SCALAR"},
                {"bufferView":${count + 1},"componentType":5126,"count":2,"type":"SCALAR","min":[0],"max":[1]},
                {"bufferView":${count + 2},"componentType":5126,"count":2,"type":"VEC3"}],
            "animations":[{"name":"still","channels":[{"sampler":0,"target":{"node":0,"path":"translation"}}],
                "samplers":[{"input":${count + 1},"output":${count + 2}}]}],
            "bufferViews":[$views],"buffers":[{"byteLength":${offsets.last()}}]}"""
        val text = json.toByteArray().let { it + ByteArray((4 - it.size % 4) % 4) { ' '.code.toByte() } }
        val binary = ByteArrayOutputStream().apply { parts.forEach(::write) }.toByteArray()
            .let { it + ByteArray((4 - it.size % 4) % 4) }
        val out = little(12 + 8 + text.size + 8 + binary.size)
        out.put("glTF".toByteArray()).putInt(2).putInt(out.capacity())
        out.putInt(text.size).put("JSON".toByteArray()).put(text)
        out.putInt(binary.size).put("BIN\u0000".toByteArray()).put(binary)
        return out.array()
    }

    private class Face(val corners: ByteArray, val colour: String, val min: String, val max: String)

    private fun little(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun floats(vararg values: Float): ByteArray = little(values.size * 4).also { out -> values.forEach { out.putFloat(it) } }.array()

    private fun shorts(vararg values: Int): ByteArray = little(values.size * 2).also { out -> values.forEach { out.putShort(it.toShort()) } }.array()
}
