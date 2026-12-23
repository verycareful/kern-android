package dev.kern.editors.markdown

import dev.kern.markdownbridge.KernkraftMarkdown
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** kernkraft's preview page as Kern loads it: its security policy, its assets, and the calls that drive it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MarkdownPageTest {

    private val template = File("assets/preview/preview.html").readText()

    private val theme = MarkdownPage.Theme(
        dark = true, background = "#111111", text = "#EEEEEE", muted = "#999999",
        border = "#333333", surface = "#222222", accent = "#3D5AFE",
    )

    /** The argument of a `window.kernPreview.<method>(...)` call. */
    private fun argument(call: String, method: String): JSONObject {
        val prefix = "window.kernPreview.$method("
        assertTrue(call, call.startsWith(prefix) && call.endsWith(");"))
        return JSONObject(call.removePrefix(prefix).removeSuffix(");"))
    }

    @Test
    fun thePage_isKernkraftsTemplate_loadedFromTheBundledAssets() {
        assertEquals("file:///android_asset/preview/", MarkdownPage.BASE_URL)
        assertEquals("preview/preview.html", MarkdownPage.TEMPLATE_ASSET)
        assertTrue(template.contains("<script src=\"preview.js\"></script>"))
        val refs = Regex("(?:src|href)=\"([^\"]+)\"").findAll(template).map { it.groupValues[1] }.toList()
        assertTrue(refs.isNotEmpty())
        for (ref in refs) assertTrue(ref, File("assets/preview/$ref").isFile)
    }

    @Test
    fun theDocument_putsThePolicyFirstInTheHead_andAllowsOnlyBundledScripts_andDataImages() {
        val html = MarkdownPage.document(template)
        val meta = html.indexOf("<meta http-equiv=\"Content-Security-Policy\"")
        assertTrue(html.substring(0, meta).endsWith("<head>"))
        assertOutsideComments(html, meta)
        assertTrue(html.contains("script-src file:;"))
        assertTrue(html.contains("img-src data:;"))
        assertTrue(html.contains("default-src 'none'"))
        assertFalse(html.contains("unsafe-eval"))
        assertFalse(Regex("script-src[^;]*unsafe-inline").containsMatchIn(html))
    }

    @Test
    fun aHeadTagInsideAComment_isPassedOver() {
        val template = "<!DOCTYPE html>\n<!-- the <head> below loads preview.css -->\n" +
            "<html><head><link rel=\"stylesheet\" href=\"preview.css\"></head><body></body></html>"
        val html = MarkdownPage.document(template)
        val meta = html.indexOf("<meta http-equiv=\"Content-Security-Policy\"")
        assertOutsideComments(html, meta)
        assertTrue(html.substring(0, meta).endsWith("<html><head>"))
    }

    @Test
    fun aHeadOnlyInsideAnUnclosedComment_givesAPageOfItsOwnWithThePolicy() {
        val html = MarkdownPage.document("<html><!-- <head> never closed")
        assertTrue(html.startsWith("<!DOCTYPE html><html><head><meta http-equiv=\"Content-Security-Policy\""))
    }

    private fun assertOutsideComments(html: String, at: Int) {
        assertTrue(at >= 0)
        for (comment in Regex("<!--[\\s\\S]*?(?:-->|$)").findAll(html)) {
            assertFalse("policy inside ${comment.value}", at in comment.range)
        }
    }

    @Test
    fun aTemplateWithNoHead_stillGetsThePolicy() {
        assertTrue(MarkdownPage.document("").contains("Content-Security-Policy"))
    }

    @Test
    fun aRender_isShownWithItsFlags() {
        val rendered = KernkraftMarkdown.Rendered("<p>x</p>", hasMath = true, hasCode = false, hasMermaid = true, problems = emptyList())
        val content = MarkdownPage.content(KernkraftMarkdown.Result.Ok(rendered), "missing") { it }
        val shown = argument(MarkdownPage.show(content), "show")
        assertEquals("<p>x</p>", shown.getString("body"))
        assertTrue(shown.getBoolean("hasMath"))
        assertFalse(shown.getBoolean("hasCode"))
        assertTrue(shown.getBoolean("hasMermaid"))
    }

    @Test
    fun aBuildWithoutTheEngine_showsItsNote_inPlaceOfTheDocument() {
        val content = MarkdownPage.content(KernkraftMarkdown.Result.EngineMissing, "No <engine> here") { it }
        assertEquals("<p class=\"kern-note\">No &lt;engine&gt; here</p>", content.body)
        assertFalse(content.hasMath || content.hasCode || content.hasMermaid)
    }

    @Test
    fun aFailedRender_showsItsNote_withTheEnginesMessage() {
        val content = MarkdownPage.content(KernkraftMarkdown.Result.Failed("Io", "gone"), "missing") { "Failed: $it" }
        assertEquals("<p class=\"kern-note\">Failed: gone</p>", content.body)
    }

    @Test
    fun thePage_getsTheMissingImageLabel_andTheTheme() {
        val label = "Image \"missing\" </script>"
        val strings = MarkdownPage.setStrings(label)
        assertFalse(strings, strings.contains("</script>"))
        assertEquals(label, argument(strings, "setStrings").getString("imageMissing"))
        val colours = argument(MarkdownPage.setTheme(theme), "setTheme")
        assertTrue(colours.getBoolean("dark"))
        assertEquals("#3D5AFE", colours.getString("accent"))
        assertEquals("#222222", colours.getString("surface"))
        assertEquals(16.0, colours.getDouble("fontSize"), 0.0)
        assertEquals(24.0, argument(MarkdownPage.setTheme(theme.copy(fontSize = 24f)), "setTheme").getDouble("fontSize"), 0.0)
    }

    @Test
    fun thePagesEvents_reachKern_asHostCalls() {
        assertTrue(MarkdownPage.LISTEN.contains("window.kernPreview.onEvent"))
        assertTrue(MarkdownPage.LISTEN.contains("window.${MarkdownPage.HOST_NAME}.post(JSON.stringify(e))"))
    }

    @Test
    fun aDiagramError_reachesKern_withItsLinesAndMessage() {
        val event = MarkdownPage.parseEvent(
            """{"type":"problems","problems":[{"lines":[3,5],"kind":"diagram","message":"Parse error on line 2"},""" +
                """{"lines":[0,0],"kind":"math","message":"no line"},{"kind":"math"}]}""",
        )
        assertEquals(
            MarkdownPage.Event.Problems(listOf(KernkraftMarkdown.Problem(3..5, "diagram", "Parse error on line 2"))),
            event,
        )
    }

    @Test
    fun thePagesPlace_reachesKern_withinThePage() {
        assertEquals(MarkdownPage.Event.Place(250_000), MarkdownPage.parseEvent("""{"type":"place","place":250000}"""))
        assertEquals(MarkdownPage.Event.Place(1_000_000), MarkdownPage.parseEvent("""{"type":"place","place":1000400}"""))
        assertNull(MarkdownPage.parseEvent("""{"type":"place","place":null}"""))
    }

    @Test
    fun aTappedLink_reachesKern_andOtherEventsDoNot() {
        assertEquals(MarkdownPage.Event.Link("https://example.com"), MarkdownPage.parseEvent("""{"type":"link","href":"https://example.com"}"""))
        assertNull(MarkdownPage.parseEvent("""{"type":"scroll","line":4}"""))
        assertNull(MarkdownPage.parseEvent("not json"))
    }

    @Test
    fun previewStylesheet_usesKernFonts_andBundlesThem() {
        val css = File("assets/preview/preview.css").readText()
        assertTrue(css.contains("font-family: var(--text-font, \"Outfit\""))
        assertTrue(css.contains("font-family: var(--code-font, \"IBM Plex Mono\""))
        val urls = Regex("url\\(([^)]+)\\)").findAll(css).map { it.groupValues[1] }.toList()
        assertTrue(urls.isNotEmpty())
        for (url in urls) assertTrue(url, File("assets/preview/$url").isFile)
    }

    @Test
    fun aPreparedCall_isTheShowCall() {
        val content = MarkdownPage.Content("<p>a</p>", hasMath = true, hasCode = false, hasMermaid = false)
        assertEquals(MarkdownPage.show(content), MarkdownPage.prepare(content).script)
    }

    @Test
    fun a_tap_and_a_selection_of_the_page_are_read() {
        assertEquals(MarkdownPage.Event.Tap, MarkdownPage.parseEvent("""{"type":"tap"}"""))
        assertEquals(MarkdownPage.Event.Selection(true), MarkdownPage.parseEvent("""{"type":"selection","selected":true}"""))
        assertEquals(MarkdownPage.Event.Selection(false), MarkdownPage.parseEvent("""{"type":"selection","selected":false}"""))
        assertNull(MarkdownPage.parseEvent("""{"type":"selection"}"""))
    }

    @Test
    fun the_room_for_the_bars_is_given_to_the_page_as_padding() {
        val script = MarkdownPage.setInsets(56, 112)
        assertTrue(script, script.contains("paddingTop='56px'") && script.contains("paddingBottom='112px'"))
        assertTrue(script, script.contains("scrollPaddingTop='56px'"))
    }
}
