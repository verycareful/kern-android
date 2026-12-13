# Localization - Kern

How Kern's interface text is written, translated and checked. For what users see, see the Languages section of the [README](../README.md).

## The English text

All interface text lives in one file, `res/values/strings.xml`. A key is named `<area>_<what>`: `common_cancel`, `editor_save_failed`, `browser_search_hint`, `settings_scan_documents`. Every entry has a comment above it for the translator: where the text appears, what a placeholder holds, and how long it may be.

- Placeholders are numbered (`%1$s`, `%2$d`), so a translation can put them in any order. A literal percent sign is `%%`.
- Text that depends on a count is a `<plurals>` entry, never a sentence built around a number.
- A key that must not be translated, such as the app's name, is marked `translatable="false"`.
- The English is British (`licence`, `colour`, `centre`).
- Labels are in Title Case: buttons, titles, menu entries, settings rows, toolbar labels, spoken descriptions and the hints in empty fields. `a`, `an`, `the`, `and`, `or`, `but`, `nor`, `as`, `of`, `to`, `in`, `on`, `at`, `by` and `for` stay lower case unless first or last. Sentences, messages, status lines and the lines under a row stay in sentence case. A translation follows its own language's capitals.

Code never holds prose. A screen reads its text with `stringResource`; a view model or a model class names a message as a `UiText` (`src/i18n/UiText.kt`): a string or plural resource with its arguments, resolved only when it is drawn, so it is always in the language the screen is showing. `UiText.Verbatim` carries text that is not Kern's to translate, such as a file name or a message from a library.

`HardcodedStringsTest` scans every Kotlin file in `src/` and fails on any string literal that reads as prose. A literal that must stay as written goes in its allowlist with the reason.

## Languages and folders

`src/i18n/Languages.kt` lists every language the app offers: its BCP 47 tag, the script its text is written in, its confidence tier, and its English name and endonym (the CLDR names; a language with no endonym on record shows its English name). A regional variant is listed under its language. The script decides the layout direction: Arabic, Hebrew and Thaana scripts are right to left.

Each language's text is in `res/values-<qualifier>/strings.xml`, where the qualifier is what `LanguageTags.resourceQualifier` gives for the tag:

| Tag | Folder |
|-----|--------|
| `de` | `values-de` |
| `he` | `values-iw` (Android keeps the old codes for Hebrew, Indonesian and Yiddish) |
| `sr-Latn` | `values-b+sr+Latn` |
| `mos` | `values-b+mos` (three letter languages use the `b+` form) |

A variant has a folder of its own only for the keys whose text differs from its language; Android falls back to the language's folder for the rest.

A variant whose language code differs from its language's (Tosk `als` under Albanian `sq`) is applied as the language, since Android picks folders by that code. The choice is stored as picked, so the language list ticks the variant, and it is mapped each time it is read (`AppLocale`).

## What the validator checks

`TranslationValidatorTest` holds every translated folder to the English one, so a translation that Android would build but show wrongly fails a unit test. It refuses:

- a folder that is not the resource folder of a listed language or variant, spelled as above
- a file that is not well formed XML
- a missing, extra, duplicated or empty key, and a key the English marks `translatable="false"`
- a string where the English has plurals, or the other way round
- placeholders that differ from the English in number or type, an unnumbered placeholder, and a `%` that is neither a placeholder nor `%%`
- plural forms other than the ones the language's plural rules use
- text that Android reads differently from how it is written (an unescaped apostrophe or quote, a stray backslash)
- markup (`<b>`, `<xliff:g>`) that differs from the English
- the app's name or a format name that is missing or rewritten
- a confidence notice key in a language whose tier does not use it

`StringResourcesTest` checks the English file itself: every string resolves with arguments of the right kind, every plural resolves for a range of counts, every placeholder is numbered, and the spelling is British.

## Writing a translation

- Keep every placeholder, in whatever order the sentence needs.
- Never translate `Kern` or a format name (`PDF`, `EPUB`, `Markdown`, `CSV`).
- `Documents` and `Downloads` stay as written: they are the names of real folders on the phone, and the text points the user at them.
- Use the language's own quotation marks and list separators, and the script the registry names for it.
- A translation may run longer than the English. Labels kept to one line (titles, settings rows, file names, segmented buttons, find bar chips) scroll sideways when they do not fit (`ScrollingText` in `src/shared/ui/`) instead of ending in an ellipsis, so the text need not be shortened to fit. A comment that asks for short text still means it.

## Adding a language

1. Add an entry to `Languages.all`, with the script written into the tag where Android's data for the bare language assumes another script or none (`pnb-Arab`, `swb-Latn`).
2. Create its folder, named as above, with every translatable key, and the confidence notice keys its tier uses.
3. Add its tag to `res/xml/locales_config.xml`, the list Android 13 and later offer in the system's per app language screen. `LocaleConfigTest` holds the list to the registry.
4. If the language is not in the `MACHINE` tier, add it to the matching list in `LanguagesTest`.
5. Run the unit tests: `./gradlew testDebugUnitTest --tests 'dev.kern.i18n.*'`.

## Confidence tiers

Every language carries a `ReviewTier` (`src/i18n/Language.kt`):

| Tier | What the user sees |
|------|--------------------|
| `MACHINE` | No caveat beyond the note on the language screen that every translation is machine generated |
| `LOW_CONFIDENCE` | The language list marks the language `Low confidence`, and the language screen says the text may read oddly in places |
| `LOWEST_CONFIDENCE` | As above, and a phone set to the language is asked once whether to keep it or use English |

The question is asked only when the app follows the phone's language, never for a language the user picked in Kern, and once per language (`LowConfidenceNotice`).

## Right to left

Kern's own screens and controls follow the direction of the app's language. A document is laid out by its own geometry: a page, a slide or a grid keeps its left and right whatever the app's language (`DocumentGeometry` in `src/shared/ui/`). Each paragraph, cell or table takes the direction saved in the file (Word `bidi`, an Excel sheet's `rightToLeft` and a cell's reading order, a slide paragraph's `rtl`, an EPUB `dir`). Formats that save no direction (CSV, plain text, Markdown) take it from the first letter of the text.

## Capitals

Section labels are shown in capitals by the rules of the app's language (`Capitals` in `src/i18n/`): Turkish keeps the dot on its capital i, and Greek drops most accents. Georgian is left as written. Times in the file list ("5 minutes ago", "Yesterday") are worded in the app's language too (`RelativeTime`), from the `time_*` strings, since the platform's date data words them for only some languages. A date a week or more away takes its month name from the platform; where the platform has no month names for the language, it is written as an ISO 8601 date (2025-12-05).

## What stays in English

- licence texts and the content of the Notices screen
- messages from the PDF engine (kernkraft) or a library, shown as written, inside a translated sentence where Kern has one
- text written into the user's documents or matched against them: placeholder text in new documents (`Sheet1`, a new slide's title), style ids, font family names, the text the Markdown buttons insert
- file name suffixes Kern adds, such as `(original).pdf`
- format names, file type badges and licence ids
