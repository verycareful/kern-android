// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.place

import android.net.Uri
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The kept places: across restarts, for the files used last, and by the file an address names. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaceStoreTest {

    private lateinit var dir: File
    private val kept get() = File(dir, "places.json")

    @Before
    fun makeDir() {
        dir = File("build/tmp/place-store-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    private fun uri(name: String): Uri = Uri.parse("content://other.app/$name")

    @Test
    fun aPlace_isThereAfterARestart() {
        PlaceStore(kept).apply {
            put(uri("a"), mapOf("page" to 79, "part" to 5))
            get(uri("a"))
        }
        assertEquals(mapOf("page" to 79, "part" to 5), PlaceStore(kept).get(uri("a")))
        assertEquals(emptyMap<String, Int>(), PlaceStore(kept).get(uri("b")))
    }

    @Test
    fun pastTheLimit_theFileUsedLongestAgo_isDropped() {
        val store = PlaceStore(kept, limit = 2)
        store.put(uri("a"), mapOf("page" to 1))
        store.put(uri("b"), mapOf("page" to 2))
        store.put(uri("a"), mapOf("page" to 3))
        store.put(uri("c"), mapOf("page" to 4))
        assertEquals(mapOf("page" to 3), store.get(uri("a")))
        assertEquals(emptyMap<String, Int>(), store.get(uri("b")))
        assertEquals(mapOf("page" to 4), store.get(uri("c")))
    }

    @Test
    fun aForgottenFile_hasNoPlace_afterARestartToo() {
        PlaceStore(kept).apply {
            put(uri("a"), mapOf("page" to 1))
            forget(uri("a"))
            assertEquals(emptyMap<String, Int>(), get(uri("a")))
        }
        assertEquals(emptyMap<String, Int>(), PlaceStore(kept).get(uri("a")))
    }

    @Test
    fun damagedPlaces_countAsNone_andNewOnesAreKept() {
        for (damaged in listOf("", "{", "[{\"file\":\"a\"}]", "[1]")) {
            kept.writeText(damaged)
            val store = PlaceStore(kept)
            assertEquals(emptyMap<String, Int>(), store.get(uri("a")))
            store.put(uri("a"), mapOf("page" to 1))
            store.get(uri("a"))
            assertEquals(mapOf("page" to 1), PlaceStore(kept).get(uri("a")))
        }
    }

    @Test
    fun aFileFromKernsList_andFromThePicker_isOneFile() {
        val path = "/storage/1234-5678/Books/a b.pdf"
        val picked = Uri.parse("content://com.android.externalstorage.documents/document/1234-5678%3ABooks%2Fa%20b.pdf")
        assertEquals(PlaceStore.keyOf(Uri.fromFile(File(path))), PlaceStore.keyOf(picked))
        assertEquals("content://other.app/a", PlaceStore.keyOf(uri("a")))
    }
}
