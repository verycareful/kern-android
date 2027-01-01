# Book bridge

The Kotlin side of kernkraft's EPUB engine (`kernkraft-epub`, through `kernkraft-jni`). The engine owns a book's text and
structure: reading, editing, undo, chapters and saving. Kern draws the blocks it is given and sends back changes.

- `KernkraftEpub.kt`: the native declarations.
- `Book.kt`: the types, and the `Book` interface the editor works against.
- `KernkraftBook.kt`: that interface over the engine, one JSON object in and one out.

The library is built as `src/pdf-bridge/README.md` says.
