// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.markdown

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * kernkraft's preview page in a real WebView, driven as [MarkdownPreview] drives it:
 * the body shows, a missing image takes the label Kern gives, the theme applies, and
 * a diagram that fails reaches Kern as a problem with its message.
 */
@RunWith(AndroidJUnit4::class)
class MarkdownPreviewInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var view: WebView
    private val events = LinkedBlockingQueue<String>()

    @SuppressLint("SetJavaScriptEnabled")
    @Before
    fun loadThePage() {
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            view = WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun post(json: String) {
                            events.put(json)
                        }
                    },
                    MarkdownPage.HOST_NAME,
                )
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) = loaded.countDown()
                }
                val template = context.assets.open(MarkdownPage.TEMPLATE_ASSET).bufferedReader().use { it.readText() }
                loadDataWithBaseURL(MarkdownPage.BASE_URL, MarkdownPage.document(template), "text/html", "utf-8", null)
            }
        }
        assertTrue("the page did not load", loaded.await(20, TimeUnit.SECONDS))
        run(MarkdownPage.LISTEN)
    }

    private fun run(script: String): String {
        val answer = LinkedBlockingQueue<String>()
        instrumentation.runOnMainSync { view.evaluateJavascript(script) { answer.put(it ?: "null") } }
        return answer.poll(20, TimeUnit.SECONDS) ?: error("no answer to $script")
    }

    private fun show(content: MarkdownPage.Content): MarkdownPage.Event.Problems {
        run(MarkdownPage.show(content))
        while (true) {
            val json = events.poll(30, TimeUnit.SECONDS) ?: error("the page sent no problems event")
            (MarkdownPage.parseEvent(json) as? MarkdownPage.Event.Problems)?.let { return it }
        }
    }

    @Test
    fun aBody_shows_andAMissingImage_takesKernsLabel() {
        run(MarkdownPage.setStrings("Image not available offline"))
        val problems = show(MarkdownPage.Content("<h1>Title</h1><p><img src=\"data:,\" alt=\"cat\"></p>", false, false, false))
        assertEquals(emptyList<Any>(), problems.problems)
        assertTrue(run("document.querySelector('h1').textContent"), run("document.querySelector('h1').textContent") == "\"Title\"")
        assertEquals("\"Image not available offline: cat\"", run("document.querySelector('.image-missing').textContent"))
    }

    @Test
    fun theTheme_applies() {
        run(MarkdownPage.setTheme(MarkdownPage.Theme(true, "#111111", "#EEEEEE", "#999999", "#333333", "#222222", "#3D5AFE")))
        assertEquals("\"dark\"", run("document.documentElement.getAttribute('data-theme')"))
        assertEquals("\"#3D5AFE\"", run("document.documentElement.style.getPropertyValue('--accent')"))
    }

    @Test
    fun aDiagramThatFails_reachesKern_withItsMessage() {
        val body = "<pre data-sourcepos=\"1:1-3:3\"><code class=\"language-mermaid\">graph LR\n  A --&gt;&gt;&gt; B\n</code></pre>"
        val problems = show(MarkdownPage.Content(body, false, false, true)).problems
        assertEquals(1, problems.size)
        assertEquals("diagram", problems.single().kind)
        assertEquals(1..3, problems.single().lines)
        assertTrue(problems.single().message.isNotEmpty())
    }
}
