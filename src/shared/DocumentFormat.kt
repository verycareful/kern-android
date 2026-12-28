package dev.kern.shared

import androidx.annotation.StringRes
import dev.kern.R

/**
 * Every file format Kern knows how to route. The browser and the "Open with"
 * intent handler both map an incoming file to one of these, which then selects
 * the editor destination in the NavHost.
 */
enum class DocumentFormat(
    @StringRes val labelRes: Int,
    val extensions: List<String>,
    val mimeTypes: List<String>,
) {
    CSV(
        labelRes = R.string.format_csv,
        extensions = listOf("csv"),
        mimeTypes = listOf("text/csv", "text/comma-separated-values"),
    ),
    EXCEL(
        labelRes = R.string.format_excel,
        extensions = listOf("xlsx"),
        mimeTypes = listOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ),
    WORD(
        labelRes = R.string.format_word,
        extensions = listOf("docx"),
        mimeTypes = listOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    ),
    POWERPOINT(
        labelRes = R.string.format_powerpoint,
        extensions = listOf("pptx", "pptm", "ppsx", "ppsm", "potx", "potm", "ppt", "pps", "pot"),
        mimeTypes = listOf(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.ms-powerpoint.presentation.macroEnabled.12",
            "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
            "application/vnd.ms-powerpoint.slideshow.macroEnabled.12",
            "application/vnd.openxmlformats-officedocument.presentationml.template",
            "application/vnd.ms-powerpoint.template.macroEnabled.12",
            "application/vnd.ms-powerpoint",
        ),
    ),
    PDF(
        labelRes = R.string.format_pdf,
        extensions = listOf("pdf"),
        mimeTypes = listOf("application/pdf"),
    ),
    EPUB(
        labelRes = R.string.format_epub,
        extensions = listOf("epub"),
        mimeTypes = listOf("application/epub+zip"),
    ),
    MARKDOWN(
        labelRes = R.string.format_markdown,
        extensions = listOf("md", "markdown", "mdown", "mkd", "mkdn", "mdwn", "mdx"),
        mimeTypes = listOf("text/markdown", "text/x-markdown"),
    ),
    TEXT(
        labelRes = R.string.format_text,
        extensions = listOf("txt", "text", "rst", "org", "log") + CODE_EXTENSIONS,
        mimeTypes = listOf("text/plain", "text/x-rst", "text/prs.fallenstein.rst", "text/org", "text/x-org") +
            CODE_MIME_TYPES,
    );

    /** Whether the editor offers a rendered preview alongside the source. */
    val hasPreview: Boolean get() = this == MARKDOWN

    companion object {
        private fun extensionOf(fileName: String?): String? = fileName?.substringAfterLast('.', "")?.lowercase()

        fun fromExtension(extension: String): DocumentFormat? {
            val normalized = extension.lowercase().removePrefix(".")
            return entries.firstOrNull { normalized in it.extensions }
        }

        fun fromMimeType(mimeType: String?): DocumentFormat? {
            if (mimeType == null) return null
            return entries.firstOrNull { mimeType in it.mimeTypes }
        }

        /**
         * Whether a file that resolves to no editor is a .doc or .xls one, which Kern cannot
         * read. A file whose name or type does resolve, such as a .csv file sent with the type of
         * an .xls one, is not.
         */
        fun isOldOffice(mimeType: String?, fileName: String?): Boolean =
            resolve(mimeType, fileName) == null &&
                (mimeType in OLD_OFFICE_MIME_TYPES || extensionOf(fileName) in OLD_OFFICE_EXTENSIONS)

        /**
         * Resolves an incoming file from its MIME type and name together. A specific
         * MIME type wins; `text/plain` says only that the bytes are text, so a file
         * name with a known extension (`notes.md` sent as `text/plain`) decides.
         */
        fun resolve(mimeType: String?, fileName: String?): DocumentFormat? {
            val byMime = fromMimeType(mimeType)
            val byName = extensionOf(fileName)?.let(::fromExtension)
            return if (byMime == TEXT && byName != null) byName else byMime ?: byName
        }
    }
}

/** The Word and Excel formats of Office 97 to 2003. Kern cannot read them, so it does not claim them. */
private val OLD_OFFICE_EXTENSIONS = setOf("doc", "xls")
private val OLD_OFFICE_MIME_TYPES = setOf("application/msword", "application/vnd.ms-excel")

/**
 * Source and configuration files, opened as plain text. The editor asks kernkraft for the
 * language of each, by which it is coloured and checked for syntax errors where kernkraft can.
 */
private val CODE_EXTENSIONS = listOf(
    "json", "jsonc", "toml", "yaml", "yml", "xml",
    "ini", "cfg", "conf", "properties", "env", "gitignore", "editorconfig",
    "sh", "bash", "zsh", "fish", "ps1", "bat",
    "py", "rb", "pl", "php", "lua", "r", "jl",
    "kt", "kts", "java", "gradle", "groovy", "scala", "dart", "swift",
    "c", "h", "cpp", "cc", "cxx", "hpp", "hh", "cs", "go", "rs", "zig",
    "js", "mjs", "cjs", "ts", "tsx", "jsx", "vue", "svelte",
    "css", "scss", "sass", "less", "html", "htm",
    "sql", "graphql", "proto", "tex", "bib", "cmake", "mk", "diff", "patch",
)

/** The MIME types other apps give those files, so "Open with" offers Kern for them. */
private val CODE_MIME_TYPES = listOf(
    "application/json", "application/xml", "text/xml", "application/toml", "application/yaml",
    "application/x-yaml", "text/yaml", "text/x-yaml", "text/x-python", "text/x-java",
    "text/x-java-source", "text/x-c", "text/x-csrc", "text/x-chdr", "text/x-c++src", "text/x-c++hdr",
    "text/javascript", "application/javascript", "text/css", "text/html", "text/x-shellscript",
    "application/x-sh", "application/sql", "text/x-sql", "text/x-kotlin", "text/x-rust", "text/x-go",
)

/** The type of the presentation called [name], which a share and Save As name it by. */
fun deckMimeType(name: String): String {
    val types = DocumentFormat.POWERPOINT.mimeTypes
    return when (name.substringAfterLast('.', "").lowercase()) {
        "pptm" -> types[1]
        "ppsx" -> types[2]
        "ppsm" -> types[3]
        "potx" -> types[4]
        "potm" -> types[5]
        "ppt", "pps", "pot" -> types[6]
        else -> types[0]
    }
}
