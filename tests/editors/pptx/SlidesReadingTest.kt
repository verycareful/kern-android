// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.ControlKind
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.ObjectEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a screen reader hears of a slide's objects, and in which order. */
class SlidesReadingTest {

    private fun layer(shape: Int, name: String, alt: String = "", origin: LayerOrigin = LayerOrigin.SLIDE) = LayerInfo(
        shape.toLong(), origin, shape, 1, Box(0f, 0f, 10f, 10f), Box(0f, 0f, 10f, 10f), 0f, false, false, "shape", name, alt,
    )

    private fun entry(shape: Int, group: Int? = null) = ObjectEntry(shape, "shape", "Object $shape", false, group)

    private fun words(layers: List<LayerInfo>, entries: List<ObjectEntry>, text: Map<Int, List<String>>) =
        spokenObjects(layers, entries) { text[it.shape].orEmpty() }.map { it.words }

    @Test
    fun the_order_is_the_drawing_order() {
        val heard = words(
            listOf(layer(3, "Title"), layer(2, "Body")),
            listOf(entry(3), entry(2)),
            mapOf(2 to listOf("Second"), 3 to listOf("First")),
        )
        assertEquals(listOf("First", "Second"), heard)
    }

    @Test
    fun an_object_is_read_by_its_description_then_its_text() {
        val heard = words(listOf(layer(2, "Box", alt = "A warning sign")), listOf(entry(2)), mapOf(2 to listOf("Stop", "", "Look")))
        assertEquals(listOf("A warning sign. Stop. Look"), heard)
    }

    @Test
    fun an_object_with_neither_is_read_by_its_name() {
        assertEquals(listOf("Picture 4"), words(listOf(layer(4, "Picture 4")), listOf(entry(4)), emptyMap()))
    }

    @Test
    fun a_group_is_read_with_the_text_of_everything_in_it() {
        val heard = words(
            listOf(layer(5, "Group 5")),
            listOf(entry(5), entry(6, group = 5), entry(7, group = 5), entry(8, group = 7)),
            mapOf(6 to listOf("Left"), 8 to listOf("Inner")),
        )
        assertEquals(listOf("Left. Inner"), heard)
    }

    @Test
    fun a_template_object_is_read_only_when_it_has_a_description() {
        val heard = words(
            listOf(
                layer(2, "Line", origin = LayerOrigin.MASTER),
                layer(3, "Logo", alt = "Company logo", origin = LayerOrigin.LAYOUT),
                layer(2, "Body"),
            ),
            listOf(entry(2)),
            mapOf(2 to listOf("Body text")),
        )
        assertEquals(listOf("Company logo", "Body text"), heard)
    }

    @Test
    fun a_control_is_read_by_what_it_holds_or_says() {
        val layers = listOf(layer(21, "TextBox1").copy(kind = "control"), layer(22, "CommandButton1").copy(kind = "control"))
        val controls = listOf(
            control(21, ControlKind.TEXT_BOX, "TextBox1", Box(0f, 0f, 10f, 10f), "Sam"),
            control(22, ControlKind.COMMAND_BUTTON, "CommandButton1", Box(0f, 0f, 10f, 10f), "Greet me"),
        )
        assertEquals(listOf("Sam", "Greet me"), spokenObjects(layers, emptyList(), controls) { emptyList() }.map { it.words })
    }
}

