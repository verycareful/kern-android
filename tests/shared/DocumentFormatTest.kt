package dev.kern.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Routing logic that the browser and "Open with" handler depend on. */
class DocumentFormatTest {

    private companion object {
        /** The type of an .xls file, which some apps also give a .csv file. */
        const val EXCEL_97 = "application/vnd.ms-excel"
    }

    @Test
    fun fromExtension_maps_known_extensions() {
        assertEquals(DocumentFormat.CSV, DocumentFormat.fromExtension("csv"))
        assertEquals(DocumentFormat.EXCEL, DocumentFormat.fromExtension("xlsx"))
        assertEquals(DocumentFormat.WORD, DocumentFormat.fromExtension("docx"))
        assertEquals(DocumentFormat.POWERPOINT, DocumentFormat.fromExtension("pptx"))
        assertEquals(DocumentFormat.PDF, DocumentFormat.fromExtension("pdf"))
        assertEquals(DocumentFormat.EPUB, DocumentFormat.fromExtension("epub"))
        for (ext in listOf("md", "markdown", "mdown", "mkd", "mkdn", "mdwn", "mdx")) {
            assertEquals(ext, DocumentFormat.MARKDOWN, DocumentFormat.fromExtension(ext))
        }
        for (ext in listOf("txt", "text", "rst", "org")) {
            assertEquals(ext, DocumentFormat.TEXT, DocumentFormat.fromExtension(ext))
        }
    }

    @Test
    fun codeAndConfigFiles_openAsText_byNameOrByType() {
        for (ext in listOf("json", "toml", "yaml", "yml", "xml", "py", "kt", "rs", "js", "ts", "sh", "html", "c", "go")) {
            assertEquals(ext, DocumentFormat.TEXT, DocumentFormat.fromExtension(ext))
        }
        for (mime in listOf("application/json", "application/xml", "text/xml", "application/yaml", "text/x-python")) {
            assertEquals(mime, DocumentFormat.TEXT, DocumentFormat.fromMimeType(mime))
        }
        // A file manager that knows no type for a source file still names it.
        assertEquals(DocumentFormat.TEXT, DocumentFormat.resolve("application/octet-stream", "main.rs"))
        assertEquals(DocumentFormat.TEXT, DocumentFormat.resolve(null, "data.json"))
        // A known format keeps its own editor.
        assertEquals(DocumentFormat.CSV, DocumentFormat.resolve("text/plain", "table.csv"))
        assertEquals(DocumentFormat.MARKDOWN, DocumentFormat.resolve("text/plain", "notes.md"))
    }

    @Test
    fun noExtension_belongsToTwoFormats() {
        val all = DocumentFormat.entries.flatMap { it.extensions }
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun fromExtension_ignores_case_and_leading_dot() {
        assertEquals(DocumentFormat.PDF, DocumentFormat.fromExtension("PDF"))
        assertEquals(DocumentFormat.PDF, DocumentFormat.fromExtension(".pdf"))
        assertEquals(DocumentFormat.EXCEL, DocumentFormat.fromExtension(".XLSX"))
    }

    @Test
    fun fromExtension_returns_null_for_unknown() {
        assertNull(DocumentFormat.fromExtension("zip"))
        assertNull(DocumentFormat.fromExtension(""))
    }

    @Test
    fun fromMimeType_maps_known_types() {
        assertEquals(DocumentFormat.PDF, DocumentFormat.fromMimeType("application/pdf"))
        assertEquals(DocumentFormat.CSV, DocumentFormat.fromMimeType("text/csv"))
        assertEquals(DocumentFormat.EPUB, DocumentFormat.fromMimeType("application/epub+zip"))
        assertEquals(
            DocumentFormat.EXCEL,
            DocumentFormat.fromMimeType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
        )
    }

    @Test
    fun fromMimeType_maps_text_types() {
        assertEquals(DocumentFormat.MARKDOWN, DocumentFormat.fromMimeType("text/markdown"))
        assertEquals(DocumentFormat.MARKDOWN, DocumentFormat.fromMimeType("text/x-markdown"))
        assertEquals(DocumentFormat.TEXT, DocumentFormat.fromMimeType("text/plain"))
        assertEquals(DocumentFormat.TEXT, DocumentFormat.fromMimeType("text/x-rst"))
    }

    @Test
    fun resolve_prefers_the_file_name_over_plain_text() {
        assertEquals(DocumentFormat.MARKDOWN, DocumentFormat.resolve("text/plain", "README.md"))
        assertEquals(DocumentFormat.TEXT, DocumentFormat.resolve("text/plain", "notes.txt"))
        assertEquals(DocumentFormat.TEXT, DocumentFormat.resolve("text/plain", "document/1234"))
    }

    @Test
    fun resolve_keeps_a_specific_mime_type_and_falls_back_to_the_name() {
        assertEquals(DocumentFormat.PDF, DocumentFormat.resolve("application/pdf", "scan.md"))
        assertEquals(DocumentFormat.MARKDOWN, DocumentFormat.resolve(null, "primary:Download/notes.md"))
        assertEquals(DocumentFormat.MARKDOWN, DocumentFormat.resolve("application/octet-stream", "notes.markdown"))
        assertNull(DocumentFormat.resolve("application/octet-stream", "archive.zip"))
        assertNull(DocumentFormat.resolve(null, null))
    }

    @Test
    fun every_kind_of_presentation_the_engine_opens_is_claimed() {
        val kinds = mapOf(
            "pptm" to "application/vnd.ms-powerpoint.presentation.macroEnabled.12",
            "ppsx" to "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
            "ppsm" to "application/vnd.ms-powerpoint.slideshow.macroEnabled.12",
            "potx" to "application/vnd.openxmlformats-officedocument.presentationml.template",
            "potm" to "application/vnd.ms-powerpoint.template.macroEnabled.12",
            "ppt" to "application/vnd.ms-powerpoint",
        )
        for ((extension, mime) in kinds) {
            assertEquals(extension, DocumentFormat.POWERPOINT, DocumentFormat.resolve(mime, "1234"))
            assertEquals(extension, DocumentFormat.POWERPOINT, DocumentFormat.resolve(null, "talk.$extension"))
        }
        for (extension in listOf("pps", "pot")) {
            assertEquals(extension, DocumentFormat.POWERPOINT, DocumentFormat.fromExtension(extension))
        }
        assertFalse(DocumentFormat.isOldOffice("application/vnd.ms-powerpoint", "talk.ppt"))
    }

    @Test
    fun a_csv_labelled_as_excel_opens_as_csv() {
        assertEquals(DocumentFormat.CSV, DocumentFormat.resolve(EXCEL_97, "table.csv"))
        assertFalse(DocumentFormat.isOldOffice(EXCEL_97, "table.csv"))
    }

    @Test
    fun the_older_office_formats_belong_to_no_editor() {
        val old = listOf("report.doc" to "application/msword", "sheet.XLS" to EXCEL_97)
        for ((name, mime) in old) {
            assertNull(name, DocumentFormat.resolve(mime, name))
            assertNull(name, DocumentFormat.resolve(null, name))
            assertNull(mime, DocumentFormat.fromMimeType(mime))
            assertTrue(name, DocumentFormat.isOldOffice(mime, name))
            assertTrue(name, DocumentFormat.isOldOffice(null, name))
            // A content address that carries no name still says the type.
            assertTrue(mime, DocumentFormat.isOldOffice(mime, "1234"))
        }
        assertFalse(DocumentFormat.isOldOffice("application/zip", "archive.zip"))
        assertFalse(DocumentFormat.isOldOffice(null, null))
        // Named as old but typed as new: the type is believed, as for any other name.
        val docx = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        assertFalse(DocumentFormat.isOldOffice(docx, "report.doc"))
    }

    @Test
    fun only_markdown_has_a_preview() {
        assertEquals(listOf(DocumentFormat.MARKDOWN), DocumentFormat.entries.filter { it.hasPreview })
    }

    @Test
    fun fromMimeType_returns_null_for_null_or_unknown() {
        assertNull(DocumentFormat.fromMimeType(null))
        assertNull(DocumentFormat.fromMimeType("application/zip"))
    }
}
