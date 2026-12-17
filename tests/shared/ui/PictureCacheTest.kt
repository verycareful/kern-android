package dev.kern.shared.ui

import android.graphics.Bitmap
import androidx.compose.ui.unit.IntSize
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures are decoded at a power-of-two sample that never leaves them smaller than shown, and kept. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PictureCacheTest {

    private fun png(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Test
    fun sampleFor_isTheLargestPowerOfTwoThatStillCoversTheBox() {
        val photo = IntSize(4000, 3000)
        assertEquals(1, PictureCache.sampleFor(photo, IntSize(4000, 3000)))
        assertEquals(1, PictureCache.sampleFor(photo, IntSize(2001, 1000)))
        assertEquals(2, PictureCache.sampleFor(photo, IntSize(2000, 1500)))
        assertEquals(4, PictureCache.sampleFor(photo, IntSize(1000, 700)))
        // Cropped into a tall box, the height decides.
        assertEquals(2, PictureCache.sampleFor(photo, IntSize(300, 1400)))
    }

    @Test
    fun sampleFor_aBoxNotYetLaidOut_decodesInFull() {
        assertEquals(1, PictureCache.sampleFor(IntSize(4000, 3000), IntSize.Zero))
    }

    @Test
    fun sizeOf_readsTheHeaderAndRefusesWhatIsNotAPicture() {
        assertEquals(IntSize(640, 480), PictureCache.sizeOf(png(640, 480)))
        assertNull(PictureCache.sizeOf("not a picture".toByteArray()))
    }

    @Test
    fun decode_downsamplesAndKeepsTheResult() {
        val bytes = png(640, 480)
        val decoded = PictureCache.decode(bytes, 4)!!
        assertEquals(160 to 120, decoded.width to decoded.height)
        assertEquals(160, PictureCache.cached(bytes, 4)!!.width)
        assertEquals(160, PictureCache.anyCached(bytes)!!.width)
        assertNull(PictureCache.cached(bytes, 2))
        assertNull(PictureCache.cached(png(640, 480), 4))
    }
}
