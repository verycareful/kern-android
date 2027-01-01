// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.kern.shared.theme.KernTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a camera cutout at the side of the screen does to an editor's content. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CutoutInsetsTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var view: View
    private var density = 1f
    private var side by mutableStateOf<Dp?>(null)
    private var content by mutableStateOf<Rect?>(null)

    private fun showChrome() {
        compose.setContent {
            view = LocalView.current
            density = LocalDensity.current.density
            KernTheme {
                EditorChrome(
                    title = "a.txt",
                    file = null,
                    dirty = false,
                    loading = false,
                    error = null,
                    hue = Color.Red,
                    onSave = {},
                    exportMimeType = "text/plain",
                    exportFileName = "a.txt",
                    onExportToUri = { _, _ -> },
                ) {
                    side = cutoutSide()
                    Box(Modifier.fillMaxSize().onGloballyPositioned { content = it.boundsInWindow() })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun insets(cutout: Insets, navigation: Insets = Insets.NONE) {
        compose.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                view,
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.displayCutout(), cutout)
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), navigation)
                    .build(),
            )
        }
        compose.waitForIdle()
    }

    private fun sidePx() = side!!.value * density

    @Test
    fun theContentUsesTheFullWidth_andTheSideIsTheSameWhicheverWayThePhoneIsTurned() {
        showChrome()
        for (cutout in listOf(Insets.of(CUTOUT, 0, 0, 0), Insets.of(0, 0, CUTOUT, 0))) {
            insets(cutout)
            assertEquals(0f, content!!.left, 0f)
            assertEquals(view.width.toFloat(), content!!.right, 0f)
            assertEquals(CUTOUT.toFloat(), sidePx(), ROUNDING)
        }
    }

    @Test
    fun aNavigationBarAtTheSide_isStillCleared() {
        showChrome()
        insets(Insets.of(CUTOUT, 0, 0, 0), navigation = Insets.of(0, 0, BAR, 0))
        assertEquals(0f, content!!.left, 0f)
        assertEquals((view.width - BAR).toFloat(), content!!.right, 0f)
        assertEquals(CUTOUT.toFloat(), sidePx(), ROUNDING)
    }

    @Test
    fun aCutoutUnderANavigationBar_countsOnlyPastTheBar() {
        showChrome()
        insets(Insets.of(0, 0, CUTOUT, 0), navigation = Insets.of(0, 0, BAR, 0))
        assertEquals((CUTOUT - BAR).toFloat(), sidePx(), ROUNDING)
    }

    @Test
    fun aCutoutAtTheTop_leavesTheSidesAlone() {
        showChrome()
        insets(Insets.of(0, CUTOUT, 0, 0))
        assertEquals(0.dp, side)
    }

    @Test
    fun theMargin_isTheLargerOfTheTwo_neverTheirSum() {
        assertEquals(18.dp, marginPastCutout(cutout = 0.dp, own = 18.dp, inner = 26.dp))
        assertEquals(18.dp, marginPastCutout(cutout = 40.dp, own = 18.dp, inner = 26.dp))
        assertEquals(34.dp, marginPastCutout(cutout = 60.dp, own = 18.dp, inner = 26.dp))
    }

    private companion object {
        const val CUTOUT = 90
        const val BAR = 48
        const val ROUNDING = 0.5f
    }
}
