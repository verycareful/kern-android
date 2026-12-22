package dev.kern.i18n

import dev.kern.i18n.ReviewTier.MACHINE
import dev.kern.i18n.ReviewTier.LOW_CONFIDENCE
import dev.kern.i18n.ReviewTier.LOWEST_CONFIDENCE
import java.util.Locale

/**
 * Every language the app can be shown in, in the order the picker lists them before it sorts.
 *
 * English names and endonyms are CLDR names. An endonym is null where CLDR has no name for the
 * language in the language itself, and the picker then shows the English name. A variant is
 * listed so a person can pick it, and shows the base language's text unless it has a folder of
 * its own; one in another language than its text says so in its name. Languages written in two scripts are two entries (`sr` and `sr-Latn`). A tag carries
 * its script where the platform's data for the bare language assumes another script or none
 * (`pnb-Arab`, `azb-Arab`), which would give the wrong layout direction on some
 * versions of Android.
 */
object Languages {

    private fun language(
        tag: String,
        script: String,
        review: ReviewTier,
        englishName: String,
        endonym: String?,
        vararg variants: LanguageVariant,
    ) = Language(tag, script, review, englishName, endonym, variants.toList())

    private fun variant(tag: String, englishName: String, endonym: String?) =
        LanguageVariant(tag, englishName, endonym)

    val all: List<Language> = listOf(
        language("en", "Latn", MACHINE, "English", "English",
            variant("en-US", "English (United States)", "English (United States)"),
            variant("en-GB", "English (United Kingdom)", "English (United Kingdom)"),
            variant("en-CA", "English (Canada)", "English (Canada)"),
            variant("en-AU", "English (Australia)", "English (Australia)"),
            variant("en-NZ", "English (New Zealand)", "English (New Zealand)"),
            variant("en-IE", "English (Ireland)", "English (Ireland)"),
            variant("en-IN", "English (India)", "English (India)"),
            variant("en-ZA", "English (South Africa)", "English (South Africa)")),
        language("zh-Hans", "Hans", MACHINE, "Chinese (Simplified)", "中文 (简体)",
            variant("zh-Hans-CN", "Chinese (Simplified, China)", "中文 (简体，中国)"),
            variant("zh-Hans-SG", "Chinese (Simplified, Singapore)", "中文 (简体，新加坡)")),
        language("zh-Hant", "Hant", MACHINE, "Chinese (Traditional)", "中文 (繁體)",
            variant("zh-Hant-TW", "Chinese (Traditional, Taiwan)", "中文 (繁體，台灣)")),
        language("hi", "Deva", MACHINE, "Hindi", "हिन्दी"),
        language("es", "Latn", MACHINE, "Spanish", "español",
            variant("es-ES", "Spanish (Spain)", "español (España)"),
            variant("es-MX", "Spanish (Mexico)", "español (México)"),
            variant("es-US", "Spanish (United States)", "español (Estados Unidos)"),
            variant("es-029", "Spanish (Caribbean)", "español (Caribe)"),
            variant("es-PE", "Spanish (Peru)", "español (Perú)"),
            variant("es-AR", "Spanish (Argentina)", "español (Argentina)"),
            variant("es-CL", "Spanish (Chile)", "español (Chile)")),
        language("ar", "Arab", MACHINE, "Arabic", "العربية",
            variant("ar-EG", "Arabic (Egypt)", "العربية (مصر)"),
            variant("ar-SY", "Arabic (Syria)", "العربية (سوريا)"),
            variant("ar-AE", "Arabic (United Arab Emirates)", "العربية (الإمارات العربية المتحدة)"),
            variant("ar-MA", "Arabic (Morocco)", "العربية (المغرب)"),
            variant("ar-IQ", "Arabic (Iraq)", "العربية (العراق)"),
            variant("ar-SD", "Arabic (Sudan)", "العربية (السودان)")),
        language("fr", "Latn", MACHINE, "French", "français",
            variant("fr-FR", "French (France)", "français (France)"),
            variant("fr-CA", "French (Canada)", "français (Canada)"),
            variant("fr-BE", "French (Belgium)", "français (Belgique)"),
            variant("fr-CH", "French (Switzerland)", "français (Suisse)"),
            variant("fr-002", "French (Africa)", "français (Afrique)")),
        language("bn", "Beng", MACHINE, "Bangla", "বাংলা",
            variant("bn-BD", "Bangla (Bangladesh)", "বাংলা (বাংলাদেশ)"),
            variant("bn-IN", "Bangla (India)", "বাংলা (ভারত)")),
        language("pt", "Latn", MACHINE, "Portuguese", "português",
            variant("pt-BR", "Portuguese (Brazil)", "português (Brasil)"),
            variant("pt-PT", "Portuguese (Portugal)", "português (Portugal)"),
            variant("pt-002", "Portuguese (Africa)", "português (África)")),
        language("id", "Latn", MACHINE, "Indonesian", "Indonesia"),
        language("ur", "Arab", MACHINE, "Urdu", "اردو",
            variant("ur-PK", "Urdu (Pakistan)", "اردو (پاکستان)"),
            variant("ur-IN", "Urdu (India)", "اردو (بھارت)")),
        language("ru", "Cyrl", MACHINE, "Russian", "русский"),
        language("de", "Latn", MACHINE, "German", "Deutsch",
            variant("de-DE", "German (Germany)", "Deutsch (Deutschland)"),
            variant("de-AT", "German (Austria)", "Deutsch (Österreich)"),
            variant("de-CH", "German (Switzerland)", "Deutsch (Schweiz)")),
        language("ja", "Jpan", MACHINE, "Japanese", "日本語"),
        language("pcm", "Latn", MACHINE, "Nigerian Pidgin", "Naijíriá Píjin"),
        language("mr", "Deva", MACHINE, "Marathi", "मराठी"),
        language("vi", "Latn", MACHINE, "Vietnamese", "Tiếng Việt"),
        language("te", "Telu", MACHINE, "Telugu", "తెలుగు"),
        language("sw", "Latn", MACHINE, "Swahili", "Kiswahili",
            variant("sw-TZ", "Swahili (Tanzania)", "Kiswahili (Tanzania)"),
            variant("sw-KE", "Swahili (Kenya)", "Kiswahili (Kenya)"),
            variant("sw-CD", "Swahili (Congo - Kinshasa)", "Kiswahili (Jamhuri ya Kidemokrasia ya Kongo)"),
            variant("swb-Latn", "Comorian (in Swahili)", null)),
        language("ha", "Latn", MACHINE, "Hausa", "Hausa"),
        language("tr", "Latn", MACHINE, "Turkish", "Türkçe",
            variant("tr-TR", "Turkish (Türkiye)", "Türkçe (Türkiye)"),
            variant("tr-CY", "Turkish (Cyprus)", "Türkçe (Kıbrıs)")),
        language("pnb-Arab", "Arab", MACHINE, "Western Punjabi", null),
        language("pa", "Guru", MACHINE, "Punjabi", "ਪੰਜਾਬੀ"),
        language("fil", "Latn", MACHINE, "Tagalog (Filipino)", "Filipino",
            variant("tl", "Tagalog", null)),
        language("ta", "Taml", MACHINE, "Tamil", "தமிழ்",
            variant("ta-IN", "Tamil (India)", "தமிழ் (இந்தியா)"),
            variant("ta-LK", "Tamil (Sri Lanka)", "தமிழ் (இலங்கை)"),
            variant("ta-SG", "Tamil (Singapore)", "தமிழ் (சிங்கப்பூர்)")),
        language("yue-Hant", "Hant", MACHINE, "Cantonese (Traditional)", "粵語 (繁體)",
            variant("yue-Hant-HK", "Cantonese (Traditional, Hong Kong SAR China)", "粵語 (繁體，中華人民共和國香港特別行政區)")),
        language("yue-Hans", "Hans", MACHINE, "Cantonese (Simplified)", "粤语 (简体)",
            variant("yue-Hans-CN", "Cantonese (Simplified, China)", "粤语 (简体，中华人民共和国)")),
        language("fa", "Arab", MACHINE, "Persian", "فارسی",
            variant("fa-IR", "Persian (Iran)", "فارسی (ایران)"),
            variant("fa-AF", "Persian (Afghanistan)", "فارسی (افغانستان)")),
        language("ko", "Kore", MACHINE, "Korean", "한국어",
            variant("ko-KR", "Korean (South Korea)", "한국어 (대한민국)"),
            variant("ko-KP", "Korean (North Korea)", "한국어 (조선민주주의인민공화국)")),
        language("th", "Thai", MACHINE, "Thai", "ไทย"),
        language("jv", "Latn", MACHINE, "Javanese", "Jawa"),
        language("it", "Latn", MACHINE, "Italian", "italiano",
            variant("it-IT", "Italian (Italy)", "italiano (Italia)"),
            variant("it-CH", "Italian (Switzerland)", "italiano (Svizzera)")),
        language("af", "Latn", MACHINE, "Afrikaans", "Afrikaans"),
        language("sq", "Latn", MACHINE, "Albanian", "shqip",
            variant("als", "Albanian (Tosk)", null),
            variant("aln", "Albanian (Gheg)", null)),
        language("am", "Ethi", MACHINE, "Amharic", "አማርኛ"),
        language("hy", "Armn", MACHINE, "Armenian", "հայերեն",
            variant("hy-AM", "Armenian (Armenia)", "հայերեն (Հայաստան)"),
            variant("hyw", "Armenian (Western)", null)),
        language("ay", "Latn", LOW_CONFIDENCE, "Aymara", null),
        language("az", "Latn", MACHINE, "Azerbaijani", "azərbaycan"),
        language("azb-Arab", "Arab", LOW_CONFIDENCE, "Azerbaijani (South)", null),
        language("bm", "Latn", LOW_CONFIDENCE, "Bambara", "bamanakan"),
        language("be", "Cyrl", MACHINE, "Belarusian", "беларуская"),
        language("bi", "Latn", LOW_CONFIDENCE, "Bislama", null),
        language("bs", "Latn", MACHINE, "Bosnian", "bosanski"),
        language("bg", "Cyrl", MACHINE, "Bulgarian", "български"),
        language("my", "Mymr", MACHINE, "Burmese", "မြန်မာ"),
        language("ca", "Latn", MACHINE, "Catalan", "català"),
        language("ny", "Latn", LOW_CONFIDENCE, "Chewa", null),
        language("hr", "Latn", MACHINE, "Croatian", "hrvatski"),
        language("cs", "Latn", MACHINE, "Czech", "čeština"),
        language("da", "Latn", MACHINE, "Danish", "dansk"),
        language("dv", "Thaa", LOW_CONFIDENCE, "Dhivehi", null),
        language("nl", "Latn", MACHINE, "Dutch", "Nederlands",
            variant("nl-NL", "Dutch (Netherlands)", "Nederlands (Nederland)"),
            variant("nl-BE", "Dutch (Belgium)", "Nederlands (België)"),
            variant("nl-SR", "Dutch (Suriname)", "Nederlands (Suriname)")),
        language("dz", "Tibt", LOW_CONFIDENCE, "Dzongkha", "རྫོང་ཁ"),
        language("et", "Latn", MACHINE, "Estonian", "eesti"),
        language("hif", "Latn", MACHINE, "Fiji Hindi", null),
        language("fj", "Latn", LOW_CONFIDENCE, "Fijian", null),
        language("fi", "Latn", MACHINE, "Finnish", "suomi"),
        language("ka", "Geor", MACHINE, "Georgian", "ქართული"),
        language("gil", "Latn", LOWEST_CONFIDENCE, "Gilbertese", null),
        language("el", "Grek", MACHINE, "Greek", "Ελληνικά",
            variant("el-GR", "Greek (Greece)", "Ελληνικά (Ελλάδα)"),
            variant("el-CY", "Greek (Cyprus)", "Ελληνικά (Κύπρος)")),
        language("gn", "Latn", LOWEST_CONFIDENCE, "Guarani", null),
        language("ht", "Latn", MACHINE, "Haitian Creole", null),
        language("he", "Hebr", MACHINE, "Hebrew", "עברית"),
        language("hu", "Latn", MACHINE, "Hungarian", "magyar"),
        language("is", "Latn", MACHINE, "Icelandic", "íslenska"),
        language("ga", "Latn", MACHINE, "Irish", "Gaeilge"),
        language("kk", "Cyrl", MACHINE, "Kazakh", "қазақ тілі"),
        language("km", "Khmr", LOW_CONFIDENCE, "Khmer", "ខ្មែរ"),
        language("rw", "Latn", LOW_CONFIDENCE, "Kinyarwanda", "Kinyarwanda"),
        language("rn", "Latn", LOW_CONFIDENCE, "Rundi", "Ikirundi"),
        language("ku", "Latn", MACHINE, "Kurdish", "kurdî"),
        language("ckb", "Arab", MACHINE, "Central Kurdish", "کوردیی ناوەندی"),
        language("ky", "Cyrl", MACHINE, "Kyrgyz", "кыргызча"),
        language("lo", "Laoo", LOW_CONFIDENCE, "Lao", "ລາວ"),
        language("lv", "Latn", MACHINE, "Latvian", "latviešu"),
        language("lt", "Latn", MACHINE, "Lithuanian", "lietuvių"),
        language("lb", "Latn", LOW_CONFIDENCE, "Luxembourgish", "Lëtzebuergesch"),
        language("mk", "Cyrl", MACHINE, "Macedonian", "македонски"),
        language("mg", "Latn", LOWEST_CONFIDENCE, "Malagasy", "Malagasy"),
        language("ms", "Latn", MACHINE, "Malay", "Melayu",
            variant("ms-MY", "Malay (Malaysia)", "Melayu (Malaysia)"),
            variant("ms-BN", "Malay (Brunei)", "Melayu (Brunei)"),
            variant("ms-SG", "Malay (Singapore)", "Melayu (Singapura)")),
        language("mt", "Latn", MACHINE, "Maltese", "Malti"),
        language("mi", "Latn", MACHINE, "Māori", "Māori"),
        language("mh", "Latn", LOWEST_CONFIDENCE, "Marshallese", null),
        language("mn", "Cyrl", MACHINE, "Mongolian", "монгол"),
        language("cnr", "Latn", MACHINE, "Montenegrin", null),
        language("mos", "Latn", LOWEST_CONFIDENCE, "Mooré", null),
        language("ne", "Deva", MACHINE, "Nepali", "नेपाली"),
        language("nd", "Latn", LOW_CONFIDENCE, "Northern Ndebele", "isiNdebele"),
        language("nso", "Latn", LOW_CONFIDENCE, "Northern Sotho", null),
        language("nb", "Latn", MACHINE, "Norwegian Bokmål", "norsk bokmål"),
        language("nn", "Latn", MACHINE, "Norwegian Nynorsk", "norsk nynorsk"),
        language("om", "Latn", LOW_CONFIDENCE, "Oromo", "Oromoo"),
        language("pau", "Latn", LOWEST_CONFIDENCE, "Palauan", null),
        language("ps", "Arab", MACHINE, "Pashto", "پښتو",
            variant("pbu", "Pashto (Northern)", null),
            variant("pbt", "Pashto (Southern)", null)),
        language("pl", "Latn", MACHINE, "Polish", "polski"),
        language("quz", "Latn", LOW_CONFIDENCE, "Quechua (Southern)", null,
            variant("qwh", "Quechua (Central)", null),
            variant("qug", "Quechua (Northern)", null)),
        language("ro", "Latn", MACHINE, "Romanian", "română",
            variant("ro-RO", "Romanian (Romania)", "română (România)"),
            variant("ro-MD", "Romanian (Moldova)", "română (Republica Moldova)")),
        language("sm", "Latn", LOW_CONFIDENCE, "Samoan", null),
        language("sg", "Latn", LOWEST_CONFIDENCE, "Sango", "Sängö"),
        language("sr", "Cyrl", MACHINE, "Serbian", "српски"),
        language("sr-Latn", "Latn", MACHINE, "Serbian (Latin)", "srpski (latinica)"),
        language("crs", "Latn", LOW_CONFIDENCE, "Seychellois Creole", null),
        language("sn", "Latn", LOW_CONFIDENCE, "Shona", "chiShona"),
        language("si", "Sinh", MACHINE, "Sinhala", "සිංහල"),
        language("sk", "Latn", MACHINE, "Slovak", "slovenčina"),
        language("sl", "Latn", MACHINE, "Slovenian", "slovenščina"),
        language("so", "Latn", MACHINE, "Somali", "Soomaali"),
        language("nr", "Latn", LOWEST_CONFIDENCE, "Southern Ndebele", null),
        language("st", "Latn", LOW_CONFIDENCE, "Southern Sotho", null),
        language("ss", "Latn", LOW_CONFIDENCE, "Swazi", null),
        language("sv", "Latn", MACHINE, "Swedish", "svenska",
            variant("sv-SE", "Swedish (Sweden)", "svenska (Sverige)"),
            variant("sv-FI", "Swedish (Finland)", "svenska (Finland)")),
        language("tg", "Cyrl", MACHINE, "Tajik", "тоҷикӣ"),
        language("zgh", "Tfng", LOWEST_CONFIDENCE, "Standard Moroccan Tamazight", "ⵜⴰⵎⴰⵣⵉⵖⵜ"),
        language("kab", "Latn", LOW_CONFIDENCE, "Kabyle", "Taqbaylit"),
        language("shi", "Tfng", LOWEST_CONFIDENCE, "Tachelhit", "ⵜⴰⵛⵍⵃⵉⵜ"),
        language("tzm", "Latn", LOWEST_CONFIDENCE, "Central Atlas Tamazight", "Tamaziɣt n laṭlaṣ"),
        language("tet", "Latn", MACHINE, "Tetum", null),
        language("ti", "Ethi", LOW_CONFIDENCE, "Tigrinya", "ትግርኛ"),
        language("tpi", "Latn", MACHINE, "Tok Pisin", null),
        language("to", "Latn", LOW_CONFIDENCE, "Tongan", "lea fakatonga"),
        language("ts", "Latn", LOW_CONFIDENCE, "Tsonga", null),
        language("tn", "Latn", LOW_CONFIDENCE, "Tswana", null),
        language("tk", "Latn", MACHINE, "Turkmen", "türkmen dili"),
        language("tvl", "Latn", LOWEST_CONFIDENCE, "Tuvaluan", null),
        language("uk", "Cyrl", MACHINE, "Ukrainian", "українська"),
        language("uz", "Latn", MACHINE, "Uzbek", "o‘zbek"),
        language("uz-Cyrl", "Cyrl", LOW_CONFIDENCE, "Uzbek (Cyrillic)", "ўзбекча (Кирил)"),
        language("ve", "Latn", LOWEST_CONFIDENCE, "Venda", null),
        language("xh", "Latn", MACHINE, "Xhosa", "IsiXhosa"),
        language("zu", "Latn", MACHINE, "Zulu", "isiZulu"),
    )

    /**
     * The listed language or variant tag that stands for [tag]: the tag itself where it is listed,
     * then the variant filed under another language's code (Tosk `als` under `sq`) that shares
     * the tag's code, otherwise the language with the same language code that is written in the same script, or its
     * variant for the same country. Android's own language screen offers countries the registry
     * does not list, and may add a number or calendar choice, which plays no part here.
     *
     * @param likelyScript the script the platform assumes for a language and country, asked when
     *   [tag] does not name one.
     * @return null where the app has no entry in that language and script.
     */
    fun closest(tag: String, likelyScript: (String) -> String, languages: List<Language> = all): String? {
        val wanted = LanguageTags.canonical(tag)
        if (wanted.isEmpty()) return null
        languages.asSequence()
            .flatMap { language -> sequenceOf(language.tag) + language.variants.map { it.tag } }
            .firstOrNull { LanguageTags.canonical(it) == wanted }
            ?.let { return it }
        val parsed = Locale.forLanguageTag(wanted)
        val code = LanguageTags.languageOf(wanted)
        val filed = languages.firstNotNullOfOrNull { base ->
            base.variants.firstOrNull {
                LanguageTags.languageOf(it.tag) == code && LanguageTags.languageOf(base.tag) != code &&
                    (parsed.script.isEmpty() || parsed.script == base.script)
            }
        }
        if (filed != null) return filed.tag
        val country = parsed.country
        val script = parsed.script.ifEmpty { likelyScript(listOf(code, country).filter { it.isNotEmpty() }.joinToString("-")) }
        val language = languages.firstOrNull { LanguageTags.languageOf(it.tag) == code && it.script == script }
            ?: return null
        val sameCountry = language.variants.firstOrNull {
            country.isNotEmpty() && LanguageTags.languageOf(it.tag) == code && Locale.forLanguageTag(it.tag).country == country
        }
        return sameCountry?.tag ?: language.tag
    }

    /**
     * [tag] under the base's language code where its own is that of a variant filed under another
     * code (Tosk `als` under `sq`), keeping everything after the code. Android picks resource
     * folders by language code, so `als-AL` is applied as `sq-AL`. Any other tag is returned as is.
     */
    fun underBaseCode(tag: String): String {
        val code = LanguageTags.languageOf(tag)
        val base = all.firstOrNull { language ->
            LanguageTags.languageOf(language.tag) != code &&
                language.variants.any { LanguageTags.languageOf(it.tag) == code }
        } ?: return tag
        return LanguageTags.languageOf(base.tag) + LanguageTags.canonical(tag).removePrefix(code)
    }

    /** The language that [tag] belongs to, as itself or as one of its variants. */
    fun find(tag: String): Language? = all.firstOrNull { it.covers(tag) }
}
