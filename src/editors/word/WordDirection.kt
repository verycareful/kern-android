package dev.kern.editors.word

import org.w3c.dom.Element

/**
 * Which way the paragraphs and tables of a document read. `w:bidi` and `w:bidiVisual` are looked up
 * as Word does: on the element, then in its style and the styles that one is based on, then in the
 * document's defaults. Nothing anywhere means left to right.
 *
 * [styles] is the document's `w:styles`, or null when it has none.
 */
internal class WordDirection(private val styles: Element?) {

    private val byId: Map<String, Element> = styles?.let { WordXml.children(it, "style") }.orEmpty()
        .mapNotNull { style -> WordXml.attribute(style, "styleId")?.let { it to style } }
        .toMap()

    private val defaultParagraphStyle: Element? = defaultStyle("paragraph")
    private val defaultTableStyle: Element? = defaultStyle("table")

    private val documentDefault: Boolean? = styles
        ?.let { WordXml.child(it, "docDefaults") }
        ?.let { WordXml.child(it, "pPrDefault") }
        ?.let { stated(it, "pPr", "bidi") }

    /** [table] is the table the paragraph is in: its style can also set the direction of its text. */
    fun isParagraphRightToLeft(paragraph: Element, table: Element? = null): Boolean =
        stated(paragraph, "pPr", "bidi")
            ?: inherited(styleOf(paragraph, "pPr", "pStyle") ?: defaultParagraphStyle, "pPr", "bidi")
            ?: table?.let { inherited(tableStyleOf(it), "pPr", "bidi") }
            ?: documentDefault
            ?: false

    fun isTableRightToLeft(table: Element): Boolean =
        stated(table, "tblPr", "bidiVisual") ?: inherited(tableStyleOf(table), "tblPr", "bidiVisual") ?: false

    private fun tableStyleOf(table: Element): Element? = styleOf(table, "tblPr", "tblStyle") ?: defaultTableStyle

    private fun styleOf(element: Element, properties: String, reference: String): Element? =
        WordXml.child(element, properties)?.let { WordXml.child(it, reference) }?.let { WordXml.attribute(it, "val") }?.let(byId::get)

    private fun inherited(style: Element?, properties: String, name: String): Boolean? {
        // A damaged file can have styles based on each other in a circle.
        val seen = HashSet<Element>()
        var at = style
        while (at != null && seen.add(at)) {
            stated(at, properties, name)?.let { return it }
            at = WordXml.child(at, "basedOn")?.let { WordXml.attribute(it, "val") }?.let(byId::get)
        }
        return null
    }

    /** What [element] itself says, or null when it says nothing. */
    private fun stated(element: Element, properties: String, name: String): Boolean? {
        val parent = WordXml.child(element, properties) ?: return null
        return if (WordXml.child(parent, name) == null) null else WordXml.isOn(parent, name)
    }

    private fun defaultStyle(type: String): Element? = styles?.let { WordXml.children(it, "style") }?.lastOrNull {
        WordXml.attribute(it, "type") == type && WordXml.attribute(it, "default") in setOf("1", "true", "on")
    }
}
