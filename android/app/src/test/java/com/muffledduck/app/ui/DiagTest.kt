package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Composable
private fun Field(focused: Boolean, scroll: Boolean, fill: Boolean) {
    var typed by remember { mutableStateOf("old") }
    val focus = remember { FocusRequester() }
    Column(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
        val width = if (fill) Modifier.fillMaxWidth() else Modifier
        OutlinedTextField(typed, { typed = it }, singleLine = true, modifier = width.focusRequester(focus))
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
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagBareTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(false, false, false) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagFocusTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, false, false) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagFillTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(false, false, true) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagScrollTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(false, true, false) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagFocusScrollTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, false) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagAllTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, true) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagNoDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { Field(true, true, true) }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagNoFieldTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Column(Modifier.verticalScroll(rememberScrollState())) { Text("x", Modifier.fillMaxWidth()) } } }
        compose.waitForIdle()
    }
}
