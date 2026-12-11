package dev.kern.i18n

import java.io.File
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import org.xml.sax.SAXException

/** One fault in a translated resource folder. [key] is null for a fault of the folder or file. */
internal data class TranslationProblem(val folder: String, val key: String?, val kind: Kind, val detail: String) {

    enum class Kind {
        /** A file of the folder is not well formed XML. */
        UNPARSABLE,

        /** The folder is not the resource folder of any language or variant of the registry. */
        UNKNOWN_FOLDER,
        MISSING_KEY,
        EXTRA_KEY,
        DUPLICATE_KEY,

        /** A key the English file marks `translatable="false"`. */
        UNTRANSLATABLE_KEY,

        /** A string where the English has plurals, or the other way round. */
        WRONG_TYPE,
        EMPTY,

        /** The numbered placeholders differ from the English ones in index or type. */
        PLACEHOLDERS,

        /** `%s` and its kind, which a translation cannot reorder. */
        UNNUMBERED_PLACEHOLDER,

        /** A `%` that is neither a placeholder nor the `%%` of a literal percent sign. */
        STRAY_PERCENT,

        /** The plural forms differ from the categories the language's plural rules use. */
        PLURAL_CATEGORIES,

        /** Text that Android reads differently from how it is written. */
        ESCAPING,

        /** Child elements (`<b>`, `<xliff:g>`) that differ from the English. */
        MARKUP,

        /** The app's name or a format name of the English text is missing or rewritten. */
        NAME_CHANGED,

        /** A key meant only for languages of a lower confidence tier than this folder's. */
        NOT_FOR_THIS_LANGUAGE,
    }

    override fun toString(): String = "$folder${key?.let { " $it" }.orEmpty()}: $kind: $detail"
}

/** A `values` folder as text: each XML file's name and contents. */
internal data class ResourceFolder(val name: String, val files: Map<String, String>) {
    companion object {
        fun read(dir: File): ResourceFolder =
            ResourceFolder(
                dir.name,
                dir.listFiles { file -> file.extension == "xml" }.orEmpty().sortedBy { it.name }
                    .associate { it.name to it.readText() },
            )
    }
}

/**
 * Holds every translated `values-` folder to the English `values` folder, so a translation that
 * Android would build but show wrongly fails a unit test.
 *
 * A folder must be the resource folder of a language of [languages] or of one of its variants,
 * spelled as [LanguageTags.resourceQualifier] spells it. A language's folder carries every
 * translatable key. A variant's folder carries only the keys whose text differs from its base
 * language, since Android falls back to the base folder for the rest.
 *
 * A key in [tieredKeys] is only for the languages whose [ReviewTier] is that tier or a later one:
 * those folders carry it, and every other language folder is refused it.
 *
 * @param pluralCategories the plural categories (`one`, `few`, `other`) the platform's rules use
 *   for a locale.
 */
internal class TranslationValidator(
    languages: List<Language>,
    private val tieredKeys: Map<String, ReviewTier> = TIERED_KEYS,
    private val pluralCategories: (Locale) -> Set<String>,
) {

    private data class Target(val tag: String, val complete: Boolean, val review: ReviewTier)

    private val targets: Map<String, Target> = buildMap {
        for (language in languages) {
            put(folderName(language.tag), Target(language.tag, complete = true, language.review))
            for (variant in language.variants) {
                // A variant applied as its base language never reaches a folder of its own.
                if (variant.appliedAs(language) == variant.tag) put(folderName(variant.tag), Target(variant.tag, complete = false, language.review))
            }
        }
    }

    /** True where [key] is meant for this folder's language. */
    private fun Target.wants(key: String): Boolean = review >= (tieredKeys[key] ?: ReviewTier.MACHINE)

    private sealed interface Entry {
        val name: String
    }

    private data class Text(val raw: String, val markup: List<String>)

    private data class StringEntry(override val name: String, val text: Text, val translatable: Boolean) : Entry

    private data class PluralsEntry(override val name: String, val items: Map<String, Text>) : Entry

    private class Parsed(val entries: List<Entry>, val problems: List<TranslationProblem>)

    /** Every problem of [translations] against [base], the English folder. */
    fun validate(base: ResourceFolder, translations: List<ResourceFolder>): List<TranslationProblem> {
        val english = parse(base)
        require(english.problems.isEmpty()) { "The English strings do not parse: ${english.problems}" }
        return translations.flatMap { validateFolder(english.entries, it) }
    }

    /** Every problem of the language folders under [resRoot]. */
    fun validate(resRoot: File): List<TranslationProblem> {
        val folders = resRoot.listFiles { file -> file.isDirectory }.orEmpty().sortedBy { it.name }
        val translations = folders.filter { isLanguageFolder(it.name) }.map { ResourceFolder.read(it) }
        return validate(ResourceFolder.read(File(resRoot, "values")), translations)
    }

    private fun validateFolder(english: List<Entry>, folder: ResourceFolder): List<TranslationProblem> {
        val target = targets[folder.name]
            ?: return listOf(TranslationProblem(folder.name, null, TranslationProblem.Kind.UNKNOWN_FOLDER,
                "no language or variant of the registry has this folder"))
        val parsed = parse(folder)
        if (parsed.problems.isNotEmpty()) return parsed.problems
        val problems = mutableListOf<TranslationProblem>()
        fun report(key: String?, kind: TranslationProblem.Kind, detail: String) {
            problems += TranslationProblem(folder.name, key, kind, detail)
        }

        val englishByName = english.associateBy { it.name }
        val names = english.filterIsInstance<StringEntry>().filter { !it.translatable }.map { it.text.raw.trim() }.distinct()
        val categories = pluralCategories(Locale.forLanguageTag(target.tag))
        val seen = mutableSetOf<String>()
        for (entry in parsed.entries) {
            if (!seen.add(entry.name)) {
                report(entry.name, TranslationProblem.Kind.DUPLICATE_KEY, "defined more than once")
                continue
            }
            val source = englishByName[entry.name]
            when {
                !target.wants(entry.name) ->
                    report(entry.name, TranslationProblem.Kind.NOT_FOR_THIS_LANGUAGE, "only for languages of ${tieredKeys.getValue(entry.name)} or lower confidence")
                source == null -> report(entry.name, TranslationProblem.Kind.EXTRA_KEY, "not in the English file")
                source is StringEntry && !source.translatable ->
                    report(entry.name, TranslationProblem.Kind.UNTRANSLATABLE_KEY, "marked translatable=\"false\" in English")
                source::class != entry::class ->
                    report(entry.name, TranslationProblem.Kind.WRONG_TYPE, "English has ${kindName(source)}, this has ${kindName(entry)}")
                entry is StringEntry -> checkString(source as StringEntry, entry, names, ::report)
                entry is PluralsEntry -> checkPlurals(source as PluralsEntry, entry, names, categories, ::report)
            }
        }
        if (target.complete) {
            for (source in english) {
                if ((source !is StringEntry || source.translatable) && target.wants(source.name) && source.name !in seen) {
                    report(source.name, TranslationProblem.Kind.MISSING_KEY, "not translated")
                }
            }
        }
        return problems
    }

    private fun checkString(
        source: StringEntry,
        entry: StringEntry,
        names: List<String>,
        report: (String?, TranslationProblem.Kind, String) -> Unit,
    ) {
        val wellFormed = checkText(entry.name, source.text, entry.text, report)
        if (wellFormed && placeholders(entry.text.raw) != placeholders(source.text.raw)) {
            report(entry.name, TranslationProblem.Kind.PLACEHOLDERS,
                "English has ${placeholders(source.text.raw)}, this has ${placeholders(entry.text.raw)}")
        }
        checkNames(entry.name, source.text.raw, entry.text.raw, names, report)
    }

    private fun checkPlurals(
        source: PluralsEntry,
        entry: PluralsEntry,
        names: List<String>,
        categories: Set<String>,
        report: (String?, TranslationProblem.Kind, String) -> Unit,
    ) {
        if (entry.items.keys != categories) {
            report(entry.name, TranslationProblem.Kind.PLURAL_CATEGORIES,
                "the language uses ${categories.sorted()}, this has ${entry.items.keys.sorted()}")
        }
        val englishText = source.items.getValue(OTHER)
        var wellFormed = true
        for ((quantity, text) in entry.items) {
            wellFormed = checkText("${entry.name}[$quantity]", englishText, text, report) && wellFormed
        }
        // A form for a single count may write the number out ("one file"), so each form may drop
        // a placeholder, but no form may add one and every placeholder must appear in some form.
        val allowed = source.items.values.flatMap { placeholders(it.raw) }.toSet()
        val used = entry.items.values.flatMap { placeholders(it.raw) }.toSet()
        if (wellFormed && used != allowed) {
            report(entry.name, TranslationProblem.Kind.PLACEHOLDERS, "English has $allowed, the forms together have $used")
        }
        val englishRaw = source.items.values.joinToString("\n") { it.raw }
        checkNames(entry.name, englishRaw, entry.items.values.joinToString("\n") { it.raw }, names, report)
    }

    /** Checks one translated text on its own; false when its placeholders cannot be compared. */
    private fun checkText(
        key: String,
        source: Text,
        text: Text,
        report: (String?, TranslationProblem.Kind, String) -> Unit,
    ): Boolean {
        if (text.raw.isBlank()) report(key, TranslationProblem.Kind.EMPTY, "no text")
        if (text.markup != source.markup) {
            report(key, TranslationProblem.Kind.MARKUP, "English has ${source.markup}, this has ${text.markup}")
        }
        val escaped = if (isQuoted(source.raw) && isQuoted(text.raw)) text.raw.substring(1, text.raw.length - 1) else text.raw
        escapingFaults(escaped).forEach { report(key, TranslationProblem.Kind.ESCAPING, it) }
        val tokens = percentTokens(text.raw)
        val unnumbered = tokens.filter { UNNUMBERED.matches(it) }
        unnumbered.forEach { report(key, TranslationProblem.Kind.UNNUMBERED_PLACEHOLDER, "$it cannot be reordered; number it") }
        val stray = tokens.count { it == "%" }
        if (stray > 0) report(key, TranslationProblem.Kind.STRAY_PERCENT, "$stray % sign(s) that are not a placeholder; write %% for a percent sign")
        return unnumbered.isEmpty() && stray == 0
    }

    private fun checkNames(
        key: String,
        source: String,
        text: String,
        names: List<String>,
        report: (String?, TranslationProblem.Kind, String) -> Unit,
    ) {
        for (name in names) {
            if (Regex("\\b${Regex.escape(name)}\\b").containsMatchIn(source) && name !in text) {
                report(key, TranslationProblem.Kind.NAME_CHANGED, "$name must stay as written")
            }
        }
    }

    /**
     * True when [raw] is written whole between double quotes, which Android strips while keeping
     * the spaces inside. A translation may do so only where the English does, since elsewhere the
     * quotes were more likely meant to be seen.
     */
    private fun isQuoted(raw: String): Boolean {
        if (raw.length < 2 || raw.first() != '"' || raw.last() != '"') return false
        val backslashes = raw.dropLast(1).takeLastWhile { it == '\\' }.length
        return backslashes % 2 == 0
    }

    private fun escapingFaults(raw: String): List<String> {
        val faults = mutableListOf<String>()
        val first = raw.trimStart().firstOrNull()
        if (first == '@' || first == '?') faults += "starts with an unescaped $first, which Android reads as a reference"
        var index = 0
        while (index < raw.length) {
            when (raw[index]) {
                '\\' -> {
                    val next = raw.getOrNull(index + 1)
                    when {
                        next == null -> faults += "ends in a lone backslash"
                        next == 'u' && !HEX4.matches(raw.substring(index + 2).take(UNICODE_DIGITS)) ->
                            faults += "\\u is not followed by four hex digits"
                        next != 'u' && next !in ESCAPED -> faults += "\\$next is not an escape Android knows"
                    }
                    index += 2
                    continue
                }
                '\'' -> faults += "an apostrophe must be written \\'"
                '"' -> faults += "a double quote must be written \\\", or Android drops it"
            }
            index++
        }
        return faults.distinct()
    }

    /** Every `%` sequence of [raw], read left to right as Android's formatter reads it. */
    private fun percentTokens(raw: String): List<String> = PERCENT.findAll(raw).map { it.value }.toList()

    private fun placeholders(raw: String): Set<String> = percentTokens(raw).filter { PLACEHOLDER.matches(it) }.toSet()

    private fun kindName(entry: Entry): String = if (entry is StringEntry) "a string" else "plurals"

    private fun parse(folder: ResourceFolder): Parsed {
        val entries = mutableListOf<Entry>()
        val problems = mutableListOf<TranslationProblem>()
        for ((file, contents) in folder.files) {
            val root = try {
                XML.newDocumentBuilder().parse(InputSource(StringReader(contents))).documentElement
            } catch (error: SAXException) {
                problems += TranslationProblem(folder.name, null, TranslationProblem.Kind.UNPARSABLE, "$file: ${error.message}")
                continue
            }
            for (element in children(root)) {
                val name = element.getAttribute("name")
                when (element.tagName) {
                    "string" -> entries += StringEntry(name, text(element), element.getAttribute("translatable") != "false")
                    "plurals" -> entries += PluralsEntry(
                        name,
                        children(element).filter { it.tagName == "item" }.associate { it.getAttribute("quantity") to text(it) },
                    )
                }
            }
        }
        return Parsed(entries, problems)
    }

    private fun children(element: Element): List<Element> =
        (0 until element.childNodes.length).map { element.childNodes.item(it) }.filterIsInstance<Element>()

    private fun text(element: Element): Text {
        val markup = mutableListOf<String>()
        fun walk(node: Node) {
            for (index in 0 until node.childNodes.length) {
                val child = node.childNodes.item(index)
                if (child is Element) {
                    markup += child.tagName
                    walk(child)
                }
            }
        }
        walk(element)
        return Text(element.textContent, markup)
    }

    companion object {
        private const val OTHER = "other"
        private const val UNICODE_DIGITS = 4

        /** A numbered placeholder: `%1$s`, `%2$d`, `%1$.1f`. */
        private val PLACEHOLDER = Regex("%\\d+\\$(\\.\\d+)?[sdf]")
        private val UNNUMBERED = Regex("%(\\.\\d+)?[sdf]")

        /** A literal percent sign, a placeholder of either kind, or a lone `%`. */
        private val PERCENT = Regex("%%|%\\d+\\$(\\.\\d+)?[sdf]|%(\\.\\d+)?[sdf]|%")
        private val HEX4 = Regex("[0-9a-fA-F]{4}")

        /** The characters a backslash escapes in an Android string, `u` aside. */
        /** The strings only some languages need: the notices about a translation's confidence. */
        val TIERED_KEYS: Map<String, ReviewTier> = mapOf(
            "language_low_confidence_note" to ReviewTier.LOW_CONFIDENCE,
            "low_confidence_title" to ReviewTier.LOWEST_CONFIDENCE,
            "low_confidence_body" to ReviewTier.LOWEST_CONFIDENCE,
            "low_confidence_keep" to ReviewTier.LOWEST_CONFIDENCE,
            "low_confidence_english" to ReviewTier.LOWEST_CONFIDENCE,
        )

        private const val ESCAPED = "'\"\\@?nt"

        /** The only two or three letter qualifier that is not a language. */
        private const val CAR_DOCK = "car"

        private val XML = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }

        fun folderName(tag: String): String = "values-" + LanguageTags.resourceQualifier(tag)

        /**
         * True for a `values-` folder whose first qualifier is a language (`values-de`,
         * `values-b+sr+Latn`), as against one for night mode or an API level.
         */
        fun isLanguageFolder(name: String): Boolean {
            val first = name.removePrefix("values-").takeIf { it != name }?.substringBefore('-') ?: return false
            return first.startsWith("b+") || (first.matches(Regex("[a-z]{2,3}")) && first != CAR_DOCK)
        }
    }
}
