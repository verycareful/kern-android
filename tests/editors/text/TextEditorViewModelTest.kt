package dev.kern.editors.text

import android.net.Uri
import android.os.Looper
import androidx.compose.foundation.ExperimentalFoundationApi
import dev.kern.shared.DocumentFormat
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import dev.kern.R
import dev.kern.i18n.uiQuantity
import dev.kern.i18n.uiText
import dev.kern.shared.find.settle
import dev.kern.markdownbridge.KernkraftMarkdown
import java.time.Duration
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope

/** Load, edit, undo and save through the editor's ViewModel against a real file; which files get the preview. */
@OptIn(ExperimentalFoundationApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TextEditorViewModelTest {

    private lateinit var dir: File

    @Before
    fun makeDir() {
        dir = File("build/tmp/text-editor-vm-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        // The view models watch the text for as long as they live; ending them here keeps
        // that work out of the tests that run after these in the same process.
        created.forEach { it.viewModelScope.cancel() }
        dir.deleteRecursively()
    }

    private val created = mutableListOf<TextEditorViewModel>()

    private fun newViewModel() = TextEditorViewModel(RuntimeEnvironment.getApplication()).also {
        // kernkraft's names for the files these tests open; the library is absent on the JVM.
        it.language = { name, _ -> LANGUAGES[name.substringAfterLast('.', "")] }
        created += it
    }

    private fun open(name: String, bytes: ByteArray, format: DocumentFormat): Pair<TextEditorViewModel, File> {
        val file = File(dir, name).apply { writeBytes(bytes) }
        val vm = newViewModel()
        vm.render = { text, folder ->
            rendered += text to folder
            KernkraftMarkdown.Result.Ok(KernkraftMarkdown.Rendered("<p>$text</p>", false, false, false, emptyList()))
        }
        vm.start(Uri.fromFile(file.absoluteFile).toString(), format)
        waitFor { !vm.loading }
        return vm to file
    }

    /** What each render was asked for: the text and the folder images are read from. */
    private val rendered = mutableListOf<Pair<String, File?>>()

    private val TextEditorViewModel.body: String?
        get() = (preview as? KernkraftMarkdown.Result.Ok)?.rendered?.body

    /** Runs the main looper until [done] holds; the ViewModel's file work runs on background threads. */
    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            // Moves the main thread's clock too, so a pause in typing passes.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(POLL_MS))
            Thread.sleep(POLL_MS)
        }
    }

    private fun save(vm: TextEditorViewModel) {
        var result: Boolean? = null
        vm.save { ok, _ -> result = ok }
        waitFor { result != null }
        assertEquals(true, result)
    }

    @Test
    fun markdownFile_opensInPreview_unchanged() {
        val (vm, _) = open("readme.md", "# Title\r\n\r\nBody\r\n".toByteArray(), DocumentFormat.MARKDOWN)
        assertEquals(null, vm.error)
        assertTrue(vm.markdown)
        assertEquals(TextEditorViewModel.Mode.PREVIEW, vm.mode)
        assertEquals("# Title\n\nBody\n", vm.state.text.toString())
        assertFalse(vm.dirty)
        waitFor { vm.preview != null }
        assertEquals("<p># Title\n\nBody\n</p>", vm.body)
        assertEquals(listOf("# Title\n\nBody\n"), rendered.map { it.first })
        assertEquals(dir.canonicalFile, rendered.single().second?.canonicalFile)
    }

    @Test
    fun plainTextNamedMarkdown_getsThePreview_plainTextDoesNot() {
        assertTrue(open("notes.md", "x".toByteArray(), DocumentFormat.TEXT).first.markdown)
        val (plain, _) = open("notes.txt", "x".toByteArray(), DocumentFormat.TEXT)
        assertFalse(plain.markdown)
        assertEquals(TextEditorViewModel.Mode.EDIT, plain.mode)
    }

    @Test
    fun toolbarEdit_marksDirty_andSaveKeepsTheFilesLineEndings() {
        val (vm, file) = open("doc.md", "one\r\ntwo\r\n".toByteArray(), DocumentFormat.MARKDOWN)
        vm.showEditor()
        vm.apply { t, _, _ -> MarkdownFormatting.inline(t, 0, 3, MarkdownFormatting.Inline.BOLD) }
        assertEquals("**one**\ntwo\n", vm.state.text.toString())
        assertTrue(vm.dirty)
        save(vm)
        assertFalse(vm.dirty)
        assertArrayEquals("**one**\r\ntwo\r\n".toByteArray(), file.readBytes())
    }

    @Test
    fun toolbarEdit_canBeUndone_backToClean() {
        val (vm, _) = open("doc.md", "word".toByteArray(), DocumentFormat.MARKDOWN)
        vm.apply { t, _, _ -> MarkdownFormatting.inline(t, 0, 4, MarkdownFormatting.Inline.ITALIC) }
        assertTrue(vm.dirty)
        assertTrue(vm.canUndo)
        vm.undo()
        assertEquals("word", vm.state.text.toString())
        assertFalse(vm.dirty)
        assertTrue(vm.canRedo)
    }

    @Test
    fun typingAWord_isOneUndoStep_andUndoingToTheSavedTextIsClean() {
        val (vm, _) = open("a.txt", "x".toByteArray(), DocumentFormat.TEXT)
        "word".forEachIndexed { i, c -> vm.edit(1 + i, 1 + i, c.toString(), androidx.compose.ui.text.TextRange(2 + i), typed = true) }
        assertEquals("xword", vm.state.text.toString())
        assertTrue(vm.dirty)
        vm.undo()
        assertEquals("x", vm.state.text.toString())
        assertFalse(vm.dirty)
        assertFalse(vm.canUndo)
        vm.redo()
        assertEquals("xword", vm.state.text.toString())
        assertTrue(vm.dirty)
    }

    @Test
    fun freshlyLoadedFile_hasNothingToUndo() {
        val (vm, _) = open("a.txt", "text".toByteArray(), DocumentFormat.TEXT)
        assertFalse(vm.canUndo)
    }

    @Test
    fun preview_rendersTheEditedText() {
        val (vm, _) = open("doc.md", "first".toByteArray(), DocumentFormat.MARKDOWN)
        waitFor { vm.preview != null }
        vm.showEditor()
        vm.apply { t, _, _ -> MarkdownFormatting.heading(t, 0, 0) }
        vm.showPreview()
        waitFor { vm.body == "<p># first</p>" }
        assertEquals(listOf("first", "# first"), rendered.map { it.first })
    }

    @Test
    fun problems_fromTheRender_andThePage_comeByLine_untilTheNextRender() {
        val (vm, _) = open("doc.md", "a\nb\n![x](gone.png)\n".toByteArray(), DocumentFormat.MARKDOWN)
        val image = KernkraftMarkdown.Problem(3..3, "image_missing", "Image not found: gone.png")
        vm.render = { text, _ ->
            KernkraftMarkdown.Result.Ok(KernkraftMarkdown.Rendered("<p>$text</p>", false, false, false, listOf(image)))
        }
        vm.showEditor()
        vm.apply { t, _, _ -> MarkdownFormatting.heading(t, 0, 0) }
        vm.showPreview()
        waitFor { vm.problems.isNotEmpty() }
        val diagram = KernkraftMarkdown.Problem(1..2, "diagram", "Parse error")
        vm.onPageProblems(listOf(diagram))
        assertEquals(listOf(diagram, image), vm.problems)
        vm.showEditor()
        vm.apply { t, _, _ -> MarkdownFormatting.heading(t, 0, 0) }
        vm.showPreview()
        waitFor { vm.problems == listOf(image) }
    }

    @Test
    fun aProblemsLine_opensTheEditor_withTheCaretAtThatLine() {
        val (vm, _) = open("doc.md", "one\ntwo\nthree\n".toByteArray(), DocumentFormat.MARKDOWN)
        assertEquals(TextEditorViewModel.Mode.PREVIEW, vm.mode)
        vm.goToLine(3)
        assertEquals(TextEditorViewModel.Mode.EDIT, vm.mode)
        assertEquals(8, vm.state.selection.start)
        assertEquals(8, vm.jumpOffset)
        assertEquals(1, vm.jumpRevision)
        vm.goToLine(99)
        assertEquals(14, vm.jumpOffset)
    }

    @Test
    fun aSyntaxErrorsLine_isWorkedOutAgainstTheCheckedText() {
        val file = File(dir, "data.json").apply { writeText("{\n\n  \"a\": \n}") }
        val vm = newViewModel()
        vm.check = { _, text ->
            val error = text.indexOf('}')
            KernkraftMarkdown.Check.Ok(listOf(KernkraftMarkdown.SyntaxError(error, error + 1, "expected a value")))
        }
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.TEXT)
        waitFor { vm.syntaxErrorLines.isNotEmpty() }
        assertEquals(listOf(4), vm.syntaxErrorLines)
    }

    @Test
    fun aCaretMove_aloneIsNotCheckedAgain() {
        val file = File(dir, "data.json").apply { writeText("{\"a\": 1}") }
        val vm = newViewModel()
        var checks = 0
        vm.check = { _, _ ->
            checks++
            KernkraftMarkdown.Check.Ok(emptyList())
        }
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.TEXT)
        waitFor { checks == 1 }
        vm.select(3, 3)
        Snapshot.sendApplyNotifications()
        val until = System.currentTimeMillis() + 1_500
        while (System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(POLL_MS))
            Thread.sleep(POLL_MS)
        }
        assertEquals(1, checks)
    }

    @Test
    fun aJsonFile_isChecked_whenTypingPauses_andMarkdownAndTextAreNot() {
        val asked = mutableListOf<Pair<String, String>>()
        val file = File(dir, "data.json").apply { writeText("{\"a\": }") }
        val vm = newViewModel()
        vm.check = { format, text ->
            asked += format to text
            val error = text.indexOf('}')
            KernkraftMarkdown.Check.Ok(if (error >= 0 && !text.contains("1")) listOf(KernkraftMarkdown.SyntaxError(error, error + 1, "expected a value")) else emptyList())
        }
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.TEXT)
        waitFor { vm.syntaxErrors.isNotEmpty() }
        assertEquals("json", vm.syntaxFormat)
        assertEquals(listOf(KernkraftMarkdown.SyntaxError(6, 7, "expected a value")), vm.syntaxErrors)
        assertEquals(listOf(1), vm.syntaxErrorLines)
        vm.edit(6, 6, "1", androidx.compose.ui.text.TextRange(7), typed = true)
        // Compose sends this as it draws; the test has no screen.
        Snapshot.sendApplyNotifications()
        waitFor { vm.syntaxErrors.isEmpty() }
        assertEquals(listOf("json"), asked.map { it.first }.distinct())
        assertEquals(null, open("notes.txt", "x".toByteArray(), DocumentFormat.TEXT).first.syntaxFormat)
        assertEquals(null, open("notes.md", "x".toByteArray(), DocumentFormat.MARKDOWN).first.syntaxFormat)
    }

    @Test
    fun markdownSource_isColouredFromItsSpans_readAgainAfterAnEdit_andPlainTextIsNot() {
        val file = File(dir, "doc.md").apply { writeText("# T\n") }
        val vm = newViewModel()
        vm.render = { _, _ -> KernkraftMarkdown.Result.EngineMissing }
        vm.spans = { text -> listOf(KernkraftMarkdown.SourceSpan(0, text.length, "heading")) }
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.MARKDOWN)
        waitFor { vm.sourceSpans.isNotEmpty() }
        assertEquals(listOf(KernkraftMarkdown.SourceSpan(0, 4, "heading")), vm.sourceSpans)
        vm.edit(3, 3, "itle", androidx.compose.ui.text.TextRange(7), typed = true)
        Snapshot.sendApplyNotifications()
        waitFor { vm.sourceSpans.single().end == 8 }
        val (plain, _) = open("notes.txt", "# T\n".toByteArray(), DocumentFormat.TEXT)
        assertEquals(emptyList<KernkraftMarkdown.SourceSpan>(), plain.sourceSpans)
    }

    @Test
    fun aCodeFile_isColouredAndChecked_byItsLanguage_andPlainTextIsNot() {
        val file = File(dir, "main.rs").apply { writeText("fn main() { let x = 1 }\n") }
        val vm = newViewModel()
        vm.codeEngine = FakeCodeEngine(
            colours = { text, from, to -> listOf(KernkraftMarkdown.CodeSpan(from, minOf(to, text.indexOf(' ')), "keyword")) },
            errors = { text -> listOf(text.indexOf('}').let { KernkraftMarkdown.CodeError(it - 1, it - 1, missing = true, symbol = ";") }) },
        )
        vm.onPaintedPart(0, 24)
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.TEXT)
        waitFor { vm.codeErrors.isNotEmpty() && vm.sourceSpans.isNotEmpty() }
        assertEquals("rust", vm.codeLanguage?.id)
        assertEquals(null, vm.syntaxFormat)
        assertEquals(listOf(KernkraftMarkdown.SourceSpan(0, 2, "keyword")), vm.sourceSpans)
        assertEquals(listOf(KernkraftMarkdown.CodeError(21, 21, missing = true, symbol = ";")), vm.codeErrors)
        assertEquals(listOf(KernkraftMarkdown.SyntaxError(21, 21, ";")), vm.syntaxErrors)
        assertEquals(listOf(1), vm.syntaxErrorLines)
        val (plain, _) = open("notes.txt", "fn".toByteArray(), DocumentFormat.TEXT)
        assertEquals(null, plain.codeLanguage)
        assertEquals(emptyList<KernkraftMarkdown.SourceSpan>(), plain.sourceSpans)
    }

    @Test
    fun aCheckTheEngineRefuses_isTold_untilOneReadsTheText() {
        val file = File(dir, "data.json").apply { writeText("{") }
        val vm = newViewModel()
        vm.check = { _, text ->
            if (text == "{") KernkraftMarkdown.Check.Failed("Internal", "refused") else KernkraftMarkdown.Check.Ok(emptyList())
        }
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.TEXT)
        waitFor { vm.checkIncomplete }
        vm.edit(1, 1, "}", androidx.compose.ui.text.TextRange(2), typed = true)
        Snapshot.sendApplyNotifications()
        waitFor { !vm.checkIncomplete }
    }

    @Test
    fun codeNotReadToItsEnd_isTold_besideTheErrorsFound() {
        val file = File(dir, "main.rs").apply { writeText("fn main() {\n") }
        val vm = newViewModel()
        val error = KernkraftMarkdown.CodeError(11, 11, missing = true, symbol = "}")
        vm.codeEngine = FakeCodeEngine(errors = { listOf(error) }, complete = false)
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.TEXT)
        waitFor { vm.checkIncomplete }
        assertEquals(listOf(error), vm.codeErrors)
    }

    @Test
    fun missingFile_reportsAnError() {
        val vm = newViewModel()
        vm.start(Uri.fromFile(File(dir, "absent.md").absoluteFile).toString(), DocumentFormat.MARKDOWN)
        waitFor { !vm.loading }
        assertNotNull(vm.error)
    }

    @Test
    fun markdownFormat_alwaysPreviews() {
        assertTrue(TextEditorViewModel.isMarkdown(DocumentFormat.MARKDOWN, "document"))
    }

    @Test
    fun textFormat_previewsWhenTheNameSaysMarkdown() {
        assertTrue(TextEditorViewModel.isMarkdown(DocumentFormat.TEXT, "README.md"))
        assertTrue(TextEditorViewModel.isMarkdown(DocumentFormat.TEXT, "notes.MARKDOWN"))
        assertFalse(TextEditorViewModel.isMarkdown(DocumentFormat.TEXT, "notes.txt"))
        assertFalse(TextEditorViewModel.isMarkdown(DocumentFormat.TEXT, "guide.rst"))
        assertFalse(TextEditorViewModel.isMarkdown(DocumentFormat.TEXT, "no-extension"))
    }

    private fun openForFind(text: String): TextEditorViewModel =
        open("find.txt", text.toByteArray(), DocumentFormat.TEXT).first.also { it.find.open() }

    @Test
    fun find_listsSourceMatchesOnlyWhileOpen() {
        val vm = openForFind("cat Cat cat")
        vm.find.query = "cat"
        vm.search.settle()
        assertEquals(2, vm.matchCount)
        vm.find.matchCase = false
        vm.search.settle()
        assertEquals(3, vm.matchCount)
        vm.find.close()
        vm.search.settle()
        assertEquals(0, vm.matchCount)
    }

    @Test
    fun find_markdownPreviewCannotReplaceAndGreysTheToggles() {
        val (vm, _) = open("doc.md", "cat".toByteArray(), DocumentFormat.MARKDOWN)
        assertFalse(vm.canReplace)
        assertFalse(vm.supportsOptions)
        vm.showEditor()
        assertTrue(vm.canReplace)
        assertTrue(vm.supportsOptions)
    }

    @Test
    fun preview_countsWhatTheWebViewReportsWhileTheBarHasAQuery() {
        val (vm, _) = open("doc.md", "cat".toByteArray(), DocumentFormat.MARKDOWN)
        vm.find.query = "cat"
        assertEquals("", vm.previewQuery)
        vm.find.open()
        assertEquals("cat", vm.previewQuery)
        vm.onPreviewFindResult(4)
        assertEquals(4, vm.matchCount)
        vm.find.query = ""
        assertEquals(0, vm.matchCount)
    }

    @Test
    fun replaceCurrent_replacesOneMatchAsOneUndoStep() {
        val vm = openForFind("cat cat cat")
        vm.find.query = "cat"
        vm.find.replacement = "dog"
        vm.search.settle()
        vm.find.next(vm.matchCount)
        vm.replaceCurrent()
        assertEquals("cat dog cat", vm.state.text.toString())
        assertTrue(vm.dirty)
        vm.search.settle()
        assertEquals(2, vm.matchCount)
        vm.undo()
        assertEquals("cat cat cat", vm.state.text.toString())
        assertFalse(vm.dirty)
    }

    @Test
    fun replaceAll_replacesEveryMatchAsOneUndoStepAndReportsTheCount() {
        val vm = openForFind("a1 b22 c333")
        vm.find.regex = true
        vm.find.query = "([a-z])(\\d+)"
        vm.find.replacement = "\$2\$1"
        vm.replaceAll()
        assertEquals("1a 22b 333c", vm.state.text.toString())
        assertEquals(uiQuantity(R.plurals.find_replaced, 3), vm.find.message?.text)
        vm.undo()
        assertEquals("a1 b22 c333", vm.state.text.toString())
    }

    @Test
    fun emptyReplacement_deletesTheMatchesAndSaysSo() {
        val vm = openForFind("a cat, a cat")
        vm.find.query = " cat"
        vm.replaceAll()
        assertEquals("a, a", vm.state.text.toString())
        assertEquals(uiQuantity(R.plurals.find_deleted, 2), vm.find.message?.text)
    }

    @Test
    fun badReplacement_changesNothingAndShowsTheError() {
        val vm = openForFind("ab ab")
        vm.find.regex = true
        vm.find.query = "(a)b"
        vm.find.replacement = "\$5"
        vm.search.settle()
        vm.replaceAll()
        assertEquals("ab ab", vm.state.text.toString())
        assertTrue(vm.find.message!!.isError)
        vm.replaceCurrent()
        assertEquals("ab ab", vm.state.text.toString())
    }

    @Test
    fun aFileThatFailsToOpen_keepsItsName() {
        val (vm, _) = open("huge.txt", ByteArray(8 * 1024 * 1024 + 1) { 'a'.code.toByte() }, DocumentFormat.TEXT)
        assertNotNull(vm.error)
        assertEquals("huge.txt", vm.fileName)
    }

    @Test
    fun aFileOverTheLimit_isRefusedAsTooLarge_andOneAtTheLimitOpens() {
        val (over, _) = open("over.txt", ByteArray(TextEditorViewModel.MAX_FILE_BYTES + 1) { 'a'.code.toByte() }, DocumentFormat.TEXT)
        assertEquals(uiText(R.string.text_file_too_large), over.error)
        val (atLimit, _) = open("limit.txt", ByteArray(TextEditorViewModel.MAX_FILE_BYTES) { 'a'.code.toByte() }, DocumentFormat.TEXT)
        assertEquals(null, atLimit.error)
        assertEquals(TextEditorViewModel.MAX_FILE_BYTES, atLimit.state.text.length)
    }

    private companion object {
        val LANGUAGES = mapOf(
            "json" to KernkraftMarkdown.CodeLanguage("json", "JSON", "json"),
            "rs" to KernkraftMarkdown.CodeLanguage("rust", "Rust", null),
        )
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 5L
    }
}
