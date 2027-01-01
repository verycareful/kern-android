// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.nio.ByteBuffer
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A [SlidesDeck] held by the native engine under [handle]. */
class KernkraftDeck private constructor(private val handle: Long, override val opened: DeckOpened) : SlidesDeck {

    override fun slide(slide: Int): SlideLayers =
        SlidesWire.layers(call(KernkraftSlides::nativeSlide, request().putId("slide", slide)))

    override fun render(slide: Int, layer: Long, revision: Long, scale: Double, area: Box?, job: Long, buffer: ByteBuffer): Picture {
        val request = request()
            .putId("slide", slide)
            .put("layer", layer)
            .put("revision", revision)
            .put("scale", scale)
            .put("job", job)
        area?.let { request.put("area", JSONArray(listOf(it.x, it.y, it.width, it.height).map(Float::toDouble))) }
        return SlidesWire.picture(SlidesWire.answer(KernkraftSlides.nativeRender(request.toString(), buffer)))
    }

    override fun show(op: ShowOp): ShowStanding =
        ShowWire.standing(call(KernkraftSlides::nativeShow, request().put("op", ShowWire.op(op))))

    override fun frame(slide: Int, step: Int?, ms: Double?, fired: List<FiredAt>): ShowFrame {
        val request = request().putId("slide", slide).put("fired", ShowWire.fired(fired))
        step?.let { request.put("step", it) }
        ms?.let { request.put("ms", it) }
        return ShowWire.frame(call(KernkraftSlides::nativeFrame, request))
    }

    override fun renderPiece(
        slide: Int,
        layer: LayerInfo,
        part: String?,
        scale: Double,
        area: Box,
        job: Long,
        buffer: ByteBuffer,
        emphasis: String?,
    ): Picture {
        val request = request()
            .putId("slide", slide)
            .put("layer", layer.id)
            .put("revision", layer.revision)
            .put("scale", scale)
            .put("job", job)
            .put("area", JSONArray(listOf(area.x, area.y, area.width, area.height).map(Float::toDouble)))
        part?.let { request.put("part", JSONObject(it)) }
        emphasis?.let { request.put("emphasis", JSONObject(it)) }
        return SlidesWire.picture(SlidesWire.answer(KernkraftSlides.nativeRender(request.toString(), buffer)))
    }

    override fun clips(slide: Int): List<ShowClip> =
        ShowWire.clips(call(KernkraftSlides::nativeMedia, request().putId("slide", slide)))

    override fun effects(slide: Int): List<SlideEffect> =
        TimingWire.effects(call(KernkraftSlides::nativeAnimations, request().putId("slide", slide)))

    override fun transition(slide: Int): SlideTransition =
        TimingWire.transition(call(KernkraftSlides::nativeTransition, request().putId("slide", slide)))

    override fun transitionFrame(slide: Int, ms: Double): TransitionFrame =
        TimingWire.frame(call(KernkraftSlides::nativeTransition, request().putId("slide", slide).put("ms", ms)))

    override fun still(slide: Int, step: Int?, width: Int, job: Long, buffer: ByteBuffer): Picture {
        val request = request().putId("slide", slide).put("width", width).put("job", job)
        step?.let { request.put("step", it) }
        return SlidesWire.picture(SlidesWire.answer(KernkraftSlides.nativeStill(request.toString(), buffer)))
    }

    override fun morphPicture(from: Int, to: Int, ms: Double, width: Int, job: Long, buffer: ByteBuffer): Picture {
        val request = request().putId("from", from).putId("to", to).put("ms", ms).put("width", width).put("job", job)
        return SlidesWire.picture(SlidesWire.answer(KernkraftSlides.nativeMorphPicture(request.toString(), buffer)))
    }

    override fun mediaBytes(slide: Int, shape: Int, from: Long, length: Int, into: ByteBuffer): Int {
        val request = request().putId("slide", slide).put("shape", shape).put("from", from).put("length", length)
        return SlidesWire.answer(KernkraftSlides.nativeMediaBytes(request.toString(), into)).getInt("length")
    }

    override fun customShows(slide: Int): List<CustomShow> =
        ShowWire.customShows(call(KernkraftSlides::nativeAnimations, request().putId("slide", slide)))

    override fun thumbnail(slide: Int, width: Int, job: Long, buffer: ByteBuffer): Picture {
        val request = request().putId("slide", slide).put("width", width).put("job", job)
        return SlidesWire.picture(SlidesWire.answer(KernkraftSlides.nativeThumbnail(request.toString(), buffer)))
    }

    override fun cancel(job: Long) {
        call(KernkraftSlides::nativeCancelJob, JSONObject().put("job", job))
    }

    override fun tryGpuAgain(): Backend =
        SlidesWire.backend(call(KernkraftSlides::nativeTryGpuAgain, JSONObject()).getJSONObject("backend"))

    override fun paragraphs(target: Target): List<String> {
        val answer = call(KernkraftSlides::nativeParagraphs, request().put("target", SlidesWire.target(target)))
        val all = answer.getJSONArray("paragraphs")
        return List(all.length()) { all.getString(it) }
    }

    override fun hit(target: Target, x: Float, y: Float): Hit {
        val request = request().put("target", SlidesWire.target(target)).put("x", x.toDouble()).put("y", y.toDouble())
        val answer = call(KernkraftSlides::nativeHit, request)
        return Hit(target, SlidesWire.position(answer.getJSONObject("at")), answer.getBoolean("upstream"))
    }

    override fun hitLayer(slide: Int, layer: Long, x: Float, y: Float): Hit {
        val request = request().putId("slide", slide).put("layer", layer).put("x", x.toDouble()).put("y", y.toDouble())
        val answer = call(KernkraftSlides::nativeHitLayer, request)
        return Hit(
            SlidesWire.target(answer.getJSONObject("target")),
            SlidesWire.position(answer.getJSONObject("at")),
            answer.getBoolean("upstream"),
        )
    }

    override fun caret(target: Target, at: Position, upstream: Boolean): Caret {
        val request = request()
            .put("target", SlidesWire.target(target))
            .put("at", SlidesWire.position(at))
            .put("upstream", upstream)
        return SlidesWire.caret(call(KernkraftSlides::nativeCaret, request))
    }

    override fun selection(target: Target, from: Position, to: Position): List<Quad> =
        SlidesWire.quads(call(KernkraftSlides::nativeSelection, request().put("range", SlidesWire.range(target, from, to))))

    override fun spelling(slide: Int, language: String): List<SlideWord> {
        val request = request().putId("slide", slide).put("language", language)
        val marks = call(KernkraftSlides::nativeSpelling, request).getJSONArray("marks")
        return List(marks.length()) {
            val mark = marks.getJSONObject(it)
            SlideWord(
                SlidesWire.target(mark.getJSONObject("target")),
                SlidesWire.position(mark.getJSONObject("from")),
                SlidesWire.position(mark.getJSONObject("to")),
                mark.getString("word"),
            )
        }
    }

    override fun move(target: Target, at: Position, upstream: Boolean, movement: Movement): Pair<Position, Boolean> {
        val request = request()
            .put("target", SlidesWire.target(target))
            .put("at", SlidesWire.position(at))
            .put("upstream", upstream)
            .put("movement", SlidesWire.movement(movement))
        val answer = call(KernkraftSlides::nativeMoveCaret, request)
        return SlidesWire.position(answer.getJSONObject("at")) to answer.getBoolean("upstream")
    }

    override fun style(target: Target, from: Position, to: Position): TextStyle =
        SlidesWire.style(call(KernkraftSlides::nativeSelectionStyle, request().put("range", SlidesWire.range(target, from, to))))

    override fun compose(target: Target, from: Position, to: Position, text: String): Composed {
        val request = request().put("range", SlidesWire.range(target, from, to)).put("text", text)
        return SlidesWire.composed(call(KernkraftSlides::nativeCompose, request))
    }

    override fun commit() {
        call(KernkraftSlides::nativeCommit, request())
    }

    override fun insertText(target: Target, from: Position, to: Position, text: String): Changes =
        edit(JSONObject().put("type", "insertText").put("range", SlidesWire.range(target, from, to)).put("text", text))

    override fun deleteText(target: Target, from: Position, to: Position): Changes =
        edit(JSONObject().put("type", "deleteText").put("range", SlidesWire.range(target, from, to)))

    override fun setRunStyle(target: Target, from: Position, to: Position, change: RunChange): Changes = edit(
        JSONObject()
            .put("type", "setRunStyle")
            .put("range", SlidesWire.range(target, from, to))
            .put("style", SlidesWire.runChange(change)),
    )

    override fun setAlignment(target: Target, from: Position, to: Position, align: Align): Changes = edit(
        JSONObject()
            .put("type", "setParagraphStyle")
            .put("range", SlidesWire.range(target, from, to))
            .put("change", JSONObject().put("align", align.wire)),
    )

    private fun edit(edit: JSONObject): Changes =
        SlidesWire.changes(call(KernkraftSlides::nativeEdit, request().put("edits", JSONArray().put(edit))))

    override fun undo(): Changes = SlidesWire.changes(call(KernkraftSlides::nativeUndo, request()))

    override fun redo(): Changes = SlidesWire.changes(call(KernkraftSlides::nativeRedo, request()))

    override fun save(path: String?, copy: Boolean, replace: Boolean, accepted: List<String>): SaveOutcome {
        val request = request().put("copy", copy).put("replace", replace).put("accepted", JSONArray(accepted))
        path?.let { request.put("path", it) }
        return SlidesWire.saved(call(KernkraftSlides::nativeSave, request))
    }

    override fun exportPdf(path: String, options: PdfOptions, job: Long) {
        val request = request().put("path", path).put("replace", true).put("layout", options.layout.wire)
            .put("hidden", options.hidden).put("frames", options.frames).put("grey", options.grey)
            .put("paper", options.paper.wire).put("job", job)
        if (options.layout == PrintLayout.HANDOUTS) request.put("perPage", options.perPage)
        options.slides?.let { ids -> request.put("slides", JSONArray(ids.map { it.toUInt().toLong() })) }
        call(KernkraftSlides::nativeExportPdf, request)
    }

    override fun exportPicture(slide: Int, path: String, width: Int, job: Long) {
        val request = request().putId("slide", slide).put("path", path).put("replace", true).put("width", width).put("job", job)
        call(KernkraftSlides::nativeExportPicture, request)
    }

    override fun macros(): DeckMacros = MacroWire.macros(call(KernkraftSlides::nativeMacros, request()))

    override fun runMacro(name: String, shape: MacroShape?, slide: Int?, screen: MacroScreen): MacroRun {
        val request = request().put("name", name)
        shape?.let { request.put("shape", JSONObject().putId("slide", it.slide).put("shape", it.shape)) }
        slide?.let { request.putId("slide", it) }
        val answer = KernkraftSlides.nativeRunMacro(request.toString(), MacroExchange(screen))
        return MacroWire.run(SlidesWire.answer(answer))
    }

    override fun stopMacro() {
        call(KernkraftSlides::nativeStopMacro, request())
    }

    override fun setPassword(password: String?): Protection {
        val request = request().put("password", password ?: JSONObject.NULL)
        return SlidesWire.protection(call(KernkraftSlides::nativeSetPassword, request))
    }

    override fun objects(slide: Int): List<ObjectEntry> =
        SlidesWire.objects(call(KernkraftSlides::nativeObjects, request().putId("slide", slide)))

    override fun details(slide: Int, shape: Int): ObjectDetails =
        SlidesWire.details(call(KernkraftSlides::nativeObjectDetails, request().putId("slide", slide).put("shape", shape)))

    override fun insertMedia(slide: Int, path: String, poster: String?, at: Box): Changes {
        val request = request().putId("slide", slide).put("path", path)
            .put("at", JSONArray(listOf(at.x, at.y, at.width, at.height).map { it.toDouble() }))
        poster?.let { request.put("poster", it) }
        return SlidesWire.changes(call(KernkraftSlides::nativeInsertMedia, request))
    }

    override fun setPoster(slide: Int, shape: Int, path: String): Changes = SlidesWire.changes(
        call(KernkraftSlides::nativeSetPoster, request().putId("slide", slide).put("shape", shape).put("path", path)),
    )

    override fun embeddedName(slide: Int, shape: Int): String =
        call(KernkraftSlides::nativeEmbeddedFile, request().putId("slide", slide).put("shape", shape)).getString("name")

    override fun saveEmbedded(slide: Int, shape: Int, path: String) {
        val request = request().putId("slide", slide).put("shape", shape).put("path", path).put("replace", true)
        call(KernkraftSlides::nativeSaveEmbedded, request)
    }

    override fun pictureFill(slide: Int, shapes: List<Int>, path: String, tile: Boolean): Changes {
        val request = request().putId("slide", slide).put("shapes", JSONArray(shapes)).put("path", path).put("tile", tile)
        return SlidesWire.changes(call(KernkraftSlides::nativePictureFill, request))
    }

    override fun pictureBullet(target: Target, from: Position, to: Position, path: String): Changes {
        val request = request().put("range", SlidesWire.range(target, from, to)).put("path", path)
        return SlidesWire.changes(call(KernkraftSlides::nativePictureBullet, request))
    }

    override fun edit(edits: List<SlideEdit>, name: String?): Changes {
        val request = request().put("edits", JSONArray(edits.map(SlidesWire::edit)))
        name?.let { request.put("name", it) }
        return SlidesWire.changes(call(KernkraftSlides::nativeEdit, request))
    }

    override fun copyObjects(slide: Int, shapes: List<Int>) {
        call(KernkraftSlides::nativeCopy, request().putId("slide", slide).put("shapes", JSONArray(shapes)))
    }

    override fun copySlides(slides: List<Int>) {
        call(KernkraftSlides::nativeCopy, request().put("slides", JSONArray(slides)))
    }

    override fun copyStyle(target: Target, from: Position, to: Position) {
        call(KernkraftSlides::nativeCopyStyle, request().put("range", SlidesWire.range(target, from, to)))
    }

    override fun guides(slide: Int, moving: List<Int>): List<Guide> =
        SlidesWire.guides(call(KernkraftSlides::nativeGuides, request().putId("slide", slide).put("moving", JSONArray(moving))))

    override fun insertPicture(slide: Int, path: String, at: Box): Changes {
        val request = request().putId("slide", slide).put("path", path).put("at", SlidesWire.box(at))
        return SlidesWire.changes(call(KernkraftSlides::nativeInsertPicture, request))
    }

    override fun insertModel(slide: Int, path: String, at: Box): Changes {
        val request = request().putId("slide", slide).put("path", path).put("at", SlidesWire.box(at))
        return SlidesWire.changes(call(KernkraftSlides::nativeInsertModel, request))
    }

    override fun modelInfo(slide: Int, shape: Int): ModelInfo =
        SlidesWire.modelInfo(call(KernkraftSlides::nativeModelInfo, request().putId("slide", slide).put("shape", shape)))

    override fun modelPicture(slide: Int, shape: Int, look: ModelLook, job: Long, buffer: ByteBuffer): ModelShot {
        val request = SlidesWire.modelLook(request().putId("slide", slide).put("shape", shape).put("job", job), look)
        return SlidesWire.modelShot(SlidesWire.answer(KernkraftSlides.nativeModelPicture(request.toString(), buffer)))
    }

    override fun addCaption(slide: Int, shape: Int, path: String, label: String): Changes {
        val request = request().putId("slide", slide).put("shape", shape).put("path", path).put("label", label)
        return SlidesWire.changes(call(KernkraftSlides::nativeAddCaption, request))
    }

    override fun caption(slide: Int, shape: Int, index: Int, into: ByteBuffer): Int {
        val request = request().putId("slide", slide).put("shape", shape).put("index", index)
        return SlidesWire.answer(KernkraftSlides.nativeCaption(request.toString(), into)).getInt("length")
    }

    override fun comments(slide: Int): CommentThreads =
        SlidesWire.comments(call(KernkraftSlides::nativeComments, request().putId("slide", slide)))

    override fun diagramGallery(): DiagramGallery = SlidesWire.gallery(call(KernkraftSlides::nativeDiagramGallery, JSONObject()))

    override fun diagram(slide: Int, shape: Int): DiagramData =
        SlidesWire.diagram(call(KernkraftSlides::nativeDiagram, request().putId("slide", slide).put("shape", shape)))

    override fun chartData(slide: Int, shape: Int): ChartData =
        SlidesWire.chartData(call(KernkraftSlides::nativeChartData, request().putId("slide", slide).put("shape", shape)))

    override fun equations(target: Target): List<Equation> =
        SlidesWire.equations(call(KernkraftSlides::nativeParagraphs, request().put("target", SlidesWire.target(target))))

    override fun design(): List<MasterPage> = SlidesWire.design(call(KernkraftSlides::nativeDesign, request()))

    override fun deckThemes(): List<DeckTheme> = themes()

    override fun headerFooter(slide: Int): HeaderFooterState =
        SlidesWire.headerFooterState(call(KernkraftSlides::nativeHeaderFooter, request().putId("slide", slide)))

    override fun layouts(): List<Layout> = SlidesWire.layouts(call(KernkraftSlides::nativeLayouts, request()))

    override fun close() {
        call(KernkraftSlides::nativeClose, request())
    }

    private fun request() = JSONObject().put("handle", handle)

    companion object {
        /**
         * Makes the engine, once for the process: its painter keeps a crash flag in [stateDir], and the decks and the
         * painter hold at most [deckBytes] and [painterBytes] of pictures. A later call leaves the engine as it is.
         */
        fun init(stateDir: String, deckBytes: Long, painterBytes: Long) {
            val memory = JSONObject().put("deck", deckBytes).put("painter", painterBytes)
            call(KernkraftSlides::nativeInit, JSONObject().put("stateDir", stateDir).put("memory", memory))
        }

        /** Hands the engine the font files it may set text with. */
        fun setSystemFonts(paths: List<String>) {
            call(KernkraftSlides::nativeSetSystemFonts, JSONObject().put("paths", JSONArray(paths)))
        }

        /** The themes a new deck can have. */
        fun themes(): List<DeckTheme> = SlidesWire.themes(call(KernkraftSlides::nativeThemes, JSONObject()))

        /** Writes a new deck of one title slide in [theme], [width] by [height] points, to [path]. */
        fun newDeck(theme: String, width: Float, height: Float, path: String) {
            val request = JSONObject().put("theme", theme).put("width", width.toDouble()).put("height", height.toDouble())
            call(KernkraftSlides::nativeNewDeck, request.put("path", path))
        }

        /**
         * Opens the deck in the file at [path]. Chart dates that follow the system are shown in [dateFormat], the
         * system's short date pattern.
         */
        fun open(path: String, dateFormat: String? = null, password: String? = null): KernkraftDeck {
            val request = JSONObject().put("path", path)
            dateFormat?.let { request.put("dateFormat", it) }
            password?.let { request.put("password", it) }
            val answer = call(KernkraftSlides::nativeOpen, request)
            return KernkraftDeck(answer.getLong("handle"), SlidesWire.opened(answer))
        }

        private fun call(native: (String) -> String, request: JSONObject): JSONObject =
            SlidesWire.answer(native(request.toString()))
    }
}

/**
 * Writes the id of a slide, master or layout. The engine counts them without a sign and gives masters and layouts ids
 * from 2^31 up, which an Int holds as negative numbers.
 */
private fun JSONObject.putId(key: String, id: Int): JSONObject = put(key, id.toUInt().toLong())

/** The requests and answers of the slides engine as JSON. */
internal object SlidesWire {
    private const val SYSTEM_COLOUR = 0x80000000L
    private val SYSTEM_COLOURS = mapOf(
        5 to 0xFFFFFF, 6 to 0x646464, 8 to 0x000000, 13 to 0x0078D7, 14 to 0xFFFFFF,
        15 to 0xF0F0F0, 16 to 0xA0A0A0, 17 to 0x6D6D6D, 18 to 0x000000, 20 to 0xFFFFFF,
    )

    /** The answer's fields, or a [SlidesException] when it says `ok:false` or is not JSON. */
    fun answer(json: String): JSONObject {
        val answer = try {
            JSONObject(json)
        } catch (e: JSONException) {
            throw SlidesException(EngineNames.UNREADABLE, e.message.orEmpty())
        }
        if (!answer.optBoolean("ok", false)) {
            val kind = answer.optString("kind")
            throw SlidesException(kind, answer.optString("message").ifEmpty { kind })
        }
        return answer
    }

    fun opened(answer: JSONObject) = DeckOpened(
        slides = slides(answer.getJSONArray("slides")),
        width = answer.getDouble("width").toFloat(),
        height = answer.getDouble("height").toFloat(),
        readOnly = answer.getBoolean("readOnly"),
        replacedFonts = replacedFonts(answer),
        problems = problems(answer),
        backend = backend(answer.getJSONObject("backend")),
        protected = answer.getBoolean("protected"),
        converted = answer.getBoolean("converted"),
        notCarried = found(answer.getJSONArray("notCarried")),
        sections = sections(answer),
    )

    private fun sections(answer: JSONObject) = answer.optJSONArray("sections")?.objects().orEmpty().map { section ->
        val ids = section.getJSONArray("slides")
        SectionRef(section.getString("name"), List(ids.length()) { ids.getInt(it) })
    }

    private fun slides(array: JSONArray) = array.objects().map {
        SlideRef(it.getInt("id"), it.getString("name"), it.getBoolean("hidden"))
    }

    private fun replacedFonts(answer: JSONObject) = answer.getJSONArray("replacedFonts").objects().map {
        ReplacedFont(it.getString("family"), it.getString("by"))
    }

    private fun problems(answer: JSONObject) = found(answer.getJSONArray("problems"))

    private fun found(array: JSONArray) = array.objects().map {
        Problem(if (it.isNull("slide")) null else it.getInt("slide"), it.getString("what"))
    }

    fun backend(value: JSONObject): Backend = Backend(
        gpu = value.getBoolean("gpu"),
        api = value.stringOrNull("api"),
        chip = value.stringOrNull("chip"),
        reason = value.stringOrNull("reason"),
        detail = value.stringOrNull("detail"),
    )

    fun layers(answer: JSONObject) = SlideLayers(
        background = answer.optJSONObject("background")?.let(::layer),
        layers = answer.getJSONArray("layers").objects().map(::layer),
        replacedFonts = replacedFonts(answer),
        problems = problems(answer),
        notes = answer.optString("notes"),
        controls = answer.optJSONArray("controls")?.objects().orEmpty().mapNotNull(::control),
    )

    /** Null for a control with no place on the slide, which nothing can be done with. */
    private fun control(value: JSONObject): SlideControl? {
        val bounds = value.optJSONObject("bounds") ?: return null
        val font = value.getJSONObject("font")
        return SlideControl(
            shape = value.getInt("shape"),
            name = value.getString("name"),
            kind = named(ControlKind.entries, value.getString("kind")) { it.wire },
            caption = value.getString("caption"),
            text = value.getString("text"),
            foreColour = oleColour(value.getLong("foreColour")),
            backColour = oleColour(value.getLong("backColour")),
            opaque = value.getBoolean("opaque"),
            wraps = value.getBoolean("wraps"),
            multiLine = value.getBoolean("multiLine"),
            box = Box(
                bounds.getDouble("x").toFloat(),
                bounds.getDouble("y").toFloat(),
                bounds.getDouble("width").toFloat(),
                bounds.getDouble("height").toFloat(),
            ),
            rotation = bounds.getDouble("rotation").toFloat(),
            align = named(ControlAlign.entries, value.getString("align")) { it.wire },
            font = ControlFont(
                font.getString("name"),
                font.getDouble("size").toFloat(),
                font.getBoolean("bold"),
                font.getBoolean("italic"),
                font.getBoolean("underline"),
            ),
        )
    }

    /**
     * The ARGB of a stored `OLE_COLOR`: blue, green and red bytes, or, with the top bit set, a colour Windows names,
     * as the engine draws them.
     */
    private fun oleColour(stored: Long): Int {
        val rgb = if (stored and SYSTEM_COLOUR != 0L) {
            SYSTEM_COLOURS[(stored and SYSTEM_COLOUR.inv()).toInt()] ?: 0
        } else {
            val value = stored.toInt()
            (value and 0xFF shl 16) or (value and 0xFF00) or (value shr 16 and 0xFF)
        }
        return rgb or (0xFF shl 24)
    }

    private fun layer(value: JSONObject): LayerInfo {
        val flip = value.getJSONArray("flip")
        return LayerInfo(
            id = value.getLong("id"),
            origin = when (val origin = value.getString("origin")) {
                "background" -> LayerOrigin.BACKGROUND
                "master" -> LayerOrigin.MASTER
                "layout" -> LayerOrigin.LAYOUT
                "slide" -> LayerOrigin.SLIDE
                else -> throw SlidesException(EngineNames.UNREADABLE, origin)
            },
            shape = value.getInt("shape"),
            revision = value.getLong("revision"),
            rect = box(value.getJSONArray("rect")),
            bounds = box(value.getJSONArray("bounds")),
            rotation = value.getDouble("rotation").toFloat(),
            flipHorizontal = flip.getBoolean(0),
            flipVertical = flip.getBoolean(1),
            kind = value.getString("kind"),
            name = value.getString("name"),
            alt = value.stringOrNull("alt").orEmpty(),
        )
    }

    private fun box(array: JSONArray) = Box(
        array.getDouble(0).toFloat(),
        array.getDouble(1).toFloat(),
        array.getDouble(2).toFloat(),
        array.getDouble(3).toFloat(),
    )

    fun target(target: Target): JSONObject {
        val value = JSONObject().putId("slide", target.slide).put("shape", target.shape)
        target.cell?.let { value.put("cell", JSONArray().put(it.first).put(it.second)) }
        return value
    }

    fun target(value: JSONObject): Target {
        val cell = value.optJSONArray("cell")
        return Target(value.getInt("slide"), value.getInt("shape"), cell?.let { it.getInt(0) to it.getInt(1) })
    }

    fun position(at: Position): JSONObject = JSONObject().put("paragraph", at.paragraph).put("offset", at.offset)

    fun position(value: JSONObject) = Position(value.getInt("paragraph"), value.getInt("offset"))

    fun range(target: Target, from: Position, to: Position): JSONObject =
        JSONObject().put("target", target(target)).put("from", position(from)).put("to", position(to))

    fun movement(movement: Movement): Any = when (movement) {
        Movement.ClusterBack -> "clusterBack"
        Movement.ClusterForward -> "clusterForward"
        Movement.WordBack -> "wordBack"
        Movement.WordForward -> "wordForward"
        Movement.LineStart -> "lineStart"
        Movement.LineEnd -> "lineEnd"
        is Movement.LineUp -> JSONObject().put("lineUp", movement.column)
        is Movement.LineDown -> JSONObject().put("lineDown", movement.column)
    }

    fun runChange(change: RunChange): JSONObject {
        val style = JSONObject()
        change.bold?.let { style.put("bold", it) }
        change.italic?.let { style.put("italic", it) }
        change.underline?.let { style.put("underline", it) }
        change.size?.let { style.put("size", it.toDouble()) }
        change.colour?.let { style.put("colour", JSONObject().put("rgb", it)) }
        change.typeface?.let { style.put("typeface", it) }
        change.highlight?.let {
            val wire: Any = when (it) {
                TextHighlight.None -> "none"
                is TextHighlight.Of -> JSONObject().put("rgb", it.colour)
            }
            style.put("highlight", wire)
        }
        change.baseline?.let { style.put("baseline", it) }
        change.caps?.let { style.put("caps", it.wire) }
        change.spacing?.let { style.put("spacing", it) }
        fun colourOrNone(it: TextHighlight): Any = when (it) {
            TextHighlight.None -> "none"
            is TextHighlight.Of -> JSONObject().put("rgb", it.colour)
        }
        change.underlineStyle?.let { style.put("underlineStyle", it) }
        change.underlineColour?.let { style.put("underlineColour", colourOrNone(it)) }
        change.doubleStrike?.let { style.put("strikeStyle", if (it) "double" else "none") }
        change.outline?.let { style.put("outline", JSONObject().put("colour", colourOrNone(it)).put("width", 1.0)) }
        change.effects?.let { style.put("effects", effects(it)) }
        return style
    }

    private fun paragraphChange(change: ParagraphChange): JSONObject {
        fun spacing(spacing: Spacing) = when (spacing) {
            is Spacing.Percent -> JSONObject().put("percent", spacing.value)
            is Spacing.Points -> JSONObject().put("points", spacing.value)
        }
        val wire = JSONObject()
        change.rtl?.let { wire.put("rtl", it) }
        change.line?.let { wire.put("line", spacing(it)) }
        change.before?.let { wire.put("before", spacing(it)) }
        change.after?.let { wire.put("after", spacing(it)) }
        change.tabs?.let { stops ->
            wire.put("tabs", JSONArray(stops.map { JSONObject().put("position", it.position).put("align", it.align.wire) }))
        }
        return wire
    }

    fun caret(answer: JSONObject): Caret {
        val top = answer.getJSONArray("top")
        val bottom = answer.getJSONArray("bottom")
        return Caret(
            layer = answer.getLong("layer"),
            topX = top.getDouble(0).toFloat(),
            topY = top.getDouble(1).toFloat(),
            bottomX = bottom.getDouble(0).toFloat(),
            bottomY = bottom.getDouble(1).toFloat(),
            column = answer.getDouble("column"),
        )
    }

    fun quads(answer: JSONObject): List<Quad> {
        val quads = answer.getJSONArray("quads")
        return List(quads.length()) { i ->
            val corners = quads.getJSONArray(i)
            Quad(FloatArray(8) { corners.getJSONArray(it / 2).getDouble(it % 2).toFloat() })
        }
    }

    private fun spacing(value: JSONObject?): Spacing? = when {
        value == null -> null
        value.has("percent") -> Spacing.Percent(value.getDouble("percent"))
        else -> Spacing.Points(value.getDouble("points"))
    }

    fun style(answer: JSONObject) = TextStyle(
        bold = toggle(answer.getString("bold")),
        italic = toggle(answer.getString("italic")),
        underline = toggle(answer.getString("underline")),
        size = if (answer.isNull("size")) null else answer.getDouble("size").toFloat(),
        align = answer.stringOrNull("align")?.let { wire -> Align.entries.firstOrNull { it.wire == wire } },
        strike = toggle(answer.optString("strike", "off")),
        level = answer.optInt("level"),
        typeface = answer.stringOrNull("typeface"),
        baseline = if (answer.isNull("baseline")) null else answer.getDouble("baseline"),
        underlineStyle = answer.stringOrNull("underlineStyle"),
        strikeStyle = answer.stringOrNull("strikeStyle"),
        tabs = answer.optJSONArray("tabs")?.objects().orEmpty().map { stop ->
            TabStop(stop.getDouble("position"), TabAlign.entries.first { it.wire == stop.getString("align") })
        },
        highlight = when (val value = answer.opt("highlight")) {
            "none" -> TextHighlight.None
            is JSONObject -> value.stringOrNull("rgb")?.let { TextHighlight.Of(it) }
            else -> null
        },
        caps = answer.stringOrNull("caps")?.let { wire -> TextCaps.entries.firstOrNull { it.wire == wire } },
        spacing = if (answer.isNull("spacing")) null else answer.getDouble("spacing"),
        rtl = toggle(answer.optString("rtl", "off")),
        line = spacing(answer.optJSONObject("line")),
        before = spacing(answer.optJSONObject("before")),
        after = spacing(answer.optJSONObject("after")),
    )

    private fun toggle(value: String) = when (value) {
        "on" -> Toggle.ON
        "off" -> Toggle.OFF
        "mixed" -> Toggle.MIXED
        else -> throw SlidesException(EngineNames.UNREADABLE, value)
    }

    fun changes(answer: JSONObject): Changes {
        val redrawn = answer.getJSONArray("redrawn")
        val caret = answer.optJSONObject("caret")
        return Changes(
            redrawn = List(redrawn.length()) { redrawn.getInt(it) },
            layers = answer.getJSONArray("layers").objects().map {
                LayerRevision(it.getInt("slide"), it.getLong("layer"), it.getLong("revision"))
            },
            caretTarget = caret?.let { target(it.getJSONObject("target")) },
            caret = caret?.let(::position),
            slides = answer.optJSONArray("slides")?.let(::slides),
            modified = answer.getBoolean("modified"),
            canUndo = !answer.isNull("undo"),
            canRedo = !answer.isNull("redo"),
            shapes = answer.optJSONArray("shapes")?.let { a -> List(a.length()) { a.getInt(it) } }.orEmpty(),
            design = answer.optBoolean("design"),
            comments = answer.optJSONArray("comments")?.let { a -> List(a.length()) { a.getInt(it) } }.orEmpty(),
            sections = if (answer.has("sections")) sections(answer) else null,
            size = if (answer.isNull("width")) null else answer.getDouble("width").toFloat() to answer.getDouble("height").toFloat(),
        )
    }

    fun composed(answer: JSONObject): Composed {
        val composing = answer.getJSONObject("composing")
        return Composed(
            position(composing.getJSONObject("from")),
            position(composing.getJSONObject("to")),
            changes(answer),
        )
    }

    fun picture(answer: JSONObject) = Picture(
        width = answer.getInt("width"),
        height = answer.getInt("height"),
        left = answer.getInt("left"),
        top = answer.getInt("top"),
        backend = backend(answer.getJSONObject("backend")),
    )

    fun modelInfo(answer: JSONObject): ModelInfo {
        val turns = answer.getJSONArray("turns")
        return ModelInfo(
            List(turns.length()) { turns.getDouble(it) },
            answer.getJSONArray("animations").objects().map { ModelAnimation(it.getString("name"), it.getDouble("ms")) },
        )
    }

    fun modelLook(request: JSONObject, look: ModelLook): JSONObject {
        look.drag?.let { (up, right) -> request.put("drag", JSONArray(listOf(up, right))) }
        look.animation?.let { request.put("animation", it) }
        look.ms?.let { request.put("ms", it) }
        return request.put("moving", look.moving)
    }

    fun modelShot(answer: JSONObject): ModelShot {
        val size = answer.getJSONArray("size")
        return ModelShot(picture(answer), size.getDouble(0).toFloat(), size.getDouble(1).toFloat())
    }

    fun protection(answer: JSONObject) = Protection(answer.getBoolean("protected"), answer.getBoolean("modified"))

    fun saved(answer: JSONObject): SaveOutcome {
        val asks = answer.getJSONArray("asks")
        return SaveOutcome(answer.getBoolean("saved"), List(asks.length()) { asks.getString(it) })
    }

    fun box(box: Box) = JSONArray(listOf(box.x, box.y, box.width, box.height).map(Float::toDouble))

    fun objects(answer: JSONObject): List<ObjectEntry> = answer.getJSONArray("objects").objects().map {
        ObjectEntry(
            it.getInt("shape"),
            it.getString("kind"),
            it.getString("name"),
            it.getBoolean("hidden"),
            if (it.isNull("group")) null else it.getInt("group"),
        )
    }

    fun details(answer: JSONObject) = ObjectDetails(
        shape = answer.getInt("shape"),
        kind = answer.getString("kind"),
        name = answer.getString("name"),
        title = answer.optString("title"),
        description = answer.optString("description"),
        fill = answer.optJSONObject("fill")?.let { paint(it.getJSONObject("paint")) },
        line = answer.optJSONObject("line")?.let {
            LineDetails(
                paint(it.getJSONObject("paint")),
                it.getDouble("width").toFloat(),
                it.getString("dash"),
                it.getString("start"),
                it.getString("end"),
            )
        },
        effects = answer.optJSONObject("effects")?.let(::effects),
        threeD = answer.optJSONObject("threeD")?.let(::threeD),
        textBox = answer.optJSONObject("textBox")?.let { box ->
            TextBoxDetails(
                named(TextAnchor.entries, box.getString("anchor")) { it.wire },
                box.getBoolean("wrap"),
                named(TextDirection.entries, box.getString("direction")) { it.wire },
                box.getInt("columns"),
                named(TextFit.entries, box.getString("fit")) { it.wire },
                box.stringOrNull("warp"),
            )
        },
        handles = answer.getJSONArray("handles").objects().map {
            val at = it.getJSONArray("at")
            at.getDouble(0).toFloat() to at.getDouble(1).toFloat()
        },
        connections = answer.optJSONArray("connections")?.let { list ->
            (0 until list.length()).map { list.getJSONArray(it).let { at -> at.getDouble(0).toFloat() to at.getDouble(1).toFloat() } }
        }.orEmpty(),
        points = answer.optJSONArray("points")?.objects().orEmpty().map {
            val at = it.getJSONArray("at")
            OutlinePoint(it.getInt("path"), it.getInt("command"), it.getInt("point"), at.getDouble(0).toFloat(), at.getDouble(1).toFloat())
        },
        connector = answer.optJSONObject("connector")?.let { connector ->
            val ends = connector.getJSONArray("ends")
            ConnectorDetails(
                List(ends.length()) { i -> ends.getJSONArray(i).let { it.getDouble(0).toFloat() to it.getDouble(1).toFloat() } },
                joint(connector.optJSONObject("from")),
                joint(connector.optJSONObject("to")),
            )
        },
        table = answer.optJSONObject("table")?.let { table ->
            TableDetails(
                table.getInt("rows"),
                table.getInt("columns"),
                table.getJSONArray("merged").objects().map {
                    MergedCell(it.getInt("row"), it.getInt("column"), it.getInt("rows"), it.getInt("columns"))
                },
                points(table.optJSONArray("columnWidths")),
                points(table.optJSONArray("rowHeights")),
            )
        },
    )

    private fun joint(value: JSONObject?) = value?.let { Joint(it.getInt("shape"), it.getInt("site")) }

    private fun points(array: JSONArray?) = List(array?.length() ?: 0) { array!!.getDouble(it).toFloat() }

    private fun <T> named(all: List<T>, wire: String, of: (T) -> String): T =
        all.firstOrNull { of(it) == wire } ?: throw SlidesException(EngineNames.UNREADABLE, wire)

    private fun colour(value: JSONObject) = Colour(
        value.getInt("rgb"),
        value.stringOrNull("theme"),
        value.getDouble("transparency").toFloat(),
    )

    private fun paint(value: JSONObject): PaintDetails {
        val kind = value.getString("kind")
        val colour = value.optJSONObject("colour")
            ?: value.optJSONObject("foreground")
            ?: value.optJSONArray("stops")?.optJSONObject(0)?.getJSONObject("colour")
        return PaintDetails(kind, colour?.let(::colour))
    }

    private fun effects(value: JSONObject) = EffectDetails(
        shadow = value.optJSONObject("shadow")?.let {
            ShadowDetails(
                colour(it.getJSONObject("colour")),
                it.getDouble("blur").toFloat(),
                it.getDouble("distance").toFloat(),
                it.getDouble("direction").toFloat(),
            )
        },
        glow = value.optJSONObject("glow")?.let { colour(it.getJSONObject("colour")) to it.getDouble("radius").toFloat() },
        softEdge = if (value.isNull("softEdge")) null else value.getDouble("softEdge").toFloat(),
        blur = if (value.isNull("blur")) null else value.getDouble("blur").toFloat(),
        reflection = value.getBoolean("reflection"),
    )

    fun guides(answer: JSONObject): List<Guide> =
        answer.getJSONArray("guides").objects().map { Guide(it.getBoolean("vertical"), it.getDouble("at").toFloat()) }

    fun comments(answer: JSONObject) = CommentThreads(
        classic = answer.getString("kind") == "classic",
        comments = answer.getJSONArray("comments").objects().map { comment ->
            SlideComment(
                id = comment.getString("id"),
                author = comment.getString("author"),
                created = comment.getString("created"),
                text = comment.getString("text"),
                resolved = comment.getBoolean("resolved"),
                replies = comment.getJSONArray("replies").objects().map {
                    CommentReply(it.getString("id"), it.getString("author"), it.getString("created"), it.getString("text"))
                },
            )
        },
    )

    private fun commentOp(op: CommentOp): JSONObject = when (op) {
        is CommentOp.Add -> tagged("add").put("author", op.author).put("text", op.text)
        is CommentOp.Reply -> tagged("reply").put("comment", op.comment).put("author", op.author).put("text", op.text)
        is CommentOp.Edit -> tagged("edit").put("comment", op.comment).put("text", op.text)
        is CommentOp.Delete -> tagged("delete").put("comment", op.comment)
        is CommentOp.Resolve -> tagged("resolve").put("comment", op.comment).put("resolved", op.resolved)
    }

    fun gallery(answer: JSONObject): DiagramGallery {
        fun looks(name: String) = answer.getJSONArray(name).objects().map { DiagramLook(it.getString("id"), it.getString("name")) }
        return DiagramGallery(
            answer.getJSONArray("layouts").objects().map {
                DiagramLayout(it.getString("id"), it.getString("name"), it.getString("category"))
            },
            looks("colours"),
            looks("styles"),
        )
    }

    fun diagram(answer: JSONObject): DiagramData {
        fun items(array: JSONArray): List<DiagramItem> = array.objects().map {
            DiagramItem(it.getString("id"), it.getString("text"), items(it.getJSONArray("children")))
        }
        fun optional(name: String) = if (answer.isNull(name)) null else answer.getString(name)
        return DiagramData(answer.getString("layout"), optional("colours"), optional("style"), items(answer.getJSONArray("items")))
    }

    private fun diagramOp(op: DiagramOp): JSONObject = when (op) {
        is DiagramOp.Add -> tagged("addPoint").put("near", op.near).put("place", op.place.wire).put("text", op.text)
        is DiagramOp.Remove -> tagged("removePoint").put("point", op.point)
        is DiagramOp.Promote -> tagged("promote").put("point", op.point)
        is DiagramOp.Demote -> tagged("demote").put("point", op.point)
        is DiagramOp.Move -> tagged("movePoint").put("point", op.point).put("by", op.by)
        is DiagramOp.SetText -> tagged("setText").put("point", op.point).put("text", op.text)
        is DiagramOp.SetLayout -> tagged("setLayout").put("layout", op.layout)
        is DiagramOp.SetColours -> tagged("setColours").put("colours", op.colours)
        is DiagramOp.SetStyle -> tagged("setStyle").put("style", op.style)
        is DiagramOp.FromText -> tagged("fromText").put("layout", op.layout)
        DiagramOp.Reverse -> tagged("reverse")
        DiagramOp.ToShapes -> tagged("toShapes")
    }

    fun chartData(answer: JSONObject): ChartData {
        val rows = answer.getJSONArray("cells")
        return ChartData(
            answer.getString("sheet"),
            List(rows.length()) { r ->
                val row = rows.getJSONArray(r)
                List(row.length()) { c ->
                    when {
                        row.isNull(c) -> null
                        else -> row.get(c).let { if (it is Number) it.toDouble() else it.toString() }
                    }
                }
            },
        )
    }

    private fun chartOp(op: ChartOp): JSONObject = when (op) {
        is ChartOp.SetCell -> tagged("setCells").put(
            "cells",
            JSONArray().put(JSONObject().put("reference", op.reference).put("value", op.value ?: JSONObject.NULL)),
        )
        is ChartOp.SetRange -> tagged("setRange").put("range", op.range)
        is ChartOp.SetKind -> tagged("setKind").put("kind", op.kind).put("stacking", op.stacking.wire)
        is ChartOp.SetStyle -> tagged("setStyle").put("style", op.style)
        is ChartOp.Title -> part("title").put("text", op.text ?: JSONObject.NULL)
        is ChartOp.Legend -> part("legend").put("at", op.at?.wire ?: JSONObject.NULL)
        is ChartOp.DataLabels -> part("dataLabels").put("shown", op.shown)
        is ChartOp.Gridlines -> part("gridlines").put("shown", op.shown)
        is ChartOp.AxisTitle -> part("axisTitle").put("axis", if (op.valueAxis) "value" else "category").put("text", op.text ?: JSONObject.NULL)
        ChartOp.SwitchRowsColumns -> tagged("switchRowsColumns")
    }

    private fun part(name: String) = tagged("setPart").put("part", name)

    fun equations(answer: JSONObject): List<Equation> = answer.getJSONArray("equations").objects().map {
        Equation(it.getInt("paragraph"), it.getInt("offset"), it.getString("linear"), it.getBoolean("display"))
    }

    fun design(answer: JSONObject): List<MasterPage> = answer.getJSONArray("masters").objects().map { master ->
        val colours = master.getJSONObject("colours")
        MasterPage(
            master.getInt("page"),
            master.getString("name"),
            colours.keys().asSequence().map { it to colours.getString(it) }.toList(),
            master.getString("heading"),
            master.getString("body"),
            master.getJSONArray("layouts").objects().map { LayoutPage(it.getInt("page"), it.getString("layout"), it.getString("name")) },
        )
    }

    fun headerFooterState(answer: JSONObject) =
        HeaderFooterState(headerFooter(answer.getJSONObject("slide")), headerFooter(answer.getJSONObject("notes")))

    private fun headerFooter(value: JSONObject): HeaderFooter {
        fun text(name: String) = if (value.isNull(name)) null else value.getString(name)
        val date = value.optJSONObject("date")?.let {
            if (it.getString("type") == "auto") DateText.Auto(it.getString("format")) else DateText.Fixed(it.getString("text"))
        }
        return HeaderFooter(date, value.optBoolean("number"), text("footer"), text("header"), value.optBoolean("hideOnTitle"))
    }

    private fun settings(value: HeaderFooter): JSONObject {
        val out = JSONObject().put("number", value.number).put("hideOnTitle", value.hideOnTitle)
        value.footer?.let { out.put("footer", it) }
        value.header?.let { out.put("header", it) }
        when (val date = value.date) {
            is DateText.Auto -> out.put("date", tagged("auto").put("format", date.format))
            is DateText.Fixed -> out.put("date", tagged("fixed").put("text", date.text))
            null -> Unit
        }
        return out
    }

    private fun designOp(op: DesignOp): JSONObject = when (op) {
        is DesignOp.SetColour -> tagged("setColours").putId("master", op.master).put("colours", JSONObject().put(op.name, op.colour))
        is DesignOp.SetFonts -> tagged("setFonts").putId("master", op.master).put("heading", op.heading).put("body", op.body)
        is DesignOp.ApplyTheme -> tagged("applyTheme").putId("master", op.master).put("name", op.name)
        is DesignOp.ApplyThemeFile -> tagged("applyThemeFile").putId("master", op.master).put("path", op.path)
        is DesignOp.AddLayout -> tagged("addLayout").putId("master", op.master).put("name", op.name)
        is DesignOp.AddMaster -> tagged("addMaster").putId("like", op.like)
        is DesignOp.Delete -> tagged("delete").putId("page", op.page)
        is DesignOp.Rename -> tagged("rename").putId("page", op.page).put("name", op.name)
        is DesignOp.AddPlaceholder -> tagged("addPlaceholder").putId("page", op.page).put("kind", op.kind)
            .put("x", op.at.x.toDouble()).put("y", op.at.y.toDouble())
            .put("width", op.at.width.toDouble()).put("height", op.at.height.toDouble())
    }

    fun layouts(answer: JSONObject): List<Layout> = answer.getJSONArray("layouts").objects().map {
        Layout(it.getString("id"), it.getString("name"), it.getString("kind"))
    }

    fun themes(answer: JSONObject): List<DeckTheme> = answer.getJSONArray("themes").objects().map {
        val colours = it.getJSONArray("colours")
        val fonts = it.getJSONArray("fonts")
        DeckTheme(
            it.getString("name"),
            it.getBoolean("dark"),
            List(colours.length()) { i -> colours.getString(i) },
            List(fonts.length()) { i -> fonts.getString(i) },
        )
    }

    private fun tagged(type: String) = JSONObject().put("type", type)

    fun edit(edit: SlideEdit): JSONObject = when (edit) {
        is SlideEdit.Diagram -> tagged("diagram").putId("slide", edit.slide).put("shape", edit.shape).put("op", diagramOp(edit.op))
        is SlideEdit.Chart -> tagged("chart").putId("slide", edit.slide).put("shape", edit.shape).put("op", chartOp(edit.op))
        is SlideEdit.PutEquation -> tagged(if (edit.new) "insertEquation" else "setEquation")
            .put("target", target(edit.target))
            .put("at", position(edit.at))
            .put("linear", edit.linear)
            .put("display", edit.display)
        is SlideEdit.Design -> tagged("design").put("op", designOp(edit.op))
        is SlideEdit.Comment -> tagged("comment").putId("slide", edit.slide).put("op", commentOp(edit.op))
        is SlideEdit.Timing -> tagged("timing").putId("slide", edit.slide).put("op", TimingWire.op(edit.op))
        is SlideEdit.Objects -> tagged("object").putId("slide", edit.slide).put("op", objectOp(edit.op))
        is SlideEdit.Slides -> tagged("slides").put("op", slideOp(edit.op))
        is SlideEdit.Paste -> tagged("paste").putId("slide", edit.slide).also { out ->
            edit.by?.let { out.put("by", point(it.first, it.second)) }
        }
        is SlideEdit.PasteSlides -> tagged("pasteSlides").put("at", edit.at).put("look", if (edit.keepLook) "source" else "target")
        is SlideEdit.ReplaceText -> tagged("insertText").put("range", range(edit.target, edit.from, edit.to)).put("text", edit.text)
        is SlideEdit.Bullets -> tagged("setList").put("range", range(edit.target, edit.from, edit.to)).put("list", list(edit.list))
        is SlideEdit.Level -> tagged("setParagraphStyle")
            .put("range", range(edit.target, edit.from, edit.to))
            .put("change", JSONObject().put("level", edit.level))
        is SlideEdit.Strike -> tagged("setRunStyle")
            .put("range", range(edit.target, edit.from, edit.to))
            .put("style", JSONObject().put("strike", edit.strike))
        is SlideEdit.CustomShows -> tagged("customShow").put("op", customShow(edit.op))
        is SlideEdit.Rehearsed -> tagged("rehearsed")
            .put("timings", JSONArray(edit.timings.map { JSONArray().put(it.first.toUInt().toLong()).put(it.second) }))
        is SlideEdit.Paragraph -> tagged("setParagraphStyle")
            .put("range", range(edit.target, edit.from, edit.to))
            .put("change", paragraphChange(edit.change))
        is SlideEdit.Link -> tagged("setLink")
            .put("range", range(edit.target, edit.from, edit.to))
            .put("link", link(edit.link))
        is SlideEdit.PasteStyle -> tagged("applyStyle").put("range", range(edit.target, edit.from, edit.to))
    }

    private fun list(list: ListChoice): Any = when (list) {
        ListChoice.None -> "none"
        is ListChoice.Bullet -> JSONObject().put("bullet", list.character.toString())
        is ListChoice.Numbered ->
            JSONObject().put("numbered", JSONObject().put("scheme", list.scheme).put("start", list.start))
    }

    private fun link(link: LinkChoice?): Any = when (link) {
        null -> JSONObject.NULL
        is LinkChoice.Url -> JSONObject().put("url", link.url)
        is LinkChoice.Slide -> JSONObject().putId("slide", link.id)
    }

    private fun point(x: Float, y: Float) = JSONArray().put(x.toDouble()).put(y.toDouble())

    private fun colourRef(colour: ColourRef): JSONObject = when (colour) {
        is ColourRef.Rgb -> JSONObject().put("rgb", colour.hex)
        is ColourRef.Theme -> JSONObject().put("theme", colour.name)
    }

    private fun site(joint: Joint): JSONObject =
        JSONObject().put("site", JSONObject().put("shape", joint.shape).put("site", joint.site))

    private fun end(end: ConnectorEnd): JSONObject = when (end) {
        is ConnectorEnd.At -> JSONObject().put("at", point(end.x, end.y))
        is ConnectorEnd.Site -> site(end.joint)
    }

    private fun threeDChange(change: ThreeDChange): JSONObject {
        if (change !is ThreeDChange.Set) return JSONObject().put("type", "clear")
        val out = JSONObject().put("type", "set")
        when (val bevel = change.bevel) {
            null -> Unit
            BevelChange.None -> out.put("bevel", JSONObject().put("type", "none"))
            is BevelChange.Preset -> out.put(
                "bevel",
                JSONObject().put("type", "preset").put("preset", bevel.preset).put("width", bevel.width).put("height", bevel.height),
            )
        }
        change.depth?.let { out.put("depth", it) }
        when (val walls = change.depthColour) {
            null -> Unit
            DepthColour.Automatic -> out.put("depthColour", JSONObject().put("type", "automatic"))
            is DepthColour.Of -> out.put("depthColour", JSONObject().put("type", "colour").put("colour", colourRef(walls.colour)))
        }
        change.material?.let { out.put("material", it) }
        change.camera?.let { camera ->
            val seen = JSONObject().put("preset", camera.preset)
            camera.rotation?.let { seen.put("rotation", JSONArray(it)) }
            camera.fieldOfView?.let { seen.put("fieldOfView", it) }
            out.put("camera", seen)
        }
        change.light?.let { out.put("light", it) }
        return out
    }

    private fun threeD(value: JSONObject): ThreeDDetails {
        val camera = value.optJSONObject("camera")
        return ThreeDDetails(
            own = value.getBoolean("own"),
            bevel = value.optJSONObject("bevel")?.let {
                BevelChange.Preset(it.getString("preset"), it.getDouble("width"), it.getDouble("height"))
            },
            depth = value.getDouble("depth"),
            depthColour = value.optJSONObject("depthColour")?.let(::colour),
            material = if (value.isNull("material")) null else value.getString("material"),
            camera = camera?.let {
                val turn = it.optJSONArray("rotation")
                CameraChange(
                    it.getString("preset"),
                    turn?.let { angles -> List(angles.length()) { i -> angles.getDouble(i) } },
                    if (it.isNull("fieldOfView")) null else it.getDouble("fieldOfView"),
                )
            },
            light = if (value.isNull("light")) null else value.getString("light"),
        )
    }

    private fun fill(fill: NewFill): Any = when (fill) {
        NewFill.Inherited -> "inherited"
        NewFill.None -> "none"
        is NewFill.Solid -> JSONObject().put(
            "solid",
            JSONObject().put("colour", colourRef(fill.colour)).put("transparency", fill.transparency),
        )
        is NewFill.Gradient -> JSONObject().put(
            "gradient",
            JSONObject()
                .put("stops", JSONArray(fill.stops.map { JSONArray().put(it.first).put(colourRef(it.second)) }))
                .put("angle", fill.angle),
        )
        is NewFill.Pattern -> JSONObject().put(
            "pattern",
            JSONObject()
                .put("preset", fill.preset)
                .put("foreground", colourRef(fill.foreground))
                .put("background", colourRef(fill.background)),
        )
    }

    private fun line(line: NewLine): JSONObject {
        val out = JSONObject()
        line.fill?.let { out.put("fill", fill(it)) }
        line.width?.let { out.put("width", it) }
        line.dash?.let { out.put("dash", it) }
        line.start?.let { out.put("start", it) }
        line.end?.let { out.put("end", it) }
        return out
    }

    private fun effects(effects: NewEffects): JSONObject {
        val out = JSONObject().put("reflection", effects.reflection)
        effects.shadow?.let {
            out.put(
                "shadow",
                JSONObject()
                    .put("colour", colourRef(it.colour))
                    .put("transparency", it.transparency)
                    .put("blur", it.blur)
                    .put("distance", it.distance)
                    .put("direction", it.direction),
            )
        }
        effects.glow?.let { out.put("glow", JSONArray().put(colourRef(it.first)).put(it.second)) }
        effects.softEdge?.let { out.put("softEdge", it) }
        effects.blur?.let { out.put("blur", it) }
        return out
    }

    private fun pictureChange(change: PictureChange): JSONObject = when (change) {
        is PictureChange.Crop -> JSONObject().put(
            "crop",
            JSONObject().put("left", change.left).put("top", change.top).put("right", change.right).put("bottom", change.bottom),
        )
        is PictureChange.Light -> JSONObject().put(
            "light",
            JSONObject().put("brightness", change.brightness).put("contrast", change.contrast),
        )
        is PictureChange.Transparency -> JSONObject().put("transparency", change.value)
        is PictureChange.Colours -> JSONObject().put(
            "recolour",
            when (change.recolour) {
                Recolour.NONE -> JSONObject.NULL
                Recolour.GRAYSCALE -> "grayscale"
                Recolour.WASHOUT -> "washout"
            },
        )
    }

    private fun textBoxChange(change: TextBoxChange): JSONObject {
        val out = JSONObject()
        change.anchor?.let { out.put("anchor", it.wire) }
        change.wrap?.let { out.put("wrap", it) }
        change.direction?.let { out.put("direction", it.wire) }
        change.columns?.let { out.put("columns", it) }
        change.fit?.let { out.put("fit", it.wire) }
        change.warp?.let { out.put("warp", it) }
        return out
    }

    private fun cells(cells: Cells) = JSONObject()
        .put("row", cells.row)
        .put("column", cells.column)
        .put("rows", cells.rows)
        .put("columns", cells.columns)

    private fun mediaChange(change: MediaChange): JSONObject {
        val wire = JSONObject()
        change.trim?.let { wire.put("trim", JSONArray().put(it.first).put(it.second)) }
        change.fade?.let { wire.put("fade", JSONArray().put(it.first).put(it.second)) }
        change.volume?.let { wire.put("volume", it) }
        change.mute?.let { wire.put("mute", it) }
        change.start?.let {
            wire.put(
                "start",
                when (it) {
                    ClipStart.WHEN_CLICKED -> "whenClicked"
                    ClipStart.IN_CLICK_SEQUENCE -> "inClickSequence"
                    ClipStart.AUTOMATICALLY -> "automatically"
                },
            )
        }
        change.loop?.let { wire.put("loop", it) }
        change.hideWhenStopped?.let { wire.put("hideWhenStopped", it) }
        change.fullScreen?.let { wire.put("fullScreen", it) }
        return wire
    }

    private fun customShow(op: CustomShowOp): JSONObject {
        fun ids(slides: List<Int>) = JSONArray(slides.map { it.toUInt().toLong() })
        return when (op) {
            is CustomShowOp.Add -> tagged("add").put("name", op.name).put("slides", ids(op.slides))
            is CustomShowOp.Remove -> tagged("remove").put("id", op.id)
            is CustomShowOp.Rename -> tagged("rename").put("id", op.id).put("name", op.name)
            is CustomShowOp.SetSlides -> tagged("setSlides").put("id", op.id).put("slides", ids(op.slides))
        }
    }

    private fun tableOp(op: TableOp): JSONObject {
        fun span(type: String, at: Int, count: Int) = tagged(type).put("at", at).put("count", count)
        return when (op) {
            is TableOp.InsertRows -> span("insertRows", op.at, op.count)
            is TableOp.InsertColumns -> span("insertColumns", op.at, op.count)
            is TableOp.DeleteRows -> span("deleteRows", op.at, op.count)
            is TableOp.DeleteColumns -> span("deleteColumns", op.at, op.count)
            is TableOp.ResizeRow -> tagged("resizeRow").put("row", op.row).put("height", op.height)
            is TableOp.ResizeColumn -> tagged("resizeColumn").put("column", op.column).put("width", op.width)
            is TableOp.CellText -> tagged("setCellText").put("cells", cells(op.cells)).also { out ->
                op.margin?.let { out.put("margins", JSONArray(List(4) { _ -> it })) }
                op.anchor?.let { out.put("anchor", it.wire) }
                op.direction?.let { out.put("direction", it.wire) }
            }
            is TableOp.Paste -> tagged("paste").put("row", op.row).put("column", op.column).put("text", op.text)
            is TableOp.Merge -> cells(op.cells).put("type", "mergeCells")
            is TableOp.Split -> tagged("splitCell")
                .put("row", op.row)
                .put("column", op.column)
                .put("rows", op.rows)
                .put("columns", op.columns)
            is TableOp.Borders -> tagged("setBorders")
                .put("cells", cells(op.cells))
                .put(
                    "sides",
                    JSONObject()
                        .put("left", true).put("right", true).put("top", true).put("bottom", true)
                        .put("insideAcross", true).put("insideDown", true),
                )
                .put("line", line(op.line))
            is TableOp.CellFill -> tagged("setCellFill").put("cells", cells(op.cells)).put("fill", fill(op.fill))
            is TableOp.Style -> tagged("setStyle")
                .put("id", op.id ?: JSONObject.NULL)
                .put(
                    "options",
                    JSONObject()
                        .put("firstRow", op.options.firstRow)
                        .put("lastRow", op.options.lastRow)
                        .put("firstColumn", op.options.firstColumn)
                        .put("lastColumn", op.options.lastColumn)
                        .put("bandedRows", op.options.bandedRows)
                        .put("bandedColumns", op.options.bandedColumns),
                )
        }
    }

    private fun objectOp(op: ObjectOp): JSONObject {
        fun shapes(type: String, shapes: List<Int>) = tagged(type).put("shapes", JSONArray(shapes))
        fun one(type: String, shape: Int) = tagged(type).put("shape", shape)
        return when (op) {
            is ObjectOp.InsertShape ->
                tagged("insertShape").put("geometry", JSONObject().put("preset", op.preset)).put("at", box(op.at))
            is ObjectOp.InsertTextBox -> tagged("insertTextBox").put("at", box(op.at))
            is ObjectOp.RotateModel -> one("rotateModel", op.shape).put("aboutUp", op.aboutUp).put("aboutRight", op.aboutRight)
            is ObjectOp.SetView -> one("setView", op.shape).put("turns", JSONArray(op.turns))
            is ObjectOp.RemoveCaptions -> tagged("setMedia").put("shape", op.shape).put("change", JSONObject().put("removeCaptions", true))
            is ObjectOp.AddStroke -> tagged("addStroke")
                .put("points", JSONArray().also { all ->
                    op.points.forEach { p -> all.put(point(p.x, p.y).also { one -> p.pressure?.let { one.put(it.toDouble()) } }) }
                })
                .put("colour", op.colour)
                .put("width", op.width.toDouble())
                .put("highlighter", op.highlighter)
            is ObjectOp.EraseStroke -> tagged("eraseStroke")
                .put("path", JSONArray().also { all -> op.path.forEach { all.put(point(it.first, it.second)) } })
                .put("radius", op.radius.toDouble())
                .put("whole", op.whole)
            is ObjectOp.InsertDiagram -> tagged("insertDiagram").put("layout", op.layout).put("at", box(op.at))
            is ObjectOp.InsertChart -> tagged("insertChart").put("kind", op.kind).put("stacking", op.stacking.wire).put("at", box(op.at))
            is ObjectOp.InsertTable ->
                tagged("insertTable").put("rows", op.rows).put("columns", op.columns).put("at", box(op.at))
            is ObjectOp.InsertConnector -> tagged("insertConnector")
                .put("preset", op.preset)
                .put("from", JSONObject().put("at", point(op.from.first, op.from.second)))
                .put("to", JSONObject().put("at", point(op.to.first, op.to.second)))
            is ObjectOp.InsertJoined -> tagged("insertConnector")
                .put("preset", op.preset)
                .put("from", site(op.from))
                .put("to", site(op.to))
            is ObjectOp.SetControl -> one("setControl", op.shape).put("change", JSONObject().put("text", op.text))
            is ObjectOp.SetConnectorEnds -> one("setConnectorEnds", op.shape)
                .putOpt("from", op.from?.let(::end))
                .putOpt("to", op.to?.let(::end))
            is ObjectOp.MakeFreeform -> one("makeFreeform", op.shape)
            is ObjectOp.SetFill -> shapes("setFill", op.shapes).put("fill", fill(op.fill))
            is ObjectOp.SetLine -> shapes("setLine", op.shapes).put("line", line(op.line))
            is ObjectOp.SetEffects -> shapes("setEffects", op.shapes).put("effects", effects(op.effects))
            is ObjectOp.SetThreeD -> shapes("setThreeD", op.shapes).put("change", threeDChange(op.change))
            is ObjectOp.SetPicture -> one("setPicture", op.shape).put("change", pictureChange(op.change))
            is ObjectOp.CompressPictures -> shapes("compressPictures", op.shapes).put("dpi", op.dpi)
            is ObjectOp.SetTextBox -> shapes("setTextBox", op.shapes).put("change", textBoxChange(op.change))
            is ObjectOp.SetHidden -> shapes("setHidden", op.shapes).put("hidden", op.hidden)
            is ObjectOp.SetMedia -> one("setMedia", op.shape).put("change", mediaChange(op.change))
            is ObjectOp.Table -> one("table", op.shape).put("op", tableOp(op.op))
            is ObjectOp.Merge -> shapes("merge", op.shapes).put("how", op.how.wire)
            is ObjectOp.Move -> shapes("move", op.shapes).put("by", point(op.dx, op.dy))
            is ObjectOp.Resize -> one("resize", op.shape).put("to", box(op.to))
            is ObjectOp.Rotate -> shapes("rotate", op.shapes).put("by", op.by.toDouble())
            is ObjectOp.Flip -> shapes("flip", op.shapes).put("horizontal", op.horizontal)
            is ObjectOp.Order -> shapes("order", op.shapes).put("to", op.to.wire)
            is ObjectOp.Align -> shapes("align", op.shapes).put("edge", op.edge.wire).put("toSlide", op.toSlide)
            is ObjectOp.Distribute -> shapes("distribute", op.shapes).put("across", op.across).put("toSlide", op.toSlide)
            is ObjectOp.Group -> shapes("group", op.shapes)
            is ObjectOp.Ungroup -> one("ungroup", op.shape)
            is ObjectOp.Delete -> shapes("delete", op.shapes)
            is ObjectOp.SetAlt -> one("setAlt", op.shape).put("title", op.title).put("description", op.description)
            is ObjectOp.DragHandle -> one("dragHandle", op.shape).put("handle", op.handle).put("to", point(op.x, op.y))
            is ObjectOp.AddPoint -> one("addPoint", op.shape).put("path", op.path).put("command", op.command)
            is ObjectOp.RemovePoint -> one("removePoint", op.shape).put("path", op.path).put("command", op.command)
            is ObjectOp.MovePoint -> one("movePoint", op.shape)
                .put("path", op.at.path)
                .put("command", op.at.command)
                .put("point", op.at.point)
                .put("to", point(op.at.x, op.at.y))
            is ObjectOp.SetShape -> one("setGeometry", op.shape).put("geometry", JSONObject().put("preset", op.preset))
        }
    }

    private fun slideOp(op: SlideOp): JSONObject {
        fun slides(type: String, slides: List<Int>) = tagged(type).put("slides", JSONArray(slides))
        return when (op) {
            is SlideOp.Add -> tagged("add").put("at", op.at).put("layout", op.layout)
            is SlideOp.Duplicate -> slides("duplicate", op.slides)
            is SlideOp.Delete -> slides("delete", op.slides)
            is SlideOp.Move -> slides("move", op.slides).put("to", op.to)
            is SlideOp.Hide -> slides("hide", op.slides).put("hidden", op.hidden)
            is SlideOp.ChangeLayout -> slides("changeLayout", op.slides).put("layout", op.layout)
            is SlideOp.Reset -> slides("reset", op.slides)
            is SlideOp.SetSection -> tagged("setSection").putId("at", op.at).put("name", op.name ?: JSONObject.NULL)
            is SlideOp.SetSize -> tagged("setSize")
                .put("width", op.width.toDouble())
                .put("height", op.height.toDouble())
                .put("scale", op.scale)
            is SlideOp.SetBackground ->
                slides("setBackground", op.slides).put("fill", op.fill?.let(::fill) ?: JSONObject.NULL)
            is SlideOp.SetNotes -> tagged("setNotes").putId("slide", op.slide).put("text", op.text)
            is SlideOp.SetHeaderFooter -> tagged("setHeaderFooter").put("settings", settings(op.settings)).also { out ->
                op.slides?.let { out.put("slides", JSONArray(it)) }
            }
            is SlideOp.SetNotesHeaderFooter -> tagged("setNotesHeaderFooter").put("settings", settings(op.settings))
        }
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

    private fun JSONObject.stringOrNull(name: String): String? = if (isNull(name)) null else getString(name)
}
