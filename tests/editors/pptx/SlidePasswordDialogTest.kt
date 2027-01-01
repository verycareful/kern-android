// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A new password is typed twice, and set only when the two agree. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class SlidePasswordDialogTest {

    @get:Rule
    val compose = createComposeRule()

    private fun label(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun type(tag: String, text: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
    }

    @Test
    fun a_new_password_is_set_only_once_both_entries_agree() {
        var set: String? = null
        compose.setContent { KernTheme { NewPasswordSheet(change = false, onSet = { set = it }, onDismiss = {}) } }
        compose.onAllNodesWithText(label(R.string.slides_password_set)).onLast().assertIsNotEnabled()
        type(PASSWORD_FIELD_TAG, "s3cret")
        type(PASSWORD_REPEAT_TAG, "s3cre")
        compose.onNodeWithText(label(R.string.slides_password_mismatch)).assertIsDisplayed()
        compose.onAllNodesWithText(label(R.string.slides_password_set)).onLast().assertIsNotEnabled()
        type(PASSWORD_REPEAT_TAG, "s3cret")
        compose.onAllNodesWithText(label(R.string.slides_password_set)).onLast().assertIsEnabled()
        compose.onAllNodesWithText(label(R.string.slides_password_set)).onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals("s3cret", set)
    }
}
