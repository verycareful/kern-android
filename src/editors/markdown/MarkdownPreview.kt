package dev.kern.editors.markdown

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.ContextThemeWrapper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.theme.KernColorScheme
import dev.kern.shared.ui.ExternalLinks
import dev.kern.shared.ui.FastScrollBox
import dev.kern.shared.ui.FastScrollMath
import dev.kern.shared.ui.FastScrollTarget
import dev.kern.shared.ui.OpenLinkDialog
import java.io.ByteArrayInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.kern.R
import dev.kern.markdownbridge.KernkraftMarkdown
import androidx.compose.ui.res.stringResource

/**
 * Shows a Markdown render in kernkraft's preview page, in a WebView.
 *
 * The page is loaded once and each new [result] is handed to it, so typing and
 * switching back to the preview does not reload KaTeX, highlight.js or Mermaid. A
 * build without the native library, or a render that failed, shows a note in place
 * of the document. The WebView may run JavaScript (the bundled scripts), but it has
 * no file or content access, so it can load only the page Kern hands it and the
 * bundled assets. Requests for anything outside the asset folder get an empty
 * answer here, before reaching the network. The page never follows a link: a tapped
 * web, mail or phone link asks first, showing the whole address, then opens it in
 * the app the system picks; a link to a heading is scrolled to by the page.
 * [onPageProblems] gets the maths and diagrams that failed in each body shown.
 * [place] is how far down its height the page opens, in [PlaceKeeper.PARTS]ths, and [onPlace]
 * hears where the reader goes from there.
 * [textScale] is the size of its text against the page's normal size.
 * [onScroll] is called as the page scrolls, and the end edge carries a fast scroll
 * bar in [hue].
 *
 * Find uses the WebView's own search, which is literal and ignores case: [findQuery]
 * is searched (empty clears it), [findCurrent] is the match to show, and
 * [onFindResult] receives the current match and the total as the WebView counts them.
 */
@Composable
fun MarkdownPreview(
    result: KernkraftMarkdown.Result,
    colors: KernColorScheme,
    hue: Color,
    modifier: Modifier = Modifier,
    textScale: Float = 1f,
    onScroll: () -> Unit = {},
    findQuery: String = "",
    findCurrent: Int = 0,
    onFindResult: (current: Int, total: Int) -> Unit = { _, _ -> },
    onPageProblems: (List<KernkraftMarkdown.Problem>) -> Unit = {},
    place: Int = 0,
    onPlace: (Int) -> Unit = {},
) {
    val currentPlace by rememberUpdatedState(place)
    val currentOnPlace by rememberUpdatedState(onPlace)
    val currentOnFindResult by rememberUpdatedState(onFindResult)
    val currentOnPageProblems by rememberUpdatedState(onPageProblems)
    var pendingLink by remember { mutableStateOf<String?>(null) }
    pendingLink?.let { OpenLinkDialog(it, onDismiss = { pendingLink = null }) }
    val currentOnScroll by rememberUpdatedState(onScroll)
    val theme = remember(colors, textScale) { colors.toPreviewTheme(textScale) }
    val imageMissingLabel = stringResource(R.string.md_image_offline)
    val engineMissing = stringResource(R.string.md_preview_engine_missing)
    val failedFormat = stringResource(R.string.md_preview_failed)
    val content = remember(result, engineMissing, failedFormat) {
        MarkdownPage.content(result, engineMissing) { failedFormat.format(it) }
    }
    // The call that shows it is built off the main thread; until it is ready the page
    // keeps what it shows.
    val prepared by produceState<MarkdownPage.Prepared?>(null, content) {
        value = withContext(Dispatchers.Default) { MarkdownPage.prepare(content) }
    }
    val background = colors.bg.toArgb()
    val scrollTarget = remember { WebViewScrollTarget() }
    FastScrollBox(scrollTarget, hue, modifier) {
        // The WebView draws its scroll indicator from its Context's theme, which is
        // the window theme and follows the system's night mode, not Kern's. It is
        // built on a theme matching Kern's, and rebuilt when that flips.
        key(colors.dark) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    PreviewWebView(ContextThemeWrapper(context, indicatorTheme(colors.dark))).apply {
                        scrollTarget.view = this
                        setOnScrollChangeListener { _, _, scrollY, _, _ ->
                            scrollTarget.scrollY = scrollY
                            currentOnScroll()
                        }
                        this.onFindResult = { current, total -> currentOnFindResult(current, total) }
                        onEvent = { event ->
                            when (event) {
                                is MarkdownPage.Event.Link ->
                                    if (ExternalLinks.isOpenable(event.href)) pendingLink = event.href
                                is MarkdownPage.Event.Place -> currentOnPlace(event.place)
                                is MarkdownPage.Event.Problems -> {
                                    openAt(currentPlace)
                                    refind()
                                    currentOnPageProblems(event.problems)
                                }
                            }
                        }
                        // Every build copies the bundle in (its licence texts are read
                        // for the notices); an empty page is all a build without it gets.
                        load(runCatching { context.assets.open(MarkdownPage.TEMPLATE_ASSET).bufferedReader().use { it.readText() } }.getOrDefault(""))
                    }
                },
                update = { view ->
                    view.setBackgroundColor(background)
                    view.present(prepared, theme, imageMissingLabel)
                    view.find(findQuery, findCurrent)
                },
                onRelease = {
                    if (scrollTarget.view === it) scrollTarget.view = null
                    it.destroy()
                },
            )
        }
    }
}

/** A platform theme whose scroll indicator stands out on Kern's light or dark page. */
private fun indicatorTheme(dark: Boolean): Int =
    if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar

/** A WebView that reports its vertical scroll range, which [WebView] keeps protected. */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
private class PreviewWebView(context: Context) : WebView(context) {
    init {
        setBackgroundColor(AndroidColor.TRANSPARENT)
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.domStorageEnabled = false
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        webViewClient = PreviewClient()
    }

    /** Called on the main thread with each event of the page. */
    var onEvent: (MarkdownPage.Event) -> Unit = {}

    private var ready = false
    private var shown: MarkdownPage.Prepared? = null
    private var shownTheme: MarkdownPage.Theme? = null
    private var shownLabel: String? = null
    private var wanted: Triple<MarkdownPage.Prepared?, MarkdownPage.Theme, String>? = null

    init {
        // The page's own script posts its events here; no script the Markdown
        // carries can run, by the page's content policy.
        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun post(json: String) {
                    val event = MarkdownPage.parseEvent(json) ?: return
                    this@PreviewWebView.post { onEvent(event) }
                }
            },
            MarkdownPage.HOST_NAME,
        )
    }

    fun load(template: String) {
        loadDataWithBaseURL(MarkdownPage.BASE_URL, MarkdownPage.document(template), "text/html", "utf-8", null)
    }

    /** Called when the page has loaded: it listens, and shows what was asked for meanwhile. */
    fun onPageReady() {
        ready = true
        evaluateJavascript(MarkdownPage.LISTEN, null)
        wanted?.let { (prepared, theme, label) -> present(prepared, theme, label) }
    }

    /**
     * Shows [prepared] (none yet: the page keeps its body) in [theme], sending the page
     * only what changed since the last call.
     */
    fun present(prepared: MarkdownPage.Prepared?, theme: MarkdownPage.Theme, imageMissingLabel: String) {
        wanted = Triple(prepared, theme, imageMissingLabel)
        if (!ready) return
        if (imageMissingLabel != shownLabel) {
            shownLabel = imageMissingLabel
            evaluateJavascript(MarkdownPage.setStrings(imageMissingLabel), null)
        }
        if (theme != shownTheme) {
            shownTheme = theme
            evaluateJavascript(MarkdownPage.setTheme(theme), null)
        }
        if (prepared != null && prepared !== shown) {
            shown = prepared
            evaluateJavascript(prepared.script, null)
        }
    }

    /** Opens the first body at [place]; see [MarkdownPage.openAt]. */
    fun openAt(place: Int) = evaluateJavascript(MarkdownPage.openAt(place), null)

    /** Pixels the page can scroll: its full height less the part on screen. */
    val maxScrollY: Int get() = (computeVerticalScrollRange() - computeVerticalScrollExtent()).coerceAtLeast(0)

    val viewportHeight: Int get() = computeVerticalScrollExtent()

    var onFindResult: (current: Int, total: Int) -> Unit = { _, _ -> }
    private var query = ""
    private var active = 0
    private var total = 0

    init {
        setFindListener { activeOrdinal, matches, _ ->
            active = activeOrdinal
            total = matches
            onFindResult(activeOrdinal, matches)
        }
    }

    /**
     * Searches for [newQuery] and steps to match [current]. The WebView keeps its own
     * current match, so stepping walks it one match at a time in the shorter direction.
     */
    fun find(newQuery: String, current: Int) {
        if (newQuery != query) {
            query = newQuery
            active = 0
            total = 0
            if (newQuery.isEmpty()) {
                clearMatches()
                onFindResult(0, 0)
            } else {
                findAllAsync(newQuery)
            }
            return
        }
        if (total == 0 || current == active) return
        val forwardSteps = Math.floorMod(current - active, total)
        if (forwardSteps <= total - forwardSteps) repeat(forwardSteps) { findNext(true) }
        else repeat(total - forwardSteps) { findNext(false) }
        active = current
    }

    /** A new body has lost the matches; search it again once it is shown. */
    fun refind() {
        if (query.isNotEmpty()) findAllAsync(query)
    }
}

/**
 * The preview page as a [FastScrollTarget]. The page's height is read from the
 * WebView when needed, since it grows as diagrams and maths finish drawing;
 * [scrollY] is mirrored into state so the thumb follows the page.
 */
private class WebViewScrollTarget : FastScrollTarget {
    var view: PreviewWebView? = null
    var scrollY by mutableIntStateOf(0)

    private val metrics: FastScrollMath.PixelMetrics
        get() {
            val v = view ?: return FastScrollMath.PixelMetrics(0, 0, 0)
            return FastScrollMath.PixelMetrics(scrollY, v.maxScrollY, v.viewportHeight)
        }

    override val fraction get() = metrics.fraction
    override val visibleFraction get() = metrics.visibleFraction
    override val canScroll get() = metrics.canScroll

    override fun scrollToFraction(fraction: Float) {
        val v = view ?: return
        v.scrollTo(v.scrollX, metrics.offsetFor(fraction))
    }

    /** The WebView's own vertical indicator is hidden while the fast scroll bar shows. */
    override fun onBarShown(shown: Boolean) {
        view?.isVerticalScrollBarEnabled = !shown
    }
}

private class PreviewClient : WebViewClient() {

    // The page follows no link itself; whatever navigation is left stays put.
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

    override fun onPageFinished(view: WebView, url: String?) {
        (view as? PreviewWebView)?.onPageReady()
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (url.scheme == "file" && url.path.orEmpty().startsWith(ASSET_PATH)) return null
        if (url.scheme == "data") return null
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    companion object {
        private const val ASSET_PATH = "/android_asset/preview/"
    }
}

private fun KernColorScheme.toPreviewTheme(textScale: Float) = MarkdownPage.Theme(
    dark = dark,
    background = bg.css(),
    text = text.css(),
    muted = textMid.css(),
    border = border.css(),
    surface = sunken.css(),
    accent = accent.css(),
    fontSize = MarkdownPage.FONT_SIZE * textScale,
)

private fun Color.css(): String = "#%06X".format(toArgb() and 0xFFFFFF)
