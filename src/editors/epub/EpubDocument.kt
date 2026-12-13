package dev.kern.editors.epub

import dev.kern.R
import dev.kern.i18n.HasUiText
import dev.kern.i18n.UiText
import dev.kern.i18n.logText
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * EPUB reader/editor. An EPUB is a ZIP whose `META-INF/container.xml` points at an
 * OPF package file; the OPF `<spine>` lists the XHTML chapters in reading order.
 *
 * Each chapter's block-level elements (h1-h6, p, li) are read as plain text tagged
 * with a coarse style. Saving re-opens the ORIGINAL zip, copies the content of every
 * entry except edited chapter files, and changes in those only the characters that
 * were edited (see [EpubText]).
 *
 * No Android/Compose dependencies, so it stays testable.
 */
object EpubDocument {

    /** Thrown for malformed or unsupported (DRM) EPUBs. */
    class EpubException(override val text: UiText) : Exception(text.logText()), HasUiText

    enum class Style { TITLE, HEADING1, HEADING2, BODY }

    /**
     * One editable block. [index] is its ordinal in the chapter's full block selection.
     * [rightToLeft] is the direction the book states for it, or null when its text decides.
     */
    data class Block(val text: String, val style: Style, val index: Int, val rightToLeft: Boolean? = null)

    /** [path] is the chapter's zip entry name (used when saving). */
    data class Chapter(val path: String, val title: String, val blocks: List<Block>)

    /** [pagesRightToLeft] is whether the next page is to the left, or null when the book does not say. */
    data class Parsed(val title: String, val chapters: List<Chapter>, val pagesRightToLeft: Boolean? = null)

    fun read(bytes: ByteArray): Parsed {
        val entries = readZip(bytes)
        if (isDrmProtected(entries)) {
            throw EpubException(uiText(R.string.epub_drm))
        }
        val opfPath = opfPath(entries)
        val opf = xml(entries[opfPath] ?: throw EpubException(uiText(R.string.epub_opf_missing, uiVerbatim(opfPath))))
        val title = opf.getElementsByTag("dc:title").firstOrNull()?.text()?.takeIf { it.isNotBlank() } ?: ""

        val paths = resolveSpinePaths(entries)
        if (paths.isEmpty()) throw EpubException(uiText(R.string.epub_no_chapters))
        val titles = runCatching { tocTitles(entries, opfPath, opf) }.getOrDefault(emptyMap())

        val chapters = paths.mapIndexed { i, path ->
            val blocks = runCatching { parseBlocks(entries[path] ?: ByteArray(0)) }.getOrDefault(emptyList())
            Chapter(path, titles[path].orEmpty(), blocks)
        }
        val pages = opf.selectFirst("spine")?.attr("page-progression-direction")
        return Parsed(title, chapters, EpubText.directionOf(pages.orEmpty()))
    }

    /**
     * Applies [edits] (keyed by chapter index -> block index -> new text) onto the
     * original EPUB and returns the new zip bytes. Untouched entries are preserved
     * exactly; `mimetype` is rewritten first and STORED as the spec requires.
     */
    fun applyEditsAndSerialize(originalBytes: ByteArray, edits: Map<Pair<Int, Int>, String>): ByteArray {
        val entries = readZip(originalBytes)
        if (edits.isNotEmpty()) {
            val paths = resolveSpinePaths(entries)
            val byChapter = edits.entries.groupBy({ it.key.first }, { it.key.second to it.value })
            for ((chapterIndex, blockEdits) in byChapter) {
                val path = paths.getOrNull(chapterIndex) ?: continue
                val original = entries[path] ?: continue
                entries[path] = applyChapterEdits(path, original, blockEdits.toMap())
            }
        }
        return writeZip(entries)
    }

    // --- parsing ---------------------------------------------------------------

    private fun parseBlocks(xhtml: ByteArray): List<Block> {
        val chapter = EpubText.of(xhtml)
        val directions = chapter.directions()
        return chapter.read().mapIndexedNotNull { i, (tag, text) ->
            if (text.isEmpty()) null else Block(text, styleFor(tag), i, directions[i])
        }
    }

    private fun applyChapterEdits(path: String, xhtml: ByteArray, blockEdits: Map<Int, String>): ByteArray {
        if (!EpubText.isLossless(xhtml)) {
            throw EpubException(uiText(R.string.epub_not_saved_encoding, uiVerbatim(path)))
        }
        return EpubText.of(xhtml).write(blockEdits)
            ?: throw EpubException(uiText(R.string.epub_not_saved_markup, uiVerbatim(path)))
    }

    private fun styleFor(tag: String): Style = when (tag) {
        "h1" -> Style.TITLE
        "h2" -> Style.HEADING1
        "h3" -> Style.HEADING2
        else -> Style.BODY // h4-h6, p, li
    }

    /** Ordered list of chapter zip entry paths from the OPF spine. */
    private fun resolveSpinePaths(entries: Map<String, ByteArray>): List<String> {
        val opfPath = opfPath(entries)
        val opfDir = opfPath.substringBeforeLast('/', "")
        val opf = xml(entries[opfPath] ?: throw EpubException(uiText(R.string.epub_opf_missing, uiVerbatim(opfPath))))

        val idToHref = HashMap<String, String>()
        for (item in opf.select("manifest > item")) {
            val id = item.attr("id")
            val href = item.attr("href")
            if (id.isNotBlank() && href.isNotBlank()) idToHref[id] = href
        }
        val paths = ArrayList<String>()
        for (itemref in opf.select("spine > itemref")) {
            val href = idToHref[itemref.attr("idref")] ?: continue
            val resolved = resolvePath(opfDir, href)
            if (entries.containsKey(resolved)) paths.add(resolved)
        }
        return paths
    }

    /** Best-effort map of chapter zip path -> TOC label (EPUB3 nav, then EPUB2 NCX). */
    private fun tocTitles(entries: Map<String, ByteArray>, opfPath: String, opf: Document): Map<String, String> {
        val opfDir = opfPath.substringBeforeLast('/', "")

        val navItem = opf.select("manifest > item")
            .firstOrNull { it.attr("properties").split(" ").contains("nav") }
        if (navItem != null) {
            val navPath = resolvePath(opfDir, navItem.attr("href"))
            entries[navPath]?.let { bytes ->
                val navDir = navPath.substringBeforeLast('/', "")
                val nav = Jsoup.parse(String(bytes, Charsets.UTF_8))
                val map = LinkedHashMap<String, String>()
                for (a in nav.select("nav a[href]")) {
                    val label = a.text().trim()
                    if (label.isEmpty()) continue
                    map.putIfAbsent(resolvePath(navDir, a.attr("href")), label)
                }
                if (map.isNotEmpty()) return map
            }
        }

        val ncxItem = opf.select("manifest > item")
            .firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" }
        if (ncxItem != null) {
            val ncxPath = resolvePath(opfDir, ncxItem.attr("href"))
            entries[ncxPath]?.let { bytes ->
                val ncxDir = ncxPath.substringBeforeLast('/', "")
                val ncx = xml(bytes)
                val map = LinkedHashMap<String, String>()
                for (np in ncx.select("navpoint")) {
                    val label = np.select("navlabel > text").firstOrNull()?.text()?.trim() ?: continue
                    val src = np.select("content").firstOrNull()?.attr("src") ?: continue
                    if (label.isEmpty() || src.isEmpty()) continue
                    map.putIfAbsent(resolvePath(ncxDir, src), label)
                }
                return map
            }
        }
        return emptyMap()
    }

    private fun opfPath(entries: Map<String, ByteArray>): String {
        val container = entries["META-INF/container.xml"]
            ?: throw EpubException(uiText(R.string.epub_container_missing))
        val rootfile = xml(container).select("rootfile").firstOrNull()
            ?: throw EpubException(uiText(R.string.epub_no_rootfile))
        return rootfile.attr("full-path").takeIf { it.isNotBlank() }
            ?: throw EpubException(uiText(R.string.epub_rootfile_no_path))
    }

    /** Adobe-style DRM; a lone encryption.xml that only obfuscates fonts is allowed. */
    private fun isDrmProtected(entries: Map<String, ByteArray>): Boolean {
        if (entries.containsKey("META-INF/rights.xml")) return true
        val enc = entries["META-INF/encryption.xml"] ?: return false
        val s = String(enc, Charsets.UTF_8)
        val fontOnly = s.contains("embedding") || s.contains("adobe.com/pdf/enc")
        return !fontOnly
    }

    // --- path helpers ----------------------------------------------------------

    /** Resolves an OPF/TOC href (relative, possibly percent-encoded, with fragment) to a zip entry name. */
    private fun resolvePath(baseDir: String, href: String): String {
        val clean = href.substringBefore('#')
        val decoded = runCatching { URLDecoder.decode(clean, "UTF-8") }.getOrDefault(clean)
        val combined = if (baseDir.isEmpty()) decoded else "$baseDir/$decoded"
        val parts = ArrayList<String>()
        for (seg in combined.split('/')) {
            when (seg) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun xml(bytes: ByteArray): Document =
        Jsoup.parse(String(bytes, Charsets.UTF_8), "", Parser.xmlParser())

    // --- zip i/o ---------------------------------------------------------------

    private fun readZip(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) map[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        if (map.isEmpty()) throw EpubException(uiText(R.string.epub_not_valid))
        return map
    }

    private fun writeZip(entries: LinkedHashMap<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            // The EPUB spec requires `mimetype` to be the first entry and STORED.
            entries["mimetype"]?.let { mt ->
                val e = ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mt.size.toLong()
                    compressedSize = mt.size.toLong()
                    crc = CRC32().apply { update(mt) }.value
                }
                zos.putNextEntry(e)
                zos.write(mt)
                zos.closeEntry()
            }
            for ((name, data) in entries) {
                if (name == "mimetype") continue
                zos.putNextEntry(ZipEntry(name).apply { method = ZipEntry.DEFLATED })
                zos.write(data)
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
