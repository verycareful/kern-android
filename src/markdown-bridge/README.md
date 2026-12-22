# Kern Markdown bridge (kernkraft)

Kern Android's Markdown preview gets its page from kernkraft, the shared Rust library of
[verycareful/kernkraft](https://github.com/verycareful/kernkraft), through JNI, as Kern
Desktop does through Tauri: both apps show one rendering and one preview page. The text
editor gets its Markdown colours (`nativeSourceSpans`), its JSON, TOML, YAML and XML
errors (`nativeSyntaxCheck`), and a code file's language, colours and syntax errors
(`nativeCodeLanguage`, `nativeCodeOpen`, `nativeCodeEdit`, `nativeCodeHighlight`,
`nativeCodeCheck`, `nativeCodeClose`) the same way. A code file stays open in kernkraft while
it is edited: `src/editors/text/CodeDocument.kt` sends each change and asks only for the part
around the screen. kernkraft is AGPL-3.0, like Kern Android, so the bridge files carry the AGPL-3.0 header only.

## The two halves

| Side | File | Symbol |
|---|---|---|
| Kotlin | [KernkraftMarkdown.kt](KernkraftMarkdown.kt) | `dev.kern.markdownbridge.KernkraftMarkdown` |
| Rust | `crates/kernkraft-jni` in kernkraft | `Java_dev_kern_markdownbridge_KernkraftMarkdown_*` |

The natives live in the same `libkernkraft_jni.so` as the PDF engine (see
[../pdf-bridge/README.md](../pdf-bridge/README.md), which says how it is built); each object
loads it, and a second load is a no-op. They are bound by name, and R8 keeps them through the
native-methods rule of `proguard-android-optimize.txt`. Every call is one JSON object in and
one JSON object out; `crates/kernkraft-jni/src/markdown.rs` in kernkraft documents the
requests (`src/syntax.rs` the syntax check, `src/code.rs` the code calls), and requests with
unknown fields are refused.

When the library is absent (a local debug build without it, or a JVM unit test),
`KernkraftMarkdown.available` is false: a render or a check answers `EngineMissing`, so the
preview can say the engine is missing instead of showing a blank page, and the source is left
uncoloured.

The editor finds a file's check format through `nativeCodeLanguage`. A library built before
the code calls (kernkraft before 0.2.13.0.54, such as a stale `jniLibs/` in a local build)
lacks it, so the language lookup answers nothing and the JSON, TOML, YAML and XML check is
skipped too, though that library could run it. One from before 0.2.13.0.72 has no open files,
so code is left uncoloured and unchecked, and the notice above the text says that it was not
checked. CI and release builds use the pinned kernkraft, so only such local builds are
affected; rebuilding the library fixes it.
