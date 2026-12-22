// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.markdown

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.markdownbridge.KernkraftMarkdown
import dev.kern.shared.theme.KernTheme
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * [MarkdownPreview] itself, with its own WebView: a document cannot run a script, load a file or
 * leave the page, and the preview outlives being hidden and the end of its process.
 */
@RunWith(AndroidJUnit4::class)
class MarkdownPreviewIsolationTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var body by mutableStateOf("")
    private var hidden by mutableStateOf(false)
    private var drawn by mutableIntStateOf(0)

    private fun show(first: String) {
        body = first
        compose.setContent {
            KernTheme {
                val rendered = KernkraftMarkdown.Rendered(body, hasMath = false, hasCode = false, hasMermaid = false, emptyList())
                MarkdownPreview(
                    KernkraftMarkdown.Result.Ok(rendered),
                    KernTheme.colors,
                    Color.Red,
                    hidden = hidden,
                    onPageProblems = { drawn++ },
                )
            }
        }
        awaitDrawn(1)
    }

    private fun awaitDrawn(times: Int) = compose.waitUntil(TIMEOUT_MS) { drawn >= times }

    private fun find(view: View): WebView? = when (view) {
        is WebView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
        else -> null
    }

    private fun webView(): WebView? {
        var found: WebView? = null
        instrumentation.runOnMainSync { found = find(compose.activity.window.decorView) }
        return found
    }

    private fun run(script: String): String {
        val view = checkNotNull(webView())
        val answer = LinkedBlockingQueue<String>()
        instrumentation.runOnMainSync { view.evaluateJavascript(script) { answer.put(it ?: "null") } }
        return answer.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS) ?: error("no answer to $script")
    }

    private fun request(url: String) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = false
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }

    @Test
    fun scriptsHandlersAndFramesInTheDocument_doNothing() {
        show(
            """
            <p id="end">text</p>
            <script>window.ran = "script"</script>
            <img src="missing.png" onerror="window.ran = 'handler'">
            <svg onload="window.ran = 'svg'"></svg>
            <iframe srcdoc="<script>parent.ran = 'frame'</script>"></iframe>
            <a id="js" href="javascript:window.ran = 'link'">x</a>
            """.trimIndent(),
        )
        assertEquals("\"text\"", run("document.getElementById('end').textContent"))
        run("document.getElementById('js').click()")
        Thread.sleep(SETTLE_MS)
        assertEquals("null", run("window.ran || null"))
        // A script the body itself adds to the page is refused by the policy too.
        run("var s = document.createElement('script'); s.textContent = 'window.ran = 1'; document.body.appendChild(s);")
        assertEquals("null", run("window.ran || null"))
    }

    @Test
    fun theView_readsNoFileOrContent_andAnswersOnlyForItsOwnAssets() {
        show("<p>text</p>")
        val view = checkNotNull(webView())
        instrumentation.runOnMainSync {
            assertFalse(view.settings.allowFileAccess)
            assertFalse(view.settings.allowContentAccess)
            val client = view.webViewClient
            assertNull(client.shouldInterceptRequest(view, request("file:///android_asset/preview/preview.css")))
            for (url in listOf("https://example.org/a.js", "file:///sdcard/a.txt", "file:///android_asset/notices/a.txt", "content://media/1")) {
                val answer = client.shouldInterceptRequest(view, request(url))
                assertNotNull(url, answer)
                assertEquals(url, -1, answer!!.data.read())
            }
            assertTrue(client.shouldOverrideUrlLoading(view, request("https://example.org/")))
        }
    }

    @Test
    fun aTappedLink_asksOnce_andThePageStays() {
        show("<p><a id=\"a\" href=\"https://example.org/page\">link</a></p>")
        val page = run("location.href")
        run("document.getElementById('a').click()")
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText("https://example.org/page").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("https://example.org/page").assertIsDisplayed()
        assertEquals(page, run("location.href"))
        assertEquals("\"link\"", run("document.getElementById('a').textContent"))
    }

    @Test
    fun hidden_thePageStaysLoaded_andShowsTheNewBodyWhenItIsBack() {
        show("<p>first</p>")
        run("window.kept = true")
        val before = webView()
        hidden = true
        compose.waitForIdle()
        body = "<p>second</p>"
        hidden = false
        awaitDrawn(2)
        assertSame(before, webView())
        assertEquals("true", run("window.kept"))
        assertEquals("\"second\"", run("document.querySelector('p').textContent"))
    }

    @Test
    fun whenThePagesProcessEnds_theDocumentIsShownAgain() {
        show("<p>text</p>")
        val before = checkNotNull(webView())
        instrumentation.runOnMainSync { before.loadUrl("chrome://crash") }
        awaitDrawn(2)
        assertNotSame(before, webView())
        assertEquals("\"text\"", run("document.querySelector('p').textContent"))
    }

    @Test
    fun whenItEndsWhileHidden_thePageIsLoadedWhenItIsShown() {
        show("<p>text</p>")
        hidden = true
        compose.waitForIdle()
        instrumentation.runOnMainSync { webViewNow()!!.loadUrl("chrome://crash") }
        compose.waitUntil(TIMEOUT_MS) { webView() == null }
        hidden = false
        awaitDrawn(2)
        assertEquals("\"text\"", run("document.querySelector('p').textContent"))
    }

    private fun webViewNow(): WebView? = find(compose.activity.window.decorView)

    private companion object {
        const val TIMEOUT_MS = 20_000L
        const val SETTLE_MS = 500L
    }
}
