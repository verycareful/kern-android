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
        SlidesWire.layers(call(KernkraftSlides::nativeSlide, request().put("slide", slide)))

    override fun render(slide: Int, layer: Long, revision: Long, scale: Double, area: Box?, job: Long, buffer: ByteBuffer): Picture {
        val request = request()
            .put("slide", slide)
            .put("layer", layer)
            .put("revision", revision)
            .put("scale", scale)
            .put("job", job)
        area?.let { request.put("area", JSONArray(listOf(it.x, it.y, it.width, it.height).map(Float::toDouble))) }
        return SlidesWire.picture(SlidesWire.answer(KernkraftSlides.nativeRender(request.toString(), buffer)))
    }

    override fun thumbnail(slide: Int, width: Int, job: Long, buffer: ByteBuffer): Picture {
        val request = request().put("slide", slide).put("width", width).put("job", job)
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
        val request = request().put("slide", slide).put("layer", layer).put("x", x.toDouble()).put("y", y.toDouble())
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

        /** Opens the deck in the file at [path]. */
        fun open(path: String): KernkraftDeck {
            val answer = call(KernkraftSlides::nativeOpen, JSONObject().put("path", path))
            return KernkraftDeck(answer.getLong("handle"), SlidesWire.opened(answer))
        }

        private fun call(native: (String) -> String, request: JSONObject): JSONObject =
            SlidesWire.answer(native(request.toString()))
    }
}

/** The requests and answers of the slides engine as JSON. */
internal object SlidesWire {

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
    )

    private fun slides(array: JSONArray) = array.objects().map {
        SlideRef(it.getInt("id"), it.getString("name"), it.getBoolean("hidden"))
    }

    private fun replacedFonts(answer: JSONObject) = answer.getJSONArray("replacedFonts").objects().map {
        ReplacedFont(it.getString("family"), it.getString("by"))
    }

    private fun problems(answer: JSONObject) = answer.getJSONArray("problems").objects().map {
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
    )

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
        val value = JSONObject().put("slide", target.slide).put("shape", target.shape)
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
        return style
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

    fun style(answer: JSONObject) = TextStyle(
        bold = toggle(answer.getString("bold")),
        italic = toggle(answer.getString("italic")),
        underline = toggle(answer.getString("underline")),
        size = if (answer.isNull("size")) null else answer.getDouble("size").toFloat(),
        align = answer.stringOrNull("align")?.let { wire -> Align.entries.firstOrNull { it.wire == wire } },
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

    fun saved(answer: JSONObject): SaveOutcome {
        val asks = answer.getJSONArray("asks")
        return SaveOutcome(answer.getBoolean("saved"), List(asks.length()) { asks.getString(it) })
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

    private fun JSONObject.stringOrNull(name: String): String? = if (isNull(name)) null else getString(name)
}
