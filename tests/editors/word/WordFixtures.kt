package dev.kern.editors.word

import org.apache.poi.xwpf.usermodel.XWPFDocument
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The parts of a saved file, by name. */
internal fun entries(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
    val map = LinkedHashMap<String, ByteArray>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            map[entry.name] = zip.readBytes()
        }
    }
    return map
}

/** A .docx whose body is exactly [body]. */
internal fun docx(body: String, base: XWPFDocument.() -> Unit = {}): ByteArray {
    val parts = entries(ByteArrayOutputStream().also { o -> XWPFDocument().use { it.base(); it.write(o) } }.toByteArray())
    parts["word/document.xml"] = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
        "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
        "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" " +
        "xmlns:w14=\"http://schemas.microsoft.com/office/word/2010/wordml\" " +
        "xmlns:w15=\"http://schemas.microsoft.com/office/word/2012/wordml\">" +
        "<w:body>$body</w:body></w:document>").toByteArray()
    return ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, data) in parts) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
            }
        }
    }.toByteArray()
}

/** The inside of the saved `w:body`. */
internal fun body(bytes: ByteArray): String =
    String(entries(bytes).getValue("word/document.xml")).substringAfter("<w:body>").substringBefore("</w:body>")

internal fun para(text: String) = "<w:p><w:r><w:t>$text</w:t></w:r></w:p>"

internal fun cell(inner: String, properties: String = "") = "<w:tc>$properties$inner</w:tc>"

/** The first block of [bytes], which is a table. */
internal fun table(bytes: ByteArray) = WordDocument.read(bytes).blocks[0] as WordDocument.TableBlock

/** [bytes] saved after [change] to its first block, a table. */
internal fun saveTable(bytes: ByteArray, change: (WordDocument.TableEdit) -> WordDocument.TableEdit): ByteArray =
    WordDocument.applyEditsAndSerialize(bytes, tableEdits = mapOf(0 to change(WordDocument.TableEdit.of(table(bytes).rows))))
