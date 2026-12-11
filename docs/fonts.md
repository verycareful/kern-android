# Bundled fonts

Kern has no network access, so it cannot download fonts at run time. Its typefaces ship inside the app as `.ttf` files in `res/font/`, and `src/shared/theme/Type.kt` builds the font families from them.

| Family | Weights | Files in `res/font/` | Used for |
|--------|---------|----------------------|----------|
| Outfit | 400, 500, 600, 700 | `outfit_regular.ttf`, `outfit_medium.ttf`, `outfit_semibold.ttf`, `outfit_bold.ttf` | All interface text |
| IBM Plex Mono | 400, 500, 600 | `ibm_plex_mono_regular.ttf`, `ibm_plex_mono_medium.ttf`, `ibm_plex_mono_semibold.ttf` | Metadata (sizes, dates, page counters) and monospaced editor text |
| Quicksand | 700 | `quicksand_bold.ttf` | The `kern` wordmark only |
| Sora | 400, 500 | `sora_regular.ttf`, `sora_medium.ttf` | EPUB body text in reading mode |

The Markdown preview cannot read `res/font/`, so it carries its own copies of Outfit (400 to 700) and IBM Plex Mono (400 and 600) in `assets/preview/fonts/`, loaded by `assets/preview/preview.css`. The copies are byte for byte the same as the files in `res/font/`; replace both when a font is updated.

## Scripts other than Latin

The bundled fonts are made for the Latin alphabet. A letter a bundled font lacks is drawn from the phone's system fonts, so in many of the app's languages some or all of the interface text appears in the phone's typeface.

## Licences

All four families are under the SIL Open Font License 1.1. Their licence texts are in `licenses/fonts/`, and each has a line in `licenses/index.tsv`, so they appear in Settings > Notices.

## Adding or replacing a font

1. Put the `.ttf` in `res/font/`. Android makes an `R.font.<name>` id from the file name, so it must be lower case with underscores only (`outfit_regular.ttf`, not `Outfit-Regular.ttf`).
2. Add it to its family in `Type.kt`.
3. For a new family, add its licence text to `licenses/fonts/` and a line to `licenses/index.tsv`.
