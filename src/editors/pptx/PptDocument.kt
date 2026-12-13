package dev.kern.editors.pptx

import org.apache.poi.openxml4j.opc.PackagePart
import org.apache.poi.openxml4j.opc.PackagingURIHelper
import org.apache.poi.openxml4j.opc.TargetMode
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.sl.usermodel.Placeholder
import org.apache.poi.sl.usermodel.VerticalAlignment
import org.apache.poi.xslf.usermodel.XSLFSheet
import org.openxmlformats.schemas.presentationml.x2006.main.CTCommonSlideData
import org.openxmlformats.schemas.presentationml.x2006.main.CTSlide
import org.openxmlformats.schemas.presentationml.x2006.main.CTSlideLayout
import org.openxmlformats.schemas.presentationml.x2006.main.CTSlideMaster
import org.apache.poi.xslf.usermodel.XSLFGraphicFrame
import org.apache.poi.xslf.usermodel.XSLFGroupShape
import org.apache.poi.xslf.usermodel.XSLFPictureData
import org.apache.poi.xslf.usermodel.XSLFPictureShape
import org.apache.poi.xslf.usermodel.XSLFRelation
import org.apache.poi.xslf.usermodel.XSLFShape
import org.apache.poi.xslf.usermodel.XSLFSlide
import org.apache.poi.xslf.usermodel.XSLFTable
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.apache.xmlbeans.XmlObject
import org.openxmlformats.schemas.drawingml.x2006.main.STShapeType
import org.openxmlformats.schemas.drawingml.x2006.main.STTextAlignType
import org.openxmlformats.schemas.drawingml.x2006.main.STTextAnchoringType
import org.openxmlformats.schemas.presentationml.x2006.main.CTConnector
import org.openxmlformats.schemas.presentationml.x2006.main.CTGraphicalObjectFrame
import org.openxmlformats.schemas.presentationml.x2006.main.CTPicture
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import dev.kern.R
import dev.kern.i18n.uiText
import dev.kern.i18n.UiText

/**
 * Apache POI bridge for .pptx presentations (XSLF).
 * Extracts editable slides, text shapes, bounding boxes, and per-run character formatting.
 * Non-destructive round-trip serialization preserving unedited shapes, slides, and layouts.
 */
/**
 * English Metric Units per point. OOXML stores every offset and extent in EMU,
 * while the editor and the slide canvas both work in points.
 */
private const val EmuPerPoint = 12700f

private const val RelationshipNamespace = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

object PptDocument {

    data class RunStyle(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val sizePt: Float? = null,
        val colorHex: String? = null,
        /** For the preview only; a save leaves each run's typefaces as the file has them. */
        val fontFamily: String? = null,
    )

    /**
     * A stretch of text in one style. A newline in it ends a paragraph, unless
     * [lineBreak] says it only breaks the line and the paragraph goes on.
     */
    data class ShapeRun(
        val text: String,
        val style: RunStyle = RunStyle(),
        val lineBreak: Boolean = false,
    )

    /**
     * How a paragraph sits in its box. [alignment] is the OOXML token (l, ctr, r, just), or null
     * when nothing sets one; `l` and `r` are sides of the box, whichever way the text reads.
     */
    data class ParagraphLook(val alignment: String? = null, val rightToLeft: Boolean = false)

    data class ShapeBounds(val x: Float, val y: Float, val width: Float, val height: Float)

    /** How a surface is painted: a slide background or an autoshape's interior. */
    sealed interface Fill

    /** Six hex digits, or eight with alpha first, no hash. */
    data class SolidFill(val hex: String) : Fill

    data class GradientStop(val position: Float, val color: String)

    /** A linear gradient; [angleDegrees] is DrawingML's, 0 pointing right and 90 down. */
    data class GradientFill(val stops: List<GradientStop>, val angleDegrees: Float) : Fill

    /** An image covering the surface, cropped to it. */
    class PictureFill(val bytes: ByteArray, val fileName: String?) : Fill {
        override fun equals(other: Any?): Boolean =
            other is PictureFill && bytes.contentEquals(other.bytes) && fileName == other.fileName

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + (fileName?.hashCode() ?: 0)
    }

    /** A shape's border: colour as hex, width in points. */
    data class Outline(val colorHex: String, val width: Float)

    data class TextShapeModel(
        val shapeIndex: Int,
        val text: String,
        /** Never empty: a shape with no text has one empty run, in the style text typed there takes. */
        val runs: List<ShapeRun>,
        val bounds: ShapeBounds?,
        /**
         * The colour a run with no colour of its own is shown in: the shape's font
         * reference, the placeholder's list style, the master's text styles, or the
         * theme's text colour, whichever the hierarchy reaches first. Display only; it
         * is never written back, so the inheritance stays intact in the file.
         */
        val defaultColorHex: String? = null,
        /** The effective alignment of each paragraph as an OOXML token (l, ctr, r, just), or null. */
        val alignments: List<String?> = emptyList(),
        /** Whether each paragraph reads from right to left, inherited values included. */
        val rightToLeft: List<Boolean> = emptyList(),
        /** Where the text sits in the box, as the OOXML anchor token (t, ctr, b), or null. */
        val anchor: String? = null,
    )

    /**
     * The layouts a new slide can start from. [placeholderTexts] is the text of each
     * box the slide starts with, in shape order: the editor shows these boxes and the
     * writer creates them, so both read the one list.
     */
    enum class PresetLayout(val placeholderTexts: List<String>) {
        TITLE(listOf("Title", "Subtitle")),
        TITLE_AND_CONTENT(listOf("Title", "Content")),
        SECTION_HEADER(listOf("Section Header")),
        BLANK(emptyList()),
    }

    /**
     * Something on a slide that the editor draws but does not edit.
     *
     * Editable text keeps its own list with stable indices, because those indices are how
     * an edit is routed back to the right POI shape on save. Decorations carry no index
     * and are drawn underneath, so adding support for a new kind cannot disturb editing.
     */
    sealed interface SlideDecoration {
        val bounds: ShapeBounds?
    }

    /**
     * An embedded raster image.
     *
     * [fillsShape] separates the two ways an image reaches a slide. A placed picture is
     * framed to its own proportions and must not be cropped, so it is fitted. A shape's
     * fill is the shape's surface: PowerPoint scales it to cover and crops the overflow,
     * which is what `a:stretch` with negative `fillRect` insets describes. Fitting one of
     * those leaves the slide showing through around a full-bleed backdrop.
     */
    data class PictureDecoration(
        val bytes: ByteArray,
        val fileName: String?,
        override val bounds: ShapeBounds?,
        val fillsShape: Boolean = false,
    ) : SlideDecoration {
        override fun equals(other: Any?): Boolean {
            if (other !is PictureDecoration) return false
            return bytes.contentEquals(other.bytes) && fileName == other.fileName &&
                bounds == other.bounds && fillsShape == other.fillsShape
        }

        override fun hashCode(): Int {
            var result = bytes.contentHashCode()
            result = 31 * result + (fileName?.hashCode() ?: 0)
            result = 31 * result + (bounds?.hashCode() ?: 0)
            return 31 * result + fillsShape.hashCode()
        }
    }

    data class CellParagraph(val text: String, val look: ParagraphLook)

    /** A table: the paragraphs of each cell, in row order. */
    data class TableDecoration(
        val cells: List<List<List<CellParagraph>>>,
        override val bounds: ShapeBounds?,
        /** The first column is the rightmost one. */
        val rightToLeft: Boolean = false,
    ) : SlideDecoration {
        /** The plain text of each cell. */
        val rows: List<List<String>> get() = cells.map { row -> row.map { cell -> cell.joinToString("\n") { it.text } } }
    }

    /**
     * A preset autoshape, drawn as vector geometry: the boxes and arrows of a diagram.
     *
     * [preset] is the DrawingML preset name (`roundRect`, `rightArrow`, ...) and the
     * renderer decides whether it knows the outline; [adjustments] are the shape's own
     * `avLst` guides, keyed by name, in DrawingML's 1/100000 units. A null fill or
     * outline means the shape has none, after its own properties and its theme style
     * references have both been consulted. When the shape also carries text, that text
     * is a separate editable shape drawn on top.
     */
    data class GeometryDecoration(
        val preset: String,
        val fill: Fill?,
        val outline: Outline?,
        val adjustments: Map<String, Int>,
        override val bounds: ShapeBounds?,
    ) : SlideDecoration

    /**
     * A shape the editor cannot draw yet: a chart, SmartArt, an embedded object, or a
     * group. Drawn as a labelled outline in the right place, because a reader needs to
     * know something is there. Silently dropping it is what makes a deck look corrupted.
     */
    data class UnsupportedDecoration(
        val label: UiText,
        override val bounds: ShapeBounds?,
    ) : SlideDecoration

    data class SlideModel(
        val slideIndex: Int,
        val shapes: List<TextShapeModel>,
        val width: Float,
        val height: Float,
        /** The resolved background, or null for the plain white PowerPoint shows without one. */
        val background: Fill?,
        val decorations: List<SlideDecoration> = emptyList(),
        /** The theme's text colour on this slide, for text the editor adds. */
        val textColorHex: String? = null,
    )

    /**
     * slides[s] = the text of each text shape on slide s, in shape order. A deck with no
     * slides has none here and one blank slide, of the deck's size, in [slideModels].
     */
    data class Parsed(
        val slides: List<List<String>>,
        val slideModels: List<SlideModel> = emptyList(),
    )

    sealed interface SlideOp
    /** [look] is that of the text the slide starts with. */
    data class InsertSlide(
        val atIndex: Int,
        val layout: PresetLayout = PresetLayout.TITLE_AND_CONTENT,
        val look: ParagraphLook = ParagraphLook(),
    ) : SlideOp
    data class DeleteSlide(val slideIndex: Int) : SlideOp
    data class DuplicateSlide(val fromIndex: Int, val atIndex: Int) : SlideOp
    data class MoveSlide(val fromIndex: Int, val toIndex: Int) : SlideOp
    data class AddTextBox(val slideIndex: Int, val text: String, val look: ParagraphLook = ParagraphLook()) : SlideOp

    fun read(bytes: ByteArray): Parsed {
        XMLSlideShow(ByteArrayInputStream(bytes)).use { ppt ->
            val slidesText = ArrayList<List<String>>()
            val slideModels = ArrayList<SlideModel>()
            // ppt.pageSize would give this directly but returns java.awt.Dimension,
            // and Android ships no java.awt.geom. This typed accessor is equivalent
            // and drags in no AWT. A deck declaring no sldSz keeps the default below.
            var slideWidth = 960f
            var slideHeight = 540f
            ppt.ctPresentation?.sldSz?.let { size ->
                slideWidth = size.cx / EmuPerPoint
                slideHeight = size.cy / EmuPerPoint
            }

            for ((sIndex, slide) in ppt.slides.withIndex()) {
                val theme = PptTheme.of(slide)
                val textShapes = editableTextShapes(slide)
                val shapeTexts = ArrayList<String>()
                val shapeModels = ArrayList<TextShapeModel>()

                for ((shapeIdx, shape) in textShapes.withIndex()) {
                    val rawText = shape.text ?: ""
                    shapeTexts.add(rawText)

                    val bounds = boundsOf(shape)

                    val content = PptText.read(shape, theme)
                    val runs = collapse(content.runs).ifEmpty { listOf(ShapeRun("", content.opening)) }
                    shapeModels.add(
                        TextShapeModel(
                            shapeIndex = shapeIdx,
                            text = rawText,
                            runs = runs,
                            bounds = bounds,
                            defaultColorHex = defaultTextColorOf(shape, theme),
                            alignments = content.alignments,
                            rightToLeft = content.rightToLeft,
                            anchor = anchorTokenOf(shape),
                        ),
                    )
                }

                slidesText.add(shapeTexts)
                slideModels.add(
                    SlideModel(
                        slideIndex = sIndex,
                        shapes = shapeModels,
                        width = slideWidth,
                        height = slideHeight,
                        background = backgroundOf(slide, theme),
                        decorations = decorationsOf(slide, theme),
                        textColorHex = theme?.slotColor("tx1"),
                    ),
                )
            }

            return Parsed(
                slides = slidesText,
                slideModels = slideModels.ifEmpty { listOf(SlideModel(0, emptyList(), slideWidth, slideHeight, background = null)) },
            )
        }
    }

    /**
     * Writes edits back into the original presentation.
     */
    fun applyEditsAndSerialize(
        originalBytes: ByteArray,
        edits: Map<Pair<Int, Int>, String> = emptyMap(),
        slideOps: List<SlideOp> = emptyList(),
        richEdits: Map<Pair<Int, Int>, List<ShapeRun>> = emptyMap(),
        boundsEdits: Map<Pair<Int, Int>, ShapeBounds> = emptyMap(),
        /** Per paragraph alignment tokens for the shapes in [richEdits]. */
        alignEdits: Map<Pair<Int, Int>, List<String?>> = emptyMap(),
        /** Whether each paragraph of the shapes in [richEdits] reads from right to left; null leaves it. */
        directionEdits: Map<Pair<Int, Int>, List<Boolean?>> = emptyMap(),
        /** New positions for decorations, keyed by (slide, index in decorationsOf). */
        decorationBoundsEdits: Map<Pair<Int, Int>, ShapeBounds> = emptyMap(),
        /** New vertical anchors (t, ctr, b) for text shapes. */
        anchorEdits: Map<Pair<Int, Int>, String> = emptyMap(),
    ): ByteArray {
        var ppt = XMLSlideShow(ByteArrayInputStream(originalBytes))
        try {
            // 1. Apply structural slide operations
            for (op in slideOps) {
                when (op) {
                    is InsertSlide -> {
                        val newSlide = ppt.createSlide()
                        // createSlide appends; the editor inserted after the current slide,
                        // and later edits are addressed by that position.
                        if (op.atIndex in ppt.slides.indices) ppt.setSlideOrder(newSlide, op.atIndex)
                        for (text in op.layout.placeholderTexts) addTextBox(ppt, newSlide, text, op.look)
                    }
                    is DeleteSlide -> {
                        if (ppt.slides.size > 1 && op.slideIndex in ppt.slides.indices) {
                            ppt.removeSlide(op.slideIndex)
                        }
                    }
                    is DuplicateSlide -> {
                        if (op.fromIndex in ppt.slides.indices) {
                            val sourceSlide = ppt.slides[op.fromIndex]
                            val newSlide = ppt.createSlide(sourceSlide.slideLayout)
                            copySlideContent(sourceSlide, newSlide)
                            // createSlide appends; the duplicate belongs next to its source.
                            if (op.atIndex in ppt.slides.indices) {
                                ppt.setSlideOrder(newSlide, op.atIndex)
                            }
                        }
                    }
                    is MoveSlide -> {
                        if (op.fromIndex in ppt.slides.indices && op.toIndex in ppt.slides.indices) {
                            ppt.setSlideOrder(ppt.slides[op.fromIndex], op.toIndex)
                        }
                    }
                    is AddTextBox -> {
                        if (op.slideIndex in ppt.slides.indices) {
                            addTextBox(ppt, ppt.slides[op.slideIndex], op.text, op.look)
                        }
                    }
                }
            }

            // The XML of a duplicated slide or an added text box is right but POI's cached
            // shape list is stale (see copySlideContent and addTextBox), and POI's own
            // ways to keep it current crash on Android. Serialising and reopening rebuilds
            // every cache, so edits made on the new shapes before this save reach the file.
            if (slideOps.any { it is DuplicateSlide || it is InsertSlide || it is AddTextBox }) {
                val snapshot = ByteArrayOutputStream().use { out -> ppt.write(out); out.toByteArray() }
                ppt.close()
                ppt = XMLSlideShow(ByteArrayInputStream(snapshot))
            }

            // 2. Apply rich-text or plain-text edits to existing shapes
            val slides = ppt.slides
            // Found once, before any edit: whether a filled shape counts as text depends on
            // its having some, so clearing one would shift the shapes after it.
            val shapesOf = (richEdits.keys + boundsEdits.keys + anchorEdits.keys + edits.keys).map { it.first }.toSet()
                .filter { it in slides.indices }
                .associateWith { editableTextShapes(slides[it]) }
            fun textShape(key: Pair<Int, Int>): XSLFTextShape? = shapesOf[key.first]?.getOrNull(key.second)

            for ((key, runs) in richEdits) {
                val shape = textShape(key) ?: continue
                PptText.write(shape, runs, alignEdits[key].orEmpty(), directionEdits[key].orEmpty(), PptTheme.of(slides[key.first]))
            }

            for ((key, bounds) in boundsEdits) {
                setBounds(textShape(key) ?: continue, bounds)
            }

            for ((key, anchor) in anchorEdits) {
                val shape = textShape(key) ?: continue
                val body = (shape.xmlObject as? CTShape)?.txBody ?: continue
                (body.bodyPr ?: body.addNewBodyPr()).anchor = STTextAnchoringType.Enum.forString(anchor)
            }

            for ((key, bounds) in decorationBoundsEdits) {
                val (slideIndex, decorationIndex) = key
                if (slideIndex < 0 || slideIndex >= slides.size) continue
                val slide = slides[slideIndex]
                val shape = decorationEntries(slide, PptTheme.of(slide)).getOrNull(decorationIndex)?.first ?: continue
                setBoundsOfXml(shape.xmlObject, bounds)
            }

            for ((key, text) in edits) {
                if (richEdits.containsKey(key)) continue
                textShape(key)?.setText(text)
            }

            ByteArrayOutputStream().use { out ->
                ppt.write(out)
                return out.toByteArray()
            }
        } finally {
            ppt.close()
        }
    }

    /**
     * The text shapes of a slide, in the order the editor addresses them.
     *
     * Read and write both go through this, and they have to agree exactly: an edit is
     * routed back to POI by its index in this list, so a shape excluded on one side and
     * kept on the other would send the edit to the wrong shape.
     *
     * A shape that carries no text but does carry a fill is artwork rather than content:
     * the full-slide backdrop PowerPoint authors as an autoshape with a picture fill, or
     * the solid arrows of a diagram. XSLFAutoShape extends XSLFTextShape, so without this
     * each of them arrives as an empty text box, the backdrop covering the entire slide.
     * An empty shape with no fill stays editable, because that is an empty text box.
     */
    private fun editableTextShapes(slide: XSLFSlide): List<XSLFTextShape> =
        slide.shapes.filterIsInstance<XSLFTextShape>()
            .filterNot { it.text.isNullOrBlank() && isFilledArtwork(it) }

    private fun isFilledArtwork(shape: XSLFShape): Boolean =
        fillPictureOf(shape) != null ||
            geometryOf(shape, (shape.sheet as? XSLFSlide)?.let { PptTheme.of(it) })?.fill != null

    /**
     * The image a shape is filled with, resolved through the sheet's relationships.
     *
     * This is a separate path from XSLFPictureShape: a picture placed on a slide is a
     * p:pic, but a shape whose surface is an image is a p:sp whose spPr carries a
     * blipFill referencing the image by relationship id.
     */
    private fun fillPictureOf(shape: XSLFShape): PictureDecoration? {
        val spPr = when (val xml = shape.xmlObject) {
            is CTShape -> xml.spPr
            is CTConnector -> xml.spPr
            else -> null
        } ?: return null
        // A blip with no embed is an SVG carried only in an extension list, which has no
        // raster for BitmapFactory to decode.
        val embedId = spPr.blipFill?.blip?.embed?.takeIf { it.isNotBlank() } ?: return null
        val picture = shape.sheet?.getRelationById(embedId) as? XSLFPictureData ?: return null
        val bytes = picture.data?.takeIf { it.isNotEmpty() } ?: return null
        return PictureDecoration(bytes, picture.fileName, boundsOf(shape), fillsShape = true)
    }

    /**
     * The preset geometry and paint of an autoshape, or null when there is nothing to
     * draw: no preset, or neither a fill nor an outline once the shape's own properties
     * and its `p:style` references into the theme have both been read.
     *
     * The shape's own `spPr` wins over the style: an explicit fill, gradient or
     * `noFill` replaces the `fillRef`, and an `a:ln` that names a colour or `noFill`
     * replaces the `lnRef`. An `a:ln` that only sets a width keeps the referenced
     * colour, which is how PowerPoint writes "same outline, thicker".
     */
    private fun geometryOf(shape: XSLFShape, theme: PptTheme?): GeometryDecoration? {
        val xml = shape.xmlObject as? CTShape ?: return null
        val spPr = xml.spPr ?: return null
        val geom = spPr.prstGeom ?: return null
        val preset = geom.prst?.toString() ?: return null
        val style = xml.style

        val fill = when {
            spPr.noFill != null -> null
            spPr.solidFill != null || spPr.gradFill != null ->
                theme?.fillOf(spPr.solidFill, spPr.gradFill)
                    ?: spPr.solidFill?.srgbClr?.let { PptTheme.srgbColor(it) }?.let { SolidFill(it) }
            else -> style?.fillRef?.let { ref -> theme?.fillStyle(ref.idx, theme.refColor(ref.srgbClr, ref.schemeClr)) }
        }

        val line = spPr.ln
        val outline = when {
            line?.noFill != null -> null
            line?.solidFill != null -> {
                val color = theme?.colorOf(line.solidFill) ?: line.solidFill.srgbClr?.let { PptTheme.srgbColor(it) }
                color?.let { Outline(it, PptTheme.lineWidthOf(line)) }
            }
            else -> style?.lnRef
                ?.let { ref -> theme?.lineStyle(ref.idx, theme.refColor(ref.srgbClr, ref.schemeClr)) }
                ?.let { if (line != null && line.isSetW) it.copy(width = PptTheme.lineWidthOf(line)) else it }
        }
        if (fill == null && outline == null) return null

        val adjustments = geom.avLst?.gdList.orEmpty().mapNotNull { guide ->
            val name = guide.name ?: return@mapNotNull null
            // Adjust guides are always literal: "val 16667".
            val value = guide.fmla?.removePrefix("val ")?.trim()?.toIntOrNull() ?: return@mapNotNull null
            name to value
        }.toMap()
        val bounds = boundsOf(shape)
        return GeometryDecoration(preset, fill, outline, adjustments, bounds)
    }

    /**
     * The background PowerPoint paints behind [slide]: the slide's own `p:bg`, else its
     * layout's, else its master's. A `bgPr` carries the fill directly, a `bgRef` points
     * into the theme's background fill styles with its colour as the placeholder. An
     * image background is resolved against the sheet that declares it, because that is
     * where its relationship id is defined.
     */
    private fun backgroundOf(slide: XSLFSlide, theme: PptTheme?): Fill? {
        val sheets: List<XSLFSheet> = listOfNotNull(slide, slide.slideLayout, slide.slideMaster)
        for (sheet in sheets) {
            val bg = commonSlideDataOf(sheet)?.bg ?: continue
            bg.bgPr?.let { pr ->
                pr.blipFill?.blip?.embed?.takeIf { it.isNotBlank() }?.let { id ->
                    val picture = sheet.getRelationById(id) as? XSLFPictureData
                    picture?.data?.takeIf { it.isNotEmpty() }?.let { return PictureFill(it, picture.fileName) }
                }
                return theme?.fillOf(pr.solidFill, pr.gradFill)
                    ?: pr.solidFill?.srgbClr?.let { PptTheme.srgbColor(it) }?.let { SolidFill(it) }
            }
            bg.bgRef?.let { ref -> return theme?.fillStyle(ref.idx, theme.refColor(ref.srgbClr, ref.schemeClr)) }
            return null
        }
        return null
    }

    private fun commonSlideDataOf(sheet: XSLFSheet): CTCommonSlideData? = when (val xml = sheet.xmlObject) {
        is CTSlide -> xml.cSld
        is CTSlideLayout -> xml.cSld
        is CTSlideMaster -> xml.cSld
        else -> null
    }

    /**
     * The colour of text in [shape] that names no colour itself, walking the same
     * hierarchy PowerPoint does: the shape's font reference, the matching placeholder
     * on the layout and then the master, the master's text styles for the placeholder
     * kind, and finally the theme's text colour.
     */
    private fun defaultTextColorOf(shape: XSLFTextShape, theme: PptTheme?): String? {
        if (theme == null) return null
        val xml = shape.xmlObject as? CTShape
        xml?.style?.fontRef?.let { ref -> theme.refColor(ref.srgbClr, ref.schemeClr)?.let { return it } }
        val slot = shape.placeholder
        val layout = (shape.sheet as? XSLFSlide)?.slideLayout
        val master = layout?.slideMaster
        if (slot != null) {
            for (sheet in listOfNotNull(layout, master)) {
                val inherited = sheet.placeholders.firstOrNull { it.placeholder == slot } ?: continue
                val defRPr = (inherited.xmlObject as? CTShape)?.txBody?.lstStyle?.lvl1PPr?.defRPr
                theme.colorOf(defRPr?.solidFill)?.let { return it }
            }
        }
        val styles = master?.xmlObject?.txStyles
        val listStyle = when (slot) {
            null -> styles?.otherStyle
            Placeholder.TITLE, Placeholder.CENTERED_TITLE -> styles?.titleStyle
            Placeholder.BODY, Placeholder.CONTENT, Placeholder.SUBTITLE -> styles?.bodyStyle
            else -> styles?.otherStyle
        }
        theme.colorOf(listStyle?.lvl1PPr?.defRPr?.solidFill)?.let { return it }
        return theme.slotColor("tx1")
    }

    /**
     * Copies one slide's shape tree onto another, keeping images, tables, formatting and
     * positions. Rebuilding a slide from its text alone would keep the words and discard
     * everything else, which is silent data loss on the user's file.
     *
     * POI's importContent does exactly this and then walks the copied shapes through
     * XSLFShape.copy, which reads getAnchor and constructs java.awt.geom.Rectangle2D.
     * Android ships no java.awt.geom, so that path throws NoClassDefFoundError the moment
     * the slide holds a picture. Copying the XML and declaring the package relationships
     * it uses reaches the same result without constructing a shape object at all.
     *
     * POI's cached shape list for the target is not rebuilt here, because the only
     * method that rebuilds it is the one that crashes; applyEditsAndSerialize reopens
     * the document after the structural operations instead, which rebuilds it.
     */
    private fun copySlideContent(source: XSLFSlide, target: XSLFSlide) {
        target.xmlObject.cSld.spTree.set(source.xmlObject.cSld.spTree)
        // The background and colour map live beside the shape tree, not in it. Without
        // these a duplicate of a slide with its own gradient comes back in the master's.
        val sourceData = source.xmlObject.cSld
        if (sourceData.isSetBg) target.xmlObject.cSld.bg = sourceData.bg
        if (source.xmlObject.isSetClrMapOvr) target.xmlObject.clrMapOvr = source.xmlObject.clrMapOvr
        copyRelationships(target.xmlObject.cSld.domNode, source.packagePart, target.packagePart)
        copyNotes(source.packagePart, target.packagePart)
    }

    /**
     * Declares on [target] each relationship the copied XML under [root] refers to, such as
     * a picture's or a link's. The parts themselves are shared, not duplicated. An id that
     * [target] already uses for something else (its layout) is given a new one in the XML.
     */
    private fun copyRelationships(root: Node, source: PackagePart, target: PackagePart) {
        val newIds = HashMap<String, String>()
        fun newIdOf(id: String): String? = newIds[id] ?: source.getRelationship(id)?.let { rel ->
            val free = id.takeIf { target.getRelationship(it) == null }
            target.addRelationship(rel.targetURI, rel.targetMode, rel.relationshipType, free).id.also { newIds[id] = it }
        }
        fun walk(node: Node) {
            val attributes = node.attributes
            for (i in 0 until (attributes?.length ?: 0)) {
                val attribute = attributes.item(i)
                if (attribute.namespaceURI != RelationshipNamespace || attribute.nodeValue.isNullOrEmpty()) continue
                val id = newIdOf(attribute.nodeValue) ?: continue
                if (id != attribute.nodeValue) attribute.nodeValue = id
            }
            var child = node.firstChild
            while (child != null) {
                walk(child)
                child = child.nextSibling
            }
        }
        walk(root)
    }

    /**
     * Gives [target] its own copy of the speaker notes of [source]. A notes page names the
     * one slide it belongs to, so two slides cannot share it.
     */
    private fun copyNotes(source: PackagePart, target: PackagePart) {
        val notesType = XSLFRelation.NOTES.relation
        val notes = source.getRelationshipsByType(notesType).firstOrNull()?.let { source.getRelatedPart(it) } ?: return
        val pkg = target.`package`
        val name = generateSequence(1) { it + 1 }
            .map { PackagingURIHelper.createPartName(XSLFRelation.NOTES.getFileName(it)) }
            .first { !pkg.containPart(it) }
        val copy = pkg.createPart(name, notes.contentType)
        notes.inputStream.use { from -> copy.outputStream.use { to -> from.copyTo(to) } }
        for (rel in notes.relationships) {
            val uri = if (rel.relationshipType == XSLFRelation.SLIDE.relation) target.partName.uri else rel.targetURI
            copy.addRelationship(uri, rel.targetMode, rel.relationshipType, rel.id)
        }
        target.addRelationship(name, TargetMode.INTERNAL, notesType)
    }

    /**
     * Adds a text box holding [text] to [slide].
     *
     * POI's createTextBox gives the box a java.awt.geom.Rectangle2D anchor, and Android
     * ships no java.awt.geom, so the XML is written here. The editor places every box it
     * adds, which gives this one its geometry.
     */
    private fun addTextBox(ppt: XMLSlideShow, slide: XSLFSlide, text: String, look: ParagraphLook) {
        val tree = slide.xmlObject.cSld.spTree
        val id = highestShapeId(tree.domNode) + 1
        val box = tree.addNewSp()
        box.addNewNvSpPr().apply {
            addNewCNvPr().apply { this.id = id; name = "TextBox $id" }
            addNewCNvSpPr().txBox = true
            addNewNvPr()
        }
        box.addNewSpPr().apply {
            addNewPrstGeom().apply { prst = STShapeType.RECT; addNewAvLst() }
            addNewNoFill()
        }
        box.addNewTxBody().apply {
            addNewBodyPr()
            addNewLstStyle()
            addNewP().apply {
                // Left out where the deck's defaults already say it.
                val alignment = look.alignment?.let { STTextAlignType.Enum.forString(it) }
                if (alignment != null || look.rightToLeft || newTextIsRightToLeft(ppt, slide)) {
                    addNewPPr().apply {
                        if (alignment != null) algn = alignment
                        rtl = look.rightToLeft
                    }
                }
                addNewR().t = text
            }
        }
    }

    /** The highest shape id under [node], shapes inside groups included. */
    private fun highestShapeId(node: Node): Long {
        var highest = if (node.localName == "cNvPr") (node as Element).getAttribute("id").toLongOrNull() ?: 0L else 0L
        var child = node.firstChild
        while (child != null) {
            highest = maxOf(highest, highestShapeId(child))
            child = child.nextSibling
        }
        return highest
    }

    /** Whether a text box that states no direction reads from right to left in this deck. */
    private fun newTextIsRightToLeft(ppt: XMLSlideShow, slide: XSLFSlide): Boolean =
        listOfNotNull(ppt.ctPresentation?.defaultTextStyle, slide.slideMaster?.xmlObject?.txStyles?.otherStyle)
            .any { style -> style.lvl1PPr?.let { it.isSetRtl && it.rtl } ?: false }

    /**
     * Everything on a slide that is not editable text, in document order.
     *
     * A group is reported as unsupported rather than recursed into: its children carry
     * coordinates relative to the group's own child offset, so drawing them without
     * applying that transform would scatter them across the slide.
     */
    private fun decorationsOf(slide: XSLFSlide, theme: PptTheme?): List<SlideDecoration> =
        decorationEntries(slide, theme).map { it.second }

    /**
     * Each decoration with the POI shape it came from, in the order the editor indexes
     * them. Read and write share this so a moved decoration lands on its own shape.
     */
    private fun decorationEntries(slide: XSLFSlide, theme: PptTheme?): List<Pair<XSLFShape, SlideDecoration>> =
        slide.shapes.mapNotNull { shape -> decorationOf(shape, theme)?.let { shape to it } }

    private fun decorationOf(shape: XSLFShape, theme: PptTheme?): SlideDecoration? = when (shape) {
        is XSLFPictureShape -> shape.pictureData?.data
            ?.takeIf { it.isNotEmpty() }
            ?.let { PictureDecoration(it, shape.pictureData?.fileName, boundsOf(shape)) }

        is XSLFTable -> TableDecoration(
            cells = shape.rows.map { row ->
                row.cells.map { cell -> cell.textParagraphs.map { CellParagraph(it.text.orEmpty(), PptText.lookOf(it)) } }
            },
            bounds = boundsOf(shape),
            rightToLeft = shape.ctTable.tblPr?.let { it.isSetRtl && it.rtl } ?: false,
        )

        is XSLFGraphicFrame -> UnsupportedDecoration(uiText(R.string.ppt_unsupported_chart), boundsOf(shape))
        is XSLFGroupShape -> UnsupportedDecoration(uiText(R.string.ppt_unsupported_group), boundsOf(shape))
        // An autoshape: either its surface is an image, which is how a full-slide
        // backdrop is normally authored, or it is preset geometry with a fill or
        // outline of its own.
        else -> fillPictureOf(shape) ?: geometryOf(shape, theme)
    }

    /**
     * A shape's position in points, or null when nothing in the file declares one.
     *
     * Geometry sits on the shape when it was placed explicitly, and is inherited from
     * the slide layout's matching placeholder when it was not, which is the normal case
     * for the title and body of a deck built from a template. Reading only the first of
     * those leaves every inherited placeholder with no position at all. Pictures,
     * tables and charts fill placeholders too, so this serves every kind of shape.
     *
     * POI exposes the resolved rectangle as getAnchor(), but that returns
     * java.awt.geom.Rectangle2D and Android ships no java.awt.geom, so this reads the
     * typed OOXML accessors instead. Do not replace it with shape.anchor: it compiles
     * and then throws NoClassDefFoundError on a device.
     */
    private fun boundsOf(shape: XSLFShape): ShapeBounds? {
        boundsOfXml(shape.xmlObject)?.let { return it }
        val slot = shape.placeholderDetails?.placeholder ?: return null
        val layout = (shape.sheet as? XSLFSlide)?.slideLayout ?: return null
        val inherited = layout.shapes.firstOrNull { it.placeholderDetails?.placeholder == slot } ?: return null
        return boundsOfXml(inherited.xmlObject)
    }

    private fun boundsOfXml(xml: XmlObject): ShapeBounds? {
        // Each shape kind hangs its transform in a slightly different place, and a
        // graphic frame keeps xfrm directly rather than under spPr.
        val xfrm = when (xml) {
            is CTShape -> xml.spPr?.xfrm
            is CTPicture -> xml.spPr?.xfrm
            is CTConnector -> xml.spPr?.xfrm
            is CTGraphicalObjectFrame -> xml.xfrm
            else -> null
        } ?: return null
        val off = xfrm.off ?: return null
        val ext = xfrm.ext ?: return null
        val x = coordinateToPoints(off.x) ?: return null
        val y = coordinateToPoints(off.y) ?: return null
        return ShapeBounds(x, y, ext.cx / EmuPerPoint, ext.cy / EmuPerPoint)
    }

    /**
     * A drawing coordinate in points, or null if it cannot be read.
     *
     * ST_Coordinate is a union type, which is why the generated accessor hands back
     * Object rather than a number. PowerPoint writes plain EMU integers, but the schema
     * equally allows a universal measure such as "1in" or "2.5cm", and a file using one
     * would otherwise lose the position entirely.
     */
    private fun coordinateToPoints(value: Any?): Float? = when (value) {
        is Number -> value.toFloat() / EmuPerPoint
        is String -> measureToPoints(value)
        else -> null
    }

    private fun measureToPoints(raw: String): Float? {
        val text = raw.trim()
        text.toFloatOrNull()?.let { return it / EmuPerPoint }
        val match = Regex("""^(-?[0-9]*\.?[0-9]+)(mm|cm|in|pt|pc|pi)$""").find(text) ?: return null
        val n = match.groupValues[1].toFloatOrNull() ?: return null
        return when (match.groupValues[2]) {
            "pt" -> n
            "in" -> n * 72f
            "cm" -> n * 72f / 2.54f
            "mm" -> n * 72f / 25.4f
            else -> n * 12f // pc and pi are both picas
        }
    }

    /**
     * Writes a shape's position and size as its own transform. A placeholder that
     * inherited its geometry from the layout gets an explicit one, which is exactly
     * what PowerPoint does the moment such a shape is moved.
     */
    private fun setBounds(shape: XSLFTextShape, bounds: ShapeBounds) = setBoundsOfXml(shape.xmlObject, bounds)

    /** Writes a transform onto whichever shape kind [xml] is; a group is left alone. */
    private fun setBoundsOfXml(xml: XmlObject, bounds: ShapeBounds) {
        val xfrm = when (xml) {
            is CTShape -> (xml.spPr ?: xml.addNewSpPr()).let { it.xfrm ?: it.addNewXfrm() }
            is CTPicture -> (xml.spPr ?: xml.addNewSpPr()).let { it.xfrm ?: it.addNewXfrm() }
            is CTConnector -> (xml.spPr ?: xml.addNewSpPr()).let { it.xfrm ?: it.addNewXfrm() }
            is CTGraphicalObjectFrame -> xml.xfrm ?: xml.addNewXfrm()
            else -> return
        }
        val off = xfrm.off ?: xfrm.addNewOff()
        off.x = (bounds.x * EmuPerPoint).toLong()
        off.y = (bounds.y * EmuPerPoint).toLong()
        val ext = xfrm.ext ?: xfrm.addNewExt()
        ext.cx = (bounds.width * EmuPerPoint).toLong()
        ext.cy = (bounds.height * EmuPerPoint).toLong()
    }

    /** A shape's effective vertical anchor as its OOXML token, inherited values included. */
    private fun anchorTokenOf(shape: XSLFTextShape): String? = when (shape.verticalAlignment) {
        VerticalAlignment.TOP -> "t"
        VerticalAlignment.MIDDLE -> "ctr"
        VerticalAlignment.BOTTOM -> "b"
        VerticalAlignment.JUSTIFIED, VerticalAlignment.DISTRIBUTED -> "ctr"
        null -> null
    }

    private fun collapse(runs: List<ShapeRun>): List<ShapeRun> {
        val out = ArrayList<ShapeRun>()
        for (run in runs) {
            if (run.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.style == run.style && last.lineBreak == run.lineBreak) {
                out[out.lastIndex] = last.copy(text = last.text + run.text)
            } else {
                out.add(run)
            }
        }
        return out
    }
}
