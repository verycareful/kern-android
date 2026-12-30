package dev.kern.editors.pptx

import org.junit.Assert.assertEquals
import org.junit.Test

class ShapeGalleryTest {
    @Test
    fun every_preset_that_is_not_a_line_is_offered_once_under_its_own_name() {
        val shapes = SHAPE_GROUPS.flatMap { it.shapes }
        assertEquals(176, shapes.map { it.first }.toSet().size)
        assertEquals(176, shapes.map { it.second }.toSet().size)
        assertEquals(176, shapes.size)
    }
}
