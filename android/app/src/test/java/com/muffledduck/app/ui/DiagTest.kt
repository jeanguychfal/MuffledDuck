package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.window.Dialog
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
import org.robolectric.annotation.GraphicsMode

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
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-port-mdpi")
class DiagMdpiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, true) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w360dp-h640dp-port-mdpi")
class DiagSmallMdpiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, true) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w640dp-h360dp-land-mdpi")
class DiagLandMdpiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, true) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "xhdpi")
class DiagDefaultXhdpiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, true) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w360dp-h640dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiagNativeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, true) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w360dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiagNativeMdpiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, true) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-port-xxhdpi")
class DiagBasicTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { Dialog(onDismissRequest = {}) { BasicTextField("old", {}) } }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class DiagLegacyTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { InDialog { Field(true, true, true) } }
        compose.waitForIdle()
    }
}
