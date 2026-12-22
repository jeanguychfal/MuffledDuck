package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.muffledduck.app.ui.record.RenameDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@Composable
private fun Field(focused: Boolean, scroll: Boolean, selected: Boolean) {
    var typed by remember { mutableStateOf(TextFieldValue("old", if (selected) TextRange(0, 3) else TextRange(3))) }
    val focus = remember { FocusRequester() }
    Column(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
        OutlinedTextField(typed, { typed = it }, singleLine = true, modifier = Modifier.focusRequester(focus))
    }
    if (focused) {
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

@Composable
private fun InDialog(content: @Composable () -> Unit) {
    AlertDialog(onDismissRequest = {}, text = content, confirmButton = { Text("ok") })
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DiagRealTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { RenameDialog("old", emptyList(), {}, {}) }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DiagDialogFocusTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, false, false) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DiagDialogNoFocusTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(false, false, false) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DiagDialogSelectedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, false, true) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DiagDialogScrollTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, false) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DiagPlainFocusTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { Field(true, false, false) }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DiagManualClockTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.mainClock.autoAdvance = false
        compose.setContent { RenameDialog("old", emptyList(), {}, {}) }
        repeat(10) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }
}
