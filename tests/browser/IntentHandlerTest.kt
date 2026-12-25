// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.browser

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import dev.kern.shared.DocumentFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IntentHandlerTest {

    /** A provider whose addresses end in a number, so the name is only in its columns. */
    class Named : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
                addRow(arrayOf<Any>(uri.getQueryParameter("name").orEmpty()))
            }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun view(uri: String, type: String?) = IntentHandler.resolve(
        context,
        Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), type),
    )

    private fun named(name: String): String {
        Robolectric.setupContentProvider(Named::class.java, "named")
        return "content://named/1000?name=$name"
    }

    @Test
    fun a_csv_labelled_as_excel_opens_as_csv() {
        val opened = view(named("table.csv"), "application/vnd.ms-excel") as IntentHandler.Opened.Editor
        assertEquals(DocumentFormat.CSV, opened.format)
    }

    @Test
    fun a_doc_file_gets_the_plain_message() {
        assertEquals(IntentHandler.Opened.OldOffice, view("file:///sdcard/report.doc", "application/msword"))
        assertEquals(IntentHandler.Opened.OldOffice, view(named("sheet.xls"), "application/vnd.ms-excel"))
    }

    @Test
    fun a_type_kern_does_not_know_opens_the_browser_as_before() {
        assertNull(view("file:///sdcard/archive.zip", "application/zip"))
        assertNull(IntentHandler.resolve(context, Intent(Intent.ACTION_MAIN)))
    }
}
