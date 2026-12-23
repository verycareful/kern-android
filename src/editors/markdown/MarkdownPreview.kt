package dev.kern.editors.markdown

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.ContextThemeWrapper
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.widget.Toast
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.kern.shared.place.PlaceKeeper
import dev.kern.shared.theme.KernColorScheme
import dev.kern.shared.ui.ExternalLinks
import dev.kern.shared.ui.FastScrollBox
import dev.kern.shared.ui.FastScrollMath
import dev.kern.shared.ui.FastScrollTarget
import dev.kern.shared.ui.OpenLinkDialog
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.kern.R
import dev.kern.markdownbridge.KernkraftMarkdown
import androidx.compose.ui.res.stringResource

/**
 * Shows a Markdown render in kernkraft's preview page, in a WebView.
 *
 * The page is loaded once and each new [result] is handed to it, so a new body does
 * not reload KaTeX, highlight.js or Mermaid. While [hidden] the page stays loaded and
 * draws nothing, so the caller can keep it behind the editor. A build without the native library, or a render that failed, shows a note in place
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
 *
 * Android can end the process the page runs in, when memory is short or a document is
 * too much for it. The page is then loaded again where the reader was: at once, with a
 * short message, when it is on screen, and when it is next shown if it is hidden. A
 * document that ends the process twice before it is drawn gets a note in its place.
 *
 * The end edge carries a fast scroll bar in [hue]. [padding] is the room bars lying over
 * the page take at its top and bottom, which the page leaves clear. [onTap] hears a tap
 * nothing on the page took, and [onSelection] whether text is selected.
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
    hidden: Boolean = false,
    padding: PaddingValues = PaddingValues(0.dp),
    onTap: () -> Unit = {},
    onSelection: (Boolean) -> Unit = {},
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
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnSelection by rememberUpdatedState(onSelection)
    // CSS pixels of the page are dp, since the page is laid out at the width of the view.
    val roomTop = padding.calculateTopPadding().value.roundToInt()
    val roomBottom = padding.calculateBottomPadding().value.roundToInt()
    // A page that goes away, or is kept behind the editor, has nothing selected.
    DisposableEffect(hidden) {
        if (hidden) currentOnSelection(false)
        onDispose { currentOnSelection(false) }
    }
    val theme = remember(colors, textScale) { colors.toPreviewTheme(textScale) }
    val imageMissingLabel = stringResource(R.string.md_image_offline)
    val engineMissing = stringResource(R.string.md_preview_engine_missing)
    val failedFormat = stringResource(R.string.md_preview_failed)
    val reloadedText = stringResource(R.string.md_preview_reloaded)
    val content = remember(result, engineMissing, failedFormat) {
        MarkdownPage.content(result, engineMissing) { failedFormat.format(it) }
    }
    // How often the page's process ended while it was drawing this content.
    var lossesDrawing by remember(content) { mutableIntStateOf(0) }
    val shownContent = if (lossesDrawing < MAX_LOSSES_DRAWING) content else remember(content) {
        MarkdownPage.content(KernkraftMarkdown.Result.Failed(PROCESS_GONE, PROCESS_GONE), engineMissing) { failedFormat.format(it) }
    }
    // The call that shows it is built off the main thread; until it is ready the page
    // keeps what it shows.
    val latest by produceState<Pair<MarkdownPage.Content, MarkdownPage.Prepared>?>(null, shownContent) {
        value = withContext(Dispatchers.Default) { shownContent to MarkdownPage.prepare(shownContent) }
    }
    val prepared = latest?.takeIf { it.first === shownContent }?.second
    val currentHidden by rememberUpdatedState(hidden)
    val currentOnLossDrawing by rememberUpdatedState { lossesDrawing++ }
    // Changes each time the page's process ends, for a new WebView; [lost] until that is made.
    var loads by remember { mutableIntStateOf(0) }
    var lost by remember { mutableStateOf(false) }
    if (lost && !hidden) lost = false
    if (lost) return
    val background = colors.bg.toArgb()
    val scrollTarget = remember { WebViewScrollTarget() }
    FastScrollBox(scrollTarget, hue, modifier, barPadding = padding) {
        // The WebView draws its scroll indicator from its Context's theme, which is
        // the window theme and follows the system's night mode, not Kern's. It is
        // built on a theme matching Kern's, and rebuilt when that flips.
        key(colors.dark, loads) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    PreviewWebView(ContextThemeWrapper(context, indicatorTheme(colors.dark))).apply {
                        scrollTarget.view = this
                        setOnScrollChangeListener { _, _, scrollY, _, _ -> scrollTarget.scrollY = scrollY }
                        this.onFindResult = { current, total -> currentOnFindResult(current, total) }
                        onEvent = { event ->
                            when (event) {
                                is MarkdownPage.Event.Link ->
                                    if (ExternalLinks.isOpenable(event.href)) pendingLink = event.href
                                // Behind the editor the page moves only as its size changes.
                                is MarkdownPage.Event.Place -> if (!currentHidden) currentOnPlace(event.place)
                                is MarkdownPage.Event.Problems -> {
                                    openAt(currentPlace)
                                    refind()
                                    currentOnPageProblems(event.problems)
                                }
                                // Behind the editor the page is touched by nobody.
                                is MarkdownPage.Event.Tap -> if (!currentHidden) currentOnTap()
                                is MarkdownPage.Event.Selection -> if (!currentHidden) currentOnSelection(event.selected)
                            }
                        }
                        onProcessGone = { drawing ->
                            if (drawing) currentOnLossDrawing()
                            loads++
                            lost = currentHidden
                            if (!currentHidden) Toast.makeText(context, reloadedText, Toast.LENGTH_SHORT).show()
                        }
                        // Every build copies the bundle in (its licence texts are read
                        // for the notices); an empty page is all a build without it gets.
                        load(runCatching { context.assets.open(MarkdownPage.TEMPLATE_ASSET).bufferedReader().use { it.readText() } }.getOrDefault(""))
                    }
                },
                update = { view ->
                    view.setBackgroundColor(background)
                    view.present(prepared, theme, imageMissingLabel, roomTop to roomBottom)
                    view.find(if (hidden) "" else findQuery, findCurrent)
                    view.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
                },
                onRelease = {
                    if (scrollTarget.view === it) scrollTarget.view = null
                    it.destroy()
                },
            )
        }
    }
}

/** How often a document may end the page's process while it is drawn before Kern stops trying. */
private const val MAX_LOSSES_DRAWING = 2

/** Names the failure of a document that ended the page's process that often. */
private const val PROCESS_GONE = "RenderProcessGone"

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

    /** Called when the page's process has ended; `drawing` when it had not finished a body it was given. */
    var onProcessGone: (drawing: Boolean) -> Unit = {}

    private var ready = false
    private var drawing = false
    private var shown: MarkdownPage.Prepared? = null
    private var shownTheme: MarkdownPage.Theme? = null
    private var shownLabel: String? = null
    private var shownRoom: Pair<Int, Int>? = null
    private var wanted: Wanted? = null

    /** What the page was last asked to show. */
    private class Wanted(
        val prepared: MarkdownPage.Prepared?,
        val theme: MarkdownPage.Theme,
        val imageMissingLabel: String,
        val room: Pair<Int, Int>,
    )

    init {
        // The page's own script posts its events here; no script the Markdown
        // carries can run, by the page's content policy.
        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun post(json: String) {
                    val event = MarkdownPage.parseEvent(json) ?: return
                    this@PreviewWebView.post {
                        if (event is MarkdownPage.Event.Problems) drawing = false
                        onEvent(event)
                    }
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
        evaluateJavascript(MarkdownPage.WATCH_TOUCHES, null)
        wanted?.let { present(it.prepared, it.theme, it.imageMissingLabel, it.room) }
    }

    /** Called when the page's process has ended: this view shows nothing more and is to be replaced. */
    fun onGone() {
        ready = false
        onProcessGone(drawing)
    }

    /**
     * Shows [prepared] (none yet: the page keeps its body) in [theme], sending the page
     * only what changed since the last call. [room] is the room left clear at the top and
     * bottom of the page.
     */
    fun present(prepared: MarkdownPage.Prepared?, theme: MarkdownPage.Theme, imageMissingLabel: String, room: Pair<Int, Int>) {
        wanted = Wanted(prepared, theme, imageMissingLabel, room)
        if (!ready) return
        if (room != shownRoom) {
            shownRoom = room
            evaluateJavascript(MarkdownPage.setInsets(room.first, room.second), null)
        }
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
            drawing = true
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

    // Without an answer here Android ends Kern along with the page's process.
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        (view as? PreviewWebView)?.onGone()
        return true
    }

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
