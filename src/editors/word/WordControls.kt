package dev.kern.editors.word

import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * The content controls (`w:sdt`) in and around the rows and cells of a table. A control can wrap
 * rows, cells, the paragraphs of a cell or some of their runs, and controls nest.
 */
internal object WordControls {

    private val CONTENT_LOCKS = setOf("contentLocked", "sdtContentLocked")
    private val CONTROL_LOCKS = setOf("sdtLocked", "sdtContentLocked")

    /** The id Word gives the style of placeholder text in English, and the name it has in every language. */
    private const val PLACEHOLDER_ID = "PlaceholderText"
    private const val PLACEHOLDER_NAME = "Placeholder Text"

    /** The [name] elements of [parent], those inside content controls included, in reading order. */
    fun within(parent: Element, name: String): List<Element> = WordXml.elements(parent).flatMap { child ->
        when {
            WordXml.isWord(child, name) -> listOf(child)
            WordXml.isWord(child, "sdt") -> contentOf(child)?.let { within(it, name) }.orEmpty()
            else -> emptyList()
        }
    }

    /** The controls between [element] and [top], innermost first. */
    fun around(element: Element, top: Element): List<Element> = generateSequence(element.parentNode) { it.parentNode }
        .takeWhile { it != top }
        .filterIsInstance<Element>()
        .filter { WordXml.isWord(it, "sdt") }
        .toList()

    /** Every control inside [element], outer before inner; [nestedTables] adds those of tables in it. */
    fun inside(element: Element, nestedTables: Boolean): List<Element> = WordXml.elements(element).flatMap { child ->
        when {
            !nestedTables && WordXml.isWord(child, "tbl") -> emptyList()
            WordXml.isWord(child, "sdt") -> listOf(child) + inside(child, nestedTables)
            else -> inside(child, nestedTables)
        }
    }

    /** `contentLocked`: what the control holds stays as it is. */
    fun keepsContent(control: Element): Boolean = lockOf(control) in CONTENT_LOCKS

    /** `sdtLocked`: the control itself cannot be removed. */
    fun keepsItself(control: Element): Boolean = lockOf(control) in CONTROL_LOCKS

    /**
     * Whether typing into the control would change what the file protects: locked content, a value
     * that Word takes from a data part of the file, or a checkbox, whose state is kept apart from
     * the character that shows it.
     */
    fun isReadOnly(control: Element): Boolean = keepsContent(control) || isBound(control) || declares(control, "checkbox")

    fun isBound(control: Element): Boolean = declares(control, "dataBinding")

    fun isRepeatingSection(control: Element): Boolean = declares(control, "repeatingSection")

    fun isRepeatingItem(control: Element): Boolean = declares(control, "repeatingSectionItem")

    /**
     * The repeating section item a row added between [previous] and [next] repeats, or null where
     * the row is an ordinary one, as it is between two rows of one item.
     */
    fun itemToRepeat(previous: Element?, next: Element?, container: Element): Element? {
        val reference = previous ?: next ?: return null
        val item = around(reference, container).firstOrNull(::isRepeatingItem) ?: return null
        return item.takeUnless { previous != null && next != null && item in around(next, container) }
    }

    /** A new item with the properties of [item], an id of its own, holding [row]. */
    fun itemHolding(item: Element, row: Element): Element {
        val control = WordXml.create(item, "sdt")
        for (name in listOf("sdtPr", "sdtEndPr")) WordXml.child(item, name)?.let { control.appendChild(it.cloneNode(true)) }
        property(control, "id")?.let { WordXml.setAttribute(it, "val", unusedId(item).toString()) }
        val content = WordXml.create(item, "sdtContent")
        control.appendChild(content)
        content.appendChild(row)
        return control
    }

    /** Removes [element] and every control around it, below [container], that is left with no [name]. */
    fun removeWithEmptied(element: Element, container: Element, name: String) {
        var parent = element.parentNode as Element
        parent.removeChild(element)
        while (parent != container && WordXml.isWord(parent, "sdtContent") && within(parent, name).isEmpty()) {
            val control = parent.parentNode as Element
            parent = control.parentNode as Element
            dissolve(control)
        }
    }

    /**
     * Runs [change], which retypes [cell], then brings its controls in line: one whose placeholder
     * was typed over shows ordinary text, and one whose paragraphs were all joined away goes,
     * unless it cannot be removed, in which case it keeps an empty paragraph.
     */
    fun retype(cell: Element, table: Element, placeholderStyles: Set<String>, change: () -> Unit) {
        val controls = inside(cell, nestedTables = false)
        val holdingParagraphs = controls.filter { control -> contentOf(control)?.let { within(it, "p") }.orEmpty().isNotEmpty() }
        val placeholders = (around(cell, table) + controls)
            .filter { property(it, "showingPlcHdr") != null }
            .associateWith(::textOf)
        change()
        for ((control, before) in placeholders) {
            if (textOf(control) == before) continue
            property(control, "showingPlcHdr")?.let(WordXml::remove)
            contentOf(control)?.let { removePlaceholderStyle(it, placeholderStyles) }
        }
        for (control in holdingParagraphs.asReversed()) {
            val content = contentOf(control) ?: continue
            if (within(content, "p").isNotEmpty() || within(content, "tbl").isNotEmpty()) continue
            if (keepsItself(control)) content.appendChild(WordXml.create(content, "p")) else dissolve(control)
        }
    }

    /** The ids under which [styles], the document's `w:styles`, may hold the style of placeholder text. */
    fun placeholderStyles(styles: Element?): Set<String> = setOf(PLACEHOLDER_ID) + styles
        ?.let { WordXml.children(it, "style") }
        .orEmpty()
        .filter { style ->
            WordXml.child(style, "name")?.let { WordXml.attribute(it, "val") }.equals(PLACEHOLDER_NAME, ignoreCase = true)
        }
        .mapNotNull { WordXml.attribute(it, "styleId") }

    fun removePlaceholderStyle(element: Element, placeholderStyles: Set<String>) {
        for (child in WordXml.elements(element)) {
            if (WordXml.isWord(child, "rStyle") && WordXml.attribute(child, "val") in placeholderStyles) {
                element.removeChild(child)
            } else {
                removePlaceholderStyle(child, placeholderStyles)
            }
        }
    }

    private fun contentOf(control: Element): Element? = WordXml.child(control, "sdtContent")

    private fun property(control: Element, name: String): Element? =
        WordXml.child(control, "sdtPr")?.let { WordXml.child(it, name) }

    /** Whether `w:sdtPr` has [name], which Word declares in the namespace of the version that added it. */
    private fun declares(control: Element, name: String): Boolean =
        WordXml.child(control, "sdtPr")?.let { properties -> WordXml.elements(properties).any { it.localName == name } } == true

    private fun lockOf(control: Element): String? = property(control, "lock")?.let { WordXml.attribute(it, "val") }

    private fun textOf(control: Element): String {
        val texts = control.getElementsByTagNameNS(control.namespaceURI, "t")
        return (0 until texts.length).joinToString("") { texts.item(it).firstChild?.nodeValue.orEmpty() }
    }

    /** Takes [control] out, leaving whatever else it holds (range markers) where it stood. */
    private fun dissolve(control: Element) {
        val parent: Node = control.parentNode
        contentOf(control)?.let { content -> for (child in WordXml.elements(content)) parent.insertBefore(child, control) }
        parent.removeChild(control)
    }

    private fun unusedId(near: Element): Int {
        val ids = near.ownerDocument.getElementsByTagNameNS(near.namespaceURI, "id")
        val used = (0 until ids.length).mapNotNullTo(HashSet()) { WordXml.attribute(ids.item(it) as Element, "val")?.toIntOrNull() }
        return generateSequence(1) { it + 1 }.first { it !in used }
    }
}
