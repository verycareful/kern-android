package dev.kern.editors.epub

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

/** A block reads in the direction of the nearest `dir` around it; with none, or `auto`, its text decides. */
class EpubDirectionTest {

    private fun book(html: String, spine: String = ""): ByteArray {
        val entries = mapOf(
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>""",
            "content.opf" to """<package><manifest><item id="c" href="c.xhtml"/></manifest><spine $spine><itemref idref="c"/></spine></package>""",
            "c.xhtml" to html,
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun directions(html: String) = EpubDocument.read(book(html)).chapters[0].blocks.map { it.rightToLeft }

    @Test
    fun aBlock_readsInTheDirectionOfTheNearestDir() {
        assertEquals(
            listOf(true, false, null, true),
            directions("""<html dir="rtl"><body><p>a</p><p dir="ltr">b</p><div dir="auto"><p>c</p></div><div dir="bad"><p>d</p></div></body></html>"""),
        )
    }

    @Test
    fun theBodysDir_countsBeforeTheRoots_andCaseDoesNotMatter() {
        assertEquals(listOf(true), directions("""<html dir="ltr"><body dir="RTL"><p>a</p></body></html>"""))
    }

    @Test
    fun withNoDir_theTextDecides() {
        assertEquals(listOf<Boolean?>(null), directions("<html><body><p>a</p></body></html>"))
    }

    @Test
    fun aDirInsideABlock_isNotTheBlocks() {
        assertEquals(listOf<Boolean?>(null), directions("""<html><body><p>a <span dir="rtl">b</span></p></body></html>"""))
    }

    @Test
    fun theSpine_saysWhichWayThePagesTurn() {
        fun turned(spine: String) = EpubDocument.read(book("<html><body><p>a</p></body></html>", spine)).pagesRightToLeft
        assertEquals(true, turned("""page-progression-direction="rtl""""))
        assertEquals(false, turned("""page-progression-direction="ltr""""))
        assertEquals(null, turned("""page-progression-direction="default""""))
        assertEquals(null, turned(""))
    }
}
