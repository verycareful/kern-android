package dev.kern.i18n

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The platform's likely script, which a tag stored without one is matched by. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35])
class LikelyScriptTest {

    @Test
    fun the_country_decides_the_script_of_a_tag_without_one() {
        assertEquals("Hant", likelyScript("zh-HK"))
        assertEquals("Hans", likelyScript("zh-CN"))
        assertEquals("Arab", likelyScript("ps-PK"))
        assertEquals("Arab", likelyScript("pa-PK"))
        assertEquals("Latn", likelyScript("sq-AL"))
    }

    @Test
    fun a_language_nobody_knows_has_none() {
        assertEquals("", likelyScript("xx"))
    }
}
