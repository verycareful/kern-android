// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.browser

import android.Manifest
import android.os.Environment
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import java.io.File
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The browser's list against real folders. API 26, where a plain permission gives access. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class FileBrowserViewModelTest {

    private val app get() = RuntimeEnvironment.getApplication()
    private val store = ViewModelStore()
    private lateinit var downloads: File
    private lateinit var documents: File
    private lateinit var vm: FileBrowserViewModel

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        downloads = folder(Environment.DIRECTORY_DOWNLOADS)
        documents = folder(Environment.DIRECTORY_DOCUMENTS)
        vm = FileBrowserViewModel(app)
        store.put("browser", vm)
    }

    @After
    fun tearDown() {
        store.clear()
        downloads.deleteRecursively()
        documents.deleteRecursively()
    }

    private fun folder(name: String): File =
        Environment.getExternalStoragePublicDirectory(name).apply {
            deleteRecursively()
            mkdirs()
        }

    private fun settle() {
        val end = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (vm.scanning) {
            check(System.nanoTime() < end) { "the scan did not end" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
    }

    private fun scan(documents: Boolean = true, downloads: Boolean = true) {
        vm.refresh(documents, downloads)
        settle()
    }

    private fun names() = vm.allDocs.map { it.name }.sorted()

    @Test
    fun aSecondRefresh_findsAddedChangedAndDeletedFiles() {
        File(downloads, "kept.txt").writeText("a")
        File(downloads, "gone.txt").writeText("a")
        scan()
        assertEquals(listOf("gone.txt", "kept.txt"), names())

        File(downloads, "new.txt").writeText("a")
        File(downloads, "gone.txt").delete()
        File(downloads, "kept.txt").writeText("longer")
        scan()
        assertEquals(listOf("kept.txt", "new.txt"), names())
        assertEquals(6L, vm.allDocs.first { it.name == "kept.txt" }.size)
    }

    @Test
    fun aVideoNamedTs_isLeftOut_andTypeScriptIsListed() {
        File(downloads, "clip.ts").writeBytes(ByteArray(188 * 4) { if (it % 188 == 0) 0x47 else 0 })
        File(downloads, "main.ts").writeText("Get(); // ".repeat(100))
        File(downloads, "empty.ts").writeText("")
        scan()
        assertEquals(listOf("empty.ts", "main.ts"), names())
    }

    @Test
    fun theListStaysOnScreen_whileTheSameFoldersAreReadAgain() {
        File(downloads, "a.txt").writeText("a")
        scan()
        assertFalse(vm.loading)

        // The scan of so few files may already have ended here, or not: the list shows either way.
        vm.refresh(scanDocuments = true, scanDownloads = true)
        assertFalse(vm.loading)
        assertEquals(listOf("a.txt"), names())
        settle()
    }

    @Test
    fun aFolderSwitchedOffDuringAScan_isLeftOut() {
        File(downloads, "down.txt").writeText("a")
        File(documents, "doc.txt").writeText("a")
        vm.refresh(scanDocuments = true, scanDownloads = true)
        vm.refresh(scanDocuments = true, scanDownloads = false)
        settle()
        assertEquals(listOf("doc.txt"), names())
        assertFalse(vm.loading)
    }

    @Test
    fun aFileDeletedDuringAScan_doesNotComeBack() {
        File(downloads, "a.txt").writeText("a")
        scan()
        val doc = vm.allDocs.single()
        vm.refresh(scanDocuments = true, scanDownloads = true)
        assertTrue(vm.delete(doc))
        settle()
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun accessLostDuringAScan_leavesNoList() {
        File(downloads, "a.txt").writeText("a")
        vm.refresh(scanDocuments = true, scanDownloads = true)
        shadowOf(app).denyPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        vm.refresh(scanDocuments = true, scanDownloads = true)
        settle()
        assertEquals(emptyList<String>(), names())
        assertFalse(vm.hasAccess)
        assertFalse(vm.loading)
    }
}
