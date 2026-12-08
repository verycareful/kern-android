package dev.kern.editors.word

import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * The WordprocessingML elements Kern reads and writes directly. Going through the DOM keeps
 * everything Kern does not model exactly where the file has it.
 */
internal object WordXml {

    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    /** The children `w:rPr` may hold, in the order the schema requires. */
    private val RUN_PROPERTY_ORDER = listOf(
        "rStyle", "rFonts", "b", "bCs", "i", "iCs", "caps", "smallCaps", "strike", "dstrike", "outline", "shadow",
        "emboss", "imprint", "noProof", "snapToGrid", "vanish", "webHidden", "color", "spacing", "w", "kern",
        "position", "sz", "szCs", "highlight", "u", "effect", "bdr", "shd", "fitText", "vertAlign", "rtl", "cs", "em",
        "lang", "eastAsianLayout", "specVanish", "oMath",
    )

    fun isWord(node: Node, name: String): Boolean = node.namespaceURI == W && node.localName == name

    fun elements(parent: Node): List<Element> {
        val out = ArrayList<Element>()
        var child = parent.firstChild
        while (child != null) {
            if (child is Element) out.add(child)
            child = child.nextSibling
        }
        return out
    }

    fun children(parent: Node, name: String): List<Element> = elements(parent).filter { isWord(it, name) }

    fun child(parent: Node, name: String): Element? = children(parent, name).firstOrNull()

    fun create(near: Node, name: String): Element = near.ownerDocument.createElementNS(W, "w:$name")

    fun attribute(element: Element, name: String): String? =
        if (element.hasAttributeNS(W, name)) element.getAttributeNS(W, name) else null

    fun setAttribute(element: Element, name: String, value: String) = element.setAttributeNS(W, "w:$name", value)

    fun removeAttribute(element: Element, name: String) = element.removeAttributeNS(W, name)

    fun insertAfter(node: Node, after: Node) {
        after.parentNode.insertBefore(node, after.nextSibling)
    }

    fun remove(node: Node) {
        node.parentNode?.removeChild(node)
    }

    /** The `w:rPr` of a run, created in its place as the first child when missing. */
    fun runProperties(run: Element): Element =
        child(run, "rPr") ?: create(run, "rPr").also { run.insertBefore(it, run.firstChild) }

    /** The property [name] of an `rPr`, created where the schema puts it when missing. */
    fun property(runProperties: Element, name: String): Element {
        child(runProperties, name)?.let { return it }
        val rank = RUN_PROPERTY_ORDER.indexOf(name)
        // What is not in the list (a tracked change, a later Word version's extension) stays after it.
        val next = elements(runProperties).firstOrNull { other ->
            val at = if (other.namespaceURI == W) RUN_PROPERTY_ORDER.indexOf(other.localName) else -1
            at < 0 || at > rank
        }
        return create(runProperties, name).also { runProperties.insertBefore(it, next) }
    }

    fun removeProperty(runProperties: Element, name: String) {
        child(runProperties, name)?.let(::remove)
    }

    /** An on/off property: present with no value is on, and `0`, `false` or `none` is off. */
    fun isOn(parent: Element?, name: String): Boolean {
        val element = parent?.let { child(it, name) } ?: return false
        return attribute(element, "val") !in setOf("0", "false", "off", "none")
    }

    /** Writes an on/off property. Off is written out, so it also overrides what a style turns on. */
    fun setOn(runProperties: Element, name: String, on: Boolean) {
        val element = property(runProperties, name)
        if (on) removeAttribute(element, "val") else setAttribute(element, "val", "0")
    }
}
