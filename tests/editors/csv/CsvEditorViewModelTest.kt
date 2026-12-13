package dev.kern.editors.csv

import android.net.Uri
import android.os.Looper
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Opening a CSV file through the editor's ViewModel. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CsvEditorViewModelTest {

    private lateinit var dir: File

    @Before
    fun makeDir() {
        dir = File("build/tmp/csv-editor-vm-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
    }

    @Test
    fun aFileThatCannotBeRead_keepsItsName() {
        val folder = File(dir, "folder.csv").apply { mkdirs() }
        val vm = CsvEditorViewModel(RuntimeEnvironment.getApplication())
        vm.start(Uri.fromFile(folder.absoluteFile).toString())
        waitFor { !vm.loading }
        assertNotNull(vm.error)
        assertEquals("folder.csv", vm.fileName)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 5L
    }
}
