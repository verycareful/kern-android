// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.place

import android.app.Application
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.webkit.WebView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.editors.markdown.MarkdownPreview
import dev.kern.editors.pdf.PdfEditorScreen
import dev.kern.editors.pdf.PdfEditorViewModel
import dev.kern.markdownbridge.KernkraftMarkdown
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The places that need a device: a PDF's pages, and the Markdown preview's page in its WebView. */
@RunWith(AndroidJUnit4::class)
class EditorPlaceInstrumentedTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val dir = File(app.cacheDir, "place-test").apply { deleteRecursively(); mkdirs() }
    private var screen by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var composed = false

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    private fun show(content: (@Composable () -> Unit)?) {
        compose.runOnUiThread { screen = content }
        if (composed) return
        composed = true
        val settings = KernSettings.create(app)
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) { KernTheme { screen?.invoke() } }
        }
    }

    /** A PDF whose pages are of two heights, so a page's height is not the first page's. */
    private fun pdf(pages: Int): Uri {
        val file = File(dir, "book.pdf")
        val document = PdfDocument()
        repeat(pages) { i ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(400, if (i % 2 == 0) 300 else 1_200, i + 1).create())
            document.finishPage(page)
        }
        file.outputStream().use(document::writeTo)
        document.close()
        return Uri.fromFile(file)
    }

    private fun openPdf(uri: Uri): Pair<PdfEditorViewModel, ViewModelStore> {
        val models = ViewModelStore()
        lateinit var vm: PdfEditorViewModel
        instrumentation.runOnMainSync {
            vm = PdfEditorViewModel(app)
            models.put("vm", vm)
        }
        show { PdfEditorScreen(filePath = uri.toString(), onOpenCopy = {}, vm = vm) }
        compose.waitUntil(20_000) { !vm.loading && vm.pageShapesRead }
        compose.waitForIdle()
        return vm to models
    }

    private fun leave(models: ViewModelStore) {
        show(null)
        compose.waitForIdle()
        instrumentation.runOnMainSync { models.clear() }
    }

    @Test
    fun aPdf_opensAtThePageItWasLeftAt_orAtTheLastWhenShorter() {
        val uri = pdf(pages = 40)
        PlaceStore.of(app).put(uri, mapOf(PlaceKeeper.PAGE to 21, PlaceKeeper.PART to 600_000))
        val (vm, models) = openPdf(uri)
        compose.waitUntil(10_000) { vm.places[PlaceKeeper.PART] > 0 }
        compose.waitForIdle()
        assertEquals(21, vm.places[PlaceKeeper.PAGE])
        assertEquals(600_000f, vm.places[PlaceKeeper.PART].toFloat(), 10_000f)
        leave(models)
        val kept = PlaceStore.of(app).get(uri)
        assertEquals(21, kept[PlaceKeeper.PAGE])

        PlaceStore.of(app).put(uri, mapOf(PlaceKeeper.PAGE to 500))
        val (shorter, others) = openPdf(uri)
        val page = shorter.places[PlaceKeeper.PAGE]
        assertTrue("$page", page in 36..39)
        leave(others)
    }

    private fun webView(root: View = compose.activity.window.decorView): WebView? = when (root) {
        is WebView -> root
        is ViewGroup -> (0 until root.childCount).firstNotNullOfOrNull { webView(root.getChildAt(it)) }
        else -> null
    }

    private fun scrollY(): Int {
        var y = 0
        instrumentation.runOnMainSync { y = webView()?.scrollY ?: 0 }
        return y
    }

    @Test
    fun thePreview_opensWhereItWasLeft() {
        val body = (1..400).joinToString("") { "<p>Paragraph $it</p>" }
        val result = KernkraftMarkdown.Result.Ok(KernkraftMarkdown.Rendered(body, false, false, false, emptyList()))
        var place by mutableIntStateOf(0)
        val preview: @Composable () -> Unit = {
            MarkdownPreview(result, KernTheme.colors, Color.Red, place = place, onPlace = { place = it })
        }
        show(preview)
        // Until the page has opened it reports no place, so the scroll is repeated until one comes.
        compose.waitUntil(20_000) {
            instrumentation.runOnMainSync { webView()?.let { it.scrollTo(0, if (it.scrollY == 4_000) 4_001 else 4_000) } }
            place > 0
        }
        val earlier = place
        instrumentation.runOnMainSync { webView()!!.scrollTo(0, 5_000) }
        compose.waitUntil(10_000) { place > earlier + 10_000 }
        val left = place
        assertEquals(5_000, scrollY())
        show(null)
        compose.waitForIdle()
        assertEquals(null, webView())
        show(preview)
        compose.waitUntil(20_000) { scrollY() > 0 }
        Thread.sleep(300)
        assertEquals(5_000f, scrollY().toFloat(), 3f)
        assertEquals(left.toFloat(), place.toFloat(), 300f)
    }
}
