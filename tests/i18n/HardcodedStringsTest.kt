package dev.kern.i18n

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every string literal in `src/` that reads as prose must come from a string resource.
 *
 * The scan is default-deny: a literal is user-facing text unless it is a machine token
 * (an identifier-shaped word, or text with no letters) or it is named in [ALLOWED] with a
 * reason. A literal that a pattern happens not to anticipate is therefore reported, not
 * passed over.
 */
class HardcodedStringsTest {

    private data class Literal(val file: String, val line: Int, val text: String)

    @Test
    fun `no prose literal is left in the sources`() {
        val found = File("src").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { scan(it).asSequence() }
            .filter { isProse(it.text) && !isAllowed(it) }
            .toList()
        File("build").mkdirs()
        File("build/hardcoded-strings.txt").writeText(
            found.joinToString("\n") { "${it.file}:${it.line}: ${it.text.replace(TEMPLATE_MARK.toString(), "{}")}" },
        )
        assertTrue(
            "${found.size} hardcoded literals; the full list is in build/hardcoded-strings.txt. First 25:\n" +
                found.take(25).joinToString("\n") { "${it.file}:${it.line}: ${it.text}" },
            found.isEmpty(),
        )
    }

    @Test
    fun `every allowlist entry is still used`() {
        val used = File("src").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { scan(it).asSequence() }
            .filter { isProse(it.text) }
            .flatMap { lit -> listOfNotNull(allowKey(lit)) }
            .toSet()
        val stale = ALLOWED.keys + FILE_ALLOWED.keys - used
        assertTrue("allowlist entries that match nothing: $stale", stale.isEmpty())
    }

    private fun isAllowed(lit: Literal): Boolean = allowKey(lit) != null

    private fun allowKey(lit: Literal): String? {
        val text = lit.text.replace(TEMPLATE_MARK.toString(), "{}")
        return when {
            "${lit.file}|$text" in ALLOWED -> "${lit.file}|$text"
            "*|$text" in ALLOWED -> "*|$text"
            lit.file in FILE_ALLOWED -> lit.file
            else -> null
        }
    }

    private fun isProse(text: String): Boolean {
        val bare = text.replace(TEMPLATE_MARK.toString(), "")
        if (bare.none { it.isLetter() }) return false
        if (MACHINE_TOKEN.matches(bare) || SVG_PATH.matches(bare) || HEX_COLOUR.matches(bare) ||
            FORMAT_ONLY.matches(bare) || ESCAPES_ONLY.matches(bare)
        ) return false
        return true
    }

    private fun scan(file: File): List<Literal> {
        val name = file.path.replace(File.separatorChar, '/')
        val src = file.readText()
        val out = ArrayList<Literal>()
        Lexer(src, name, out).code(untilBrace = false)
        return out
    }

    /** A small Kotlin lexer: it skips comments and character literals and collects string literals. */
    private class Lexer(val s: String, val file: String, val out: MutableList<Literal>) {
        var i = 0
        var line = 1

        fun code(untilBrace: Boolean) {
            var depth = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '\n' -> { line++; i++ }
                    s.startsWith("//", i) -> while (i < s.length && s[i] != '\n') i++
                    s.startsWith("/*", i) -> blockComment()
                    s.startsWith("\"\"\"", i) -> rawString()
                    c == '"' -> string()
                    c == '\'' -> charLiteral()
                    c == '{' -> { depth++; i++ }
                    c == '}' -> {
                        if (untilBrace && depth == 0) { i++; return }
                        depth--; i++
                    }
                    else -> i++
                }
            }
        }

        private fun blockComment() {
            var nest = 0
            while (i < s.length) {
                when {
                    s.startsWith("/*", i) -> { nest++; i += 2 }
                    s.startsWith("*/", i) -> { nest--; i += 2; if (nest == 0) return }
                    else -> { if (s[i] == '\n') line++; i++ }
                }
            }
        }

        private fun charLiteral() {
            i++
            if (i < s.length && s[i] == '\\') i++
            while (i < s.length && s[i] != '\'' && s[i] != '\n') i++
            if (i < s.length && s[i] == '\'') i++
        }

        private fun string() {
            val startLine = line
            val text = StringBuilder()
            i++
            while (i < s.length && s[i] != '"') {
                when {
                    s[i] == '\\' -> { text.append(s, i, minOf(i + 2, s.length)); i += 2 }
                    s.startsWith("\${", i) -> { i += 2; text.append(TEMPLATE_MARK); code(untilBrace = true) }
                    s[i] == '$' && i + 1 < s.length && (s[i + 1].isLetter() || s[i + 1] == '_') -> {
                        i++
                        while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                        text.append(TEMPLATE_MARK)
                    }
                    else -> { if (s[i] == '\n') line++; text.append(s[i]); i++ }
                }
            }
            i++
            if (!isLogLine(startLine)) out += Literal(file, startLine, text.toString())
        }

        private fun rawString() {
            val startLine = line
            i += 3
            val start = i
            while (i < s.length && !s.startsWith("\"\"\"", i)) { if (s[i] == '\n') line++; i++ }
            val text = s.substring(start, minOf(i, s.length))
            i += 3
            out += Literal(file, startLine, text.replace(Regex("\\$\\{[^}]*}|\\$[A-Za-z_]\\w*"), TEMPLATE_MARK.toString()))
        }

        /** Log tags and messages are for developers, not for the person using the app. */
        private fun isLogLine(atLine: Int): Boolean {
            val lines = s.lineSequence().drop(atLine - 1).firstOrNull() ?: return false
            return LOG_CALL.containsMatchIn(lines)
        }
    }

    private companion object {
        const val TEMPLATE_MARK = '\u0000'
        val MACHINE_TOKEN = Regex("[a-z][A-Za-z0-9_./:#=+%\\-]*")

        /** A colour as six upper case hexadecimal digits, or a hash and three to eight digits. */
        val HEX_COLOUR = Regex("[0-9A-F]{6}|#[0-9A-Fa-f]{3,8}")

        /** A printf style pattern with nothing around its conversions, such as `%02X%02X`. */
        val FORMAT_ONLY = Regex("(#|%[0-9.$]*[a-zA-Z])+")

        /** Escape sequences and spaces only, such as a line break or a middle dot. */
        val ESCAPES_ONLY = Regex("(\\\\u[0-9a-fA-F]{4}|\\\\[nrt\\\\]|\\s)+")
        /** Path data of a vector icon: drawing commands and numbers only. */
        val SVG_PATH = Regex("[MmZzLlHhVvCcSsQqTtAa0-9\\s.,\\-]+")
        val LOG_CALL = Regex("\\bLog\\.[wdeiv]\\(")

        /**
         * `file|literal` (or `*|literal` for any file) -> why the literal is not translated.
         * Keep every entry justified; an entry that no longer matches fails the test above.
         */
        val ALLOWED: Map<String, String> = mapOf(
            "src/editors/epub/BookLinks.kt|^[a-zA-Z][a-zA-Z0-9+.-]*:" to "the pattern of a link with a scheme",
            "src/editors/pptx/SlideExport.kt|(\\d+)(?:\\s*-\\s*(\\d+))?" to "the pattern of a slide range",
            "src/editors/pptx/SlideMedia.kt|audio/*" to "a file type the picker takes",
            "src/editors/pptx/SlideMedia.kt|video/*" to "a file type the picker takes",
            "src/editors/pptx/PicturePick.kt|<svg[\\\\s>][^>]*>?" to "a pattern that reads an SVG's size",
            "src/editors/pptx/PicturePick.kt|\\\\sviewBox\\\\s*=\\\\s*[\\\"\']([^\\\"\']*)[\\\"\']" to "a pattern that reads an SVG's size",
            "src/editors/pptx/PicturePick.kt|\\\\swidth\\\\s*=\\\\s*[\\\"\']\\\\s*([0-9.]+)" to "a pattern that reads an SVG's size",
            "src/editors/pptx/PicturePick.kt|\\\\sheight\\\\s*=\\\\s*[\\\"\']\\\\s*([0-9.]+)" to "a pattern that reads an SVG's size",
            "src/editors/pptx/PicturePick.kt|[\\\\s,]+" to "a pattern that reads an SVG's size",
            "src/editors/pptx/SlideExportSheets.kt|US" to "a country code",
            "src/editors/pptx/SlidePrint.kt|{}.pdf" to "a file name",
            "src/editors/pptx/SlidesEditorScreen.kt|{}.pdf" to "a file name",
            "src/editors/pptx/SlideTextSheets.kt|+mj-lt" to "the theme's heading font, as the deck names it",
            "src/editors/pptx/SlideTextSheets.kt|+mn-lt" to "the theme's body font, as the deck names it",
            "src/editors/pptx/SlideAnimationSheet.kt|M 0 0 L 0.25 0 E" to "a motion path written into the deck",
            "src/editors/pptx/SlideAnimationSheet.kt|M 0 0 L -0.25 0 E" to "a motion path written into the deck",
            "src/editors/pptx/SlideAnimationSheet.kt|M 0 0 L 0 0.25 E" to "a motion path written into the deck",
            "src/editors/pptx/SlideAnimationSheet.kt|M 0 0 L 0 -0.25 E" to "a motion path written into the deck",
            "src/editors/pptx/SlideAnimationSheet.kt|(?<=[a-z])(?=[A-Z])" to "splits the engine's name into words",
            "src/settings/LanguagePickerModel.kt|[^\\\\p{L}\\\\p{N}]+" to "regular expression",
            // File names the app writes next to the user's file. Existing copies are found by this exact shape.
            "src/editors/pdf/FirstEditGate.kt|.pdf" to "file extension",
            "src/editors/pdf/FirstEditGate.kt|.PDF" to "file extension",
            "src/editors/pdf/FirstEditGate.kt|{} (original).pdf" to "file name of the untouched copy",
            "src/editors/pdf/FirstEditGate.kt|{} (original {}).pdf" to "file name of the untouched copy",
            "src/editors/pdf/PdfEditorScreen.kt|{} (repaired).pdf" to "suggested file name",
            "src/editors/pdf/PdfEditorScreen.kt|{} (compacted).pdf" to "suggested file name",
            "src/editors/pdf/PdfEditorViewModel.kt|{}_{}.pdf" to "cache file name",
            "src/editors/pdf/PdfEditorViewModel.kt|(\\d{1,6})(?:-(\\d{1,6}))?" to "regular expression",
            // Text written into the user's documents, or matched against the document's own names.
            "src/editors/excel/ExcelDocument.kt|Sheet1" to "name of the sheet written into a new workbook",
            "src/editors/excel/ExcelDocument.kt|\\s*[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?\\s*" to "regular expression",
            "src/editors/word/WordDocument.kt|Title" to "Word style id",
            "src/editors/word/WordDocument.kt|Heading1" to "Word style id",
            "src/editors/word/WordDocument.kt|Heading2" to "Word style id",
            "src/editors/word/WordDocument.kt|Normal" to "Word style id",
            "src/editors/word/WordDocument.kt|Heading 1" to "Word style name",
            "src/editors/word/WordDocument.kt|Heading" to "Word style name prefix",
            "src/editors/word/WordEditorViewModel.kt|\\\\s+" to "regular expression",
            "src/editors/word/WordDocument.kt|Block {} is not a paragraph" to "programmer error",
            "src/editors/word/WordTables.kt|Rows of a merged table cannot change" to "programmer error",
            "src/editors/word/WordTables.kt|Columns of a merged table cannot change" to "programmer error",
            "src/editors/word/WordTables.kt|A content control protects this part of the table" to "programmer error",
            "src/editors/word/WordControls.kt|PlaceholderText" to "Word style id",
            "src/editors/word/WordControls.kt|Placeholder Text" to "Word style name",
            "src/editors/pdf/AnnotationSelectionModel.kt|Link" to "PDF annotation subtype name",
            "src/editors/pdf/AnnotationSelectionModel.kt|Widget" to "PDF annotation subtype name",
            "src/editors/pdf/AnnotationSelectionModel.kt|Popup" to "PDF annotation subtype name",
            // Names of things on the phone, of licences and of brands.
            "src/shared/io/FileSharing.kt|{}.fileprovider" to "authority of the file provider",
            "src/settings/SettingsScreen.kt|/Documents" to "folder name on shared storage",
            "src/settings/SettingsScreen.kt|/Downloads" to "folder name on shared storage",
            "src/shared/io/DocumentIo.kt|/storage/{}" to "path of a storage volume",
            "src/settings/SettingsGroups.kt|kernkraft, AGPL-3.0" to "library name and licence identifier",
            "src/settings/SettingsLinks.kt|AGPL-3.0" to "licence identifier",
            "src/pdf-bridge/PdfDate.kt|D:%04d%02d%02d%02d%02d%02d%c%02d'%02d'" to "PDF date format",
            "src/editors/text/TextEditorScreen.kt|DEPRECATION" to "lint suppression name",
            "src/editors/markdown/MarkdownPreview.kt|SetJavaScriptEnabled" to "lint suppression name",
            "src/editors/markdown/MarkdownPreview.kt|ViewConstructor" to "lint suppression name",
            "src/slides-bridge/SlideMacros.kt|_Click" to "the end of a VBA click handler's name",
            "src/editors/markdown/MarkdownPreview.kt|RenderProcessGone" to "name of a failure, as the engine's own reasons are names",
            "src/editors/text/SourceTextBox.kt|ViewConstructor" to "lint suppression name",
            "src/editors/text/SourceTextBox.kt|ClickableViewAccessibility" to "lint suppression name",
            "src/editors/markdown/MarkdownPreview.kt|/android_asset/preview/" to "asset path",
            "src/editors/pdf/NewPdfs.kt|US" to "region code",
            "src/shared/spell/SpellEngine.kt|Unreadable" to "error name",
            "src/editors/pptx/SlidesEditorViewModel.kt|SlideSpelling" to "log tag",
            "src/shared/spell/Spelling.kt|Spelling" to "log tag",
            "src/shared/spell/Spelling.kt|US" to "region code",
            "src/shared/spell/Spelling.kt|PH" to "region code",
            "src/editors/epub/EpubEditorViewModel.kt|Drm" to "engine error name",
            "src/editors/epub/EpubEditorViewModel.kt|NotABook" to "engine error name",
            "src/editors/epub/EpubEditorViewModel.kt|Archive" to "engine error name",
            "src/editors/pptx/SlideObjectSheets.kt|image/*" to "MIME type of the picker",
            "src/editors/pptx/SlideObjectSheets.kt|{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}" to "table style id",
            "src/editors/pptx/SlidesEditorScreen.kt|DEPRECATION" to "lint suppression name",
            "src/editors/pptx/SlidesEditorViewModel.kt|DEPRECATION" to "lint suppression name",
            "src/editors/pptx/SlidesEditorViewModel.kt|OVERRIDE_DEPRECATION" to "lint suppression name",
            "*|PDF" to "name of a file format",
            "*|DOC" to "file type badge",
            "*|PPT" to "file type badge",
            "*|XLS" to "file type badge",
            "*|EPB" to "file type badge",
            "*|MD" to "file type badge",
            "*|TXT" to "file type badge",
            "*|XLSX" to "file type badge",
            "*|DOCX" to "file type badge",
            "*|PPTX" to "file type badge",
            "*|EPUB" to "file type badge",
            // Text for the developer, not for the person using the app.
            "src/shared/settings/KernSettings.kt|LocalKernSettings not provided. Set it in MainActivity." to "programmer error",
            "src/i18n/Language.kt|Arab" to "ISO 15924 script code",
            "src/i18n/Language.kt|Hebr" to "ISO 15924 script code",
            "src/i18n/LanguageTags.kt|Not a language tag: {}" to "programmer error",
            "src/i18n/LanguageTags.kt|{}-r{}" to "resource folder qualifier",
            "src/i18n/LanguageSearch.kt|\\\\p{M}+" to "regular expression",
            "src/i18n/AppLocale.kt|Not a language the app offers: {}" to "programmer error",
            "src/i18n/AppLocale.kt|No LocaleManager" to "programmer error",
            "src/i18n/RelativeTime.kt|MMMd" to "ICU date skeleton",
            "src/shared/theme/KernColors.kt|LocalKernColors not provided. Wrap content in KernTheme { }." to "programmer error",
            "src/shared/theme/Color.kt|Use KernTheme.accent (user-selectable)." to "deprecation message",
            "src/shared/theme/Color.kt|KernTheme.accent" to "deprecation replacement",
            "src/shared/find/AnnotatedReplace.kt|Range {}..{} is outside 0..{}" to "programmer error",
            "src/editors/pdf/OrganisePagesModel.kt|Page {} is not one of {} pages." to "programmer error",
            "src/editors/pdf/OrganisePagesModel.kt|Position {} is not one of {} pages." to "programmer error",
            "src/editors/text/TextEditorViewModel.kt|The file is over 8 MB" to "log text of an exception whose explanation is a UiText",
            "src/shared/io/DocumentIo.kt|limit must not be negative" to "programmer error",
            "src/shared/io/DocumentIo.kt|The document is over {} bytes" to "log text of an exception each reader turns into its own UiText",
        )

        /**
         * Files in which every literal is the kind named, with no text for the person using the app. Each file was
         * read literal by literal; a file that gains a label or a sentence for the screen must leave this list.
         */
        val FILE_ALLOWED: Map<String, String> = mapOf(
            "src/editors/pptx/WebVtt.kt" to "the WebVTT format: its timing line, blank lines and character references",
            "src/i18n/Languages.kt" to "the language registry: names of languages in their own languages and script codes, which are never translated",
            "src/editors/pdf/TextEditModel.kt" to "the engine's refusal ids and the patterns of its messages",
            "src/pdf-bridge/KernkraftSession.kt" to "engine identifiers (annotation kinds, error ids) and one programmer error",
            "src/editors/markdown/MarkdownPage.kt" to "HTML and CSS of the preview page",
            "src/editors/text/MarkdownFormatting.kt" to "Markdown syntax and the placeholder text written into the document",
            "src/shared/io/SystemFontFiles.kt" to "system font folders",
            "src/shared/ui/EditorScaffold.kt" to "unused design stub, shown only in its preview",
            "src/settings/Notices.kt" to "regular expressions",
            "src/editors/pptx/SlideEquationSymbols.kt" to "UnicodeMath symbols and forms, typed into the equation as they are",
            "src/epub-bridge/KernkraftBook.kt" to "engine request and answer keys",
            "src/slides-bridge/SlidesDeck.kt" to "the engine's names for its refusals and painting reasons",
        )
    }
}
