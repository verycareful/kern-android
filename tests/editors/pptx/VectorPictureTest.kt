package dev.kern.editors.pptx

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VectorPictureTest {
    @Test
    fun an_svg_takes_its_shape_from_its_view_box_or_its_size() {
        fun of(text: String) = PicturePick.vectorSize(text.toByteArray())
        assertEquals(40 to 20, of("""<?xml version="1.0"?><svg xmlns="x" viewBox="0 0 40 20" width="5">"""))
        assertEquals(30 to 60, of("""<svg width="30px" height='60'/>"""))
        assertEquals(1 to 1, of("<svg>"))
        assertNull(of("a picture of words"))
    }

    @Test
    fun a_metafile_takes_its_shape_from_its_header() {
        val emf = ByteBuffer.allocate(88).order(ByteOrder.LITTLE_ENDIAN)
        emf.putInt(0, 1).putInt(32, 300).putInt(36, 100).putInt(40, 0x464D4520)
        assertEquals(300 to 100, PicturePick.vectorSize(emf.array()))
        val wmf = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
        wmf.putInt(0, 0x9AC6CDD7.toInt()).putShort(6, 10).putShort(8, 10).putShort(10, 110).putShort(12, 60)
        assertEquals(100 to 50, PicturePick.vectorSize(wmf.array()))
    }
}
