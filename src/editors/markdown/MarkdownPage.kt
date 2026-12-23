package dev.kern.editors.markdown

import dev.kern.markdownbridge.KernkraftMarkdown
import dev.kern.shared.place.PlaceKeeper
import org.json.JSONArray
import org.json.JSONObject

/**
 * The preview page: kernkraft's `preview.html`, its script and stylesheet, KaTeX,
 * highlight.js and Mermaid, copied into `assets/preview/` from kernkraft (see
 * `src/pdf-bridge/README.md`). The page is loaded once with [BASE_URL] as its base,
 * then driven through `window.kernPreview` with the calls built here.
 *
 * [document] adds Kern's content security policy to the template: scripts only from
 * `file:` URLs, which the WebView cannot read beyond the bundled assets, so a
 * `<script>`, an `on*=` handler or a `javascript:` link written in the Markdown never
 * runs. Images are limited to `data:` URIs, which is how kernkraft delivers local
 * pictures; anything else gets the page's labelled placeholder, so the preview makes
 * no network requests.
 */
object MarkdownPage {
    const val BASE_URL = "file:///android_asset/preview/"

    /** The template's path inside the app's assets. */
    const val TEMPLATE_ASSET = "preview/preview.html"

    /** The name the page's events are posted to. */
    const val HOST_NAME = "KernPreviewHost"

    /** Hands every event of the page to [HOST_NAME]. */
    const val LISTEN =
        "window.kernPreview.onEvent(function (e) { window.$HOST_NAME.post(JSON.stringify(e)); });"

    /**
     * Posts a tap that nothing on the page took, and whether text is selected. A tap on a
     * link or a control is that element's, and a tap that only drops a selection is not one.
     */
    const val WATCH_TOUCHES =
        "(function () {" +
            "if (window.kernTouchesWatched) return; window.kernTouchesWatched = true;" +
            "var post = function (e) { window.$HOST_NAME.post(JSON.stringify(e)); };" +
            "var text = function () { return String(window.getSelection()); };" +
            "var selected = false, selectedAtDown = false;" +
            "document.addEventListener('selectionchange', function () {" +
            "var now = text() !== ''; if (now !== selected) { selected = now; post({ type: 'selection', selected: now }); } });" +
            "document.addEventListener('pointerdown', function () { selectedAtDown = text() !== ''; }, true);" +
            "document.addEventListener('click', function (e) {" +
            "if (e.defaultPrevented || selectedAtDown || text() !== '') return;" +
            "if (e.target.closest && e.target.closest('a, area, button, input, label, select, summary, textarea')) return;" +
            "post({ type: 'tap' }); });" +
            "})();"

    /** A comment, which may hold anything and runs to the end when unclosed, or a head tag. */
    private val HEAD_OR_COMMENT =
        Regex("<!--[\\s\\S]*?(?:-->|$)|<head(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)

    private const val CONTENT_POLICY =
        "default-src 'none'; script-src file:; style-src file: 'unsafe-inline'; " +
            "img-src data:; font-src file: data:; base-uri 'none'; form-action 'none'"

    /** The body's normal text size in CSS pixels, the page's own default. */
    const val FONT_SIZE = 16f

    /** Colours from the app theme, as CSS colour strings, and the text size. */
    data class Theme(
        val dark: Boolean,
        val background: String,
        val text: String,
        val muted: String,
        val border: String,
        val surface: String,
        val accent: String,
        /** The body's text size in CSS pixels; headings and code scale with it. */
        val fontSize: Float = FONT_SIZE,
    )

    /** What the page shows: a body from kernkraft and the libraries it needs. */
    data class Content(val body: String, val hasMath: Boolean, val hasCode: Boolean, val hasMermaid: Boolean)

    /**
     * An event the page sent: a tapped link, the maths and diagrams that failed in the body just
     * shown, or how far down its height the page is now, in [PlaceKeeper.PARTS]ths.
     */
    sealed interface Event {
        data class Link(val href: String) : Event
        data class Problems(val problems: List<KernkraftMarkdown.Problem>) : Event
        data class Place(val place: Int) : Event
        data object Tap : Event
        data class Selection(val selected: Boolean) : Event
    }

    /**
     * [template] with the content policy as the first thing in its head. The head tag is
     * looked for outside comments: a policy put inside a comment would leave the page with
     * none.
     */
    fun document(template: String): String {
        val meta = "<meta http-equiv=\"Content-Security-Policy\" content=\"$CONTENT_POLICY\">"
        val head = HEAD_OR_COMMENT.findAll(template).firstOrNull { !it.value.startsWith("<!--") }
            ?: return "<!DOCTYPE html><html><head>$meta</head><body></body></html>"
        val at = head.range.last + 1
        return template.substring(0, at) + meta + template.substring(at)
    }

    /**
     * What to show for a render: its body, or for a build without the library or a
     * render that failed, a note in place of the document. The caller words the notes
     * in the app's language.
     */
    fun content(result: KernkraftMarkdown.Result, engineMissing: String, failed: (message: String) -> String): Content =
        when (result) {
            is KernkraftMarkdown.Result.Ok ->
                result.rendered.let { Content(it.body, it.hasMath, it.hasCode, it.hasMermaid) }
            KernkraftMarkdown.Result.EngineMissing -> note(engineMissing)
            is KernkraftMarkdown.Result.Failed -> note(failed(result.message))
        }

    private fun note(text: String) =
        Content("<p class=\"kern-note\">${escape(text)}</p>", hasMath = false, hasCode = false, hasMermaid = false)

    /**
     * Gives the page [top] and [bottom] CSS pixels of room under the bars, which lie over it,
     * and has a jump to a heading land below the top bar.
     */
    fun setInsets(top: Int, bottom: Int): String =
        "(function () { var s = document.documentElement.style; " +
            "s.paddingTop='${top}px'; s.paddingBottom='${bottom}px'; " +
            "s.scrollPaddingTop='${top}px'; s.scrollPaddingBottom='${bottom}px'; })();"

    fun setStrings(imageMissing: String): String =
        call("setStrings", JSONObject().put("imageMissing", imageMissing))

    fun setTheme(theme: Theme): String = call(
        "setTheme",
        JSONObject()
            .put("dark", theme.dark)
            .put("background", theme.background)
            .put("text", theme.text)
            .put("muted", theme.muted)
            .put("border", theme.border)
            .put("surface", theme.surface)
            .put("accent", theme.accent)
            .put("fontSize", theme.fontSize.toDouble()),
    )

    /**
     * The page's call to show a body, built once and off the main thread: a body with
     * inlined images can run to tens of megabytes, and building the call copies it.
     * Calls are told apart by identity, so a body is never compared on the main thread.
     */
    class Prepared(val script: String)

    fun prepare(content: Content): Prepared = Prepared(show(content))

    fun show(content: Content): String = call(
        "show",
        JSONObject()
            .put("body", content.body)
            .put("hasMath", content.hasMath)
            .put("hasCode", content.hasCode)
            .put("hasMermaid", content.hasMermaid),
    )

    /**
     * Opens the page at [place], in [PlaceKeeper.PARTS]ths of its height, and from then on posts
     * the place as the page scrolls. Run when the first body is drawn, whose maths and diagrams
     * give the page its height; later runs do nothing. A page the reader has scrolled by then
     * stays where it is. The page measures and scrolls itself, since the WebView learns of a new
     * height only some time after the page has it.
     */
    fun openAt(place: Int): String = """
        (function () {
          if (window.kernPlaceOpened) return;
          window.kernPlaceOpened = true;
          var height = function () { return document.documentElement.scrollHeight; };
          var post = function () {
            var place = Math.round(window.scrollY / height() * ${PlaceKeeper.PARTS});
            window.$HOST_NAME.post(JSON.stringify({ type: "place", place: place }));
          };
          window.addEventListener("scroll", post);
          if (window.scrollY > 0) post();
          else window.scrollTo(0, height() * $place / ${PlaceKeeper.PARTS});
        })();
    """.trimIndent()

    /** One event the page posted, or null for one Kern does not use or cannot read. */
    fun parseEvent(json: String): Event? = runCatching {
        val event = JSONObject(json)
        when (event.optString("type")) {
            "link" -> Event.Link(event.optString("href"))
            "place" -> Event.Place(event.getInt("place").coerceIn(0, PlaceKeeper.PARTS))
            "problems" -> Event.Problems(problems(event.optJSONArray("problems") ?: JSONArray()))
            "tap" -> Event.Tap
            "selection" -> Event.Selection(event.getBoolean("selected"))
            else -> null
        }
    }.getOrNull()

    private fun problems(list: JSONArray): List<KernkraftMarkdown.Problem> = (0 until list.length()).mapNotNull { i ->
        val entry = list.optJSONObject(i) ?: return@mapNotNull null
        val lines = entry.optJSONArray("lines")
        val first = lines?.optInt(0, 0) ?: 0
        val last = lines?.optInt(1, first) ?: first
        if (first < 1 || last < first) return@mapNotNull null
        KernkraftMarkdown.Problem(first..last, entry.optString("kind"), entry.optString("message"))
    }

    /** A call of the page's [method] with [argument], as a script for `evaluateJavascript`. */
    private fun call(method: String, argument: JSONObject): String =
        // JSONObject writes `/` as `\/`, so a `</script>` in a value stays text.
        "window.kernPreview.$method($argument);"

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
}
