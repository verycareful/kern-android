# Kern slides bridge (kernkraft native engine)

Kern Android's presentation screen shows and edits presentations with the slides engine of
[verycareful/kernkraft](https://github.com/verycareful/kernkraft), through JNI, in the same
`libkernkraft_jni.so` as the [PDF bridge](../pdf-bridge/README.md).

| Side | File | What it holds |
|---|---|---|
| Kotlin | [KernkraftSlides.kt](KernkraftSlides.kt) | The `external` declarations, bound to `Java_dev_kern_slidesbridge_KernkraftSlides_*` |
| Kotlin | [SlidesDeck.kt](SlidesDeck.kt) | The types and the `SlidesDeck` interface the editor is written against |
| Kotlin | [KernkraftDeck.kt](KernkraftDeck.kt) | `SlidesDeck` over the natives: builds each request and reads each answer |
| Rust | `crates/kernkraft-jni` in kernkraft | The exports |

Every call is one JSON object in and one out. A slide is a list of layers, one per object, each
drawn on its own as premultiplied RGBA into a direct buffer and drawn again only when its
revision changes. Caret, selection and hit testing are answered in slide points before the
object is turned, and text offsets are UTF-16. A refused call throws `SlidesException` with the
engine's kind, such as `Outdated`, `NoText` or `Cancelled`.

The editor works on a copy of the file in the app's cache. A save writes the copy and then
writes it back to the file it came from, only if that file has not changed since. A copy that
could not be written back stays in the cache.

An old `.ppt`, `.pps` or `.pot` file is read into a new deck and is never written: saving it writes a `.pptx` (or a
`.pptm` where it holds macros) that the user picks, and the deck stays with that file. A protected deck asks for its
password, which is not stored.

## Building

The library is built as the [PDF bridge](../pdf-bridge/README.md#building-the-so) describes.
Without it in the APK the presentation screen says the engine is not bundled.

## Tests

`tests/slides-bridge/SlidesWireTest.kt` covers the requests and answers on the JVM.
`tests/slides-bridge/KernkraftDeckEngineTest.kt` runs them through the real library and is
skipped unless a host build of it is on `java.library.path`. The editor tests under
`tests/editors/pptx/` use a fake deck.

## Licence

Bridge code is AGPL-3.0 (see the root `LICENSE`). The kernkraft source offer and the notices
for what is compiled into the library are in `licenses/kernkraft/`.
