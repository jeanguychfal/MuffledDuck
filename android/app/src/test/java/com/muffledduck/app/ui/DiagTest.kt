package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.muffledduck.app.ui.record.RecordingList
import com.muffledduck.app.ui.record.RenameDialog
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private fun appWithFile(): TestApp {
    val app = TestApp()
    File(app.folder, "old.wav").writeText("3000")
    app.record.start()
    return app
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagQualifiersTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent { RenameDialog("old", emptyList(), {}, {}) }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagAppTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        val app = appWithFile()
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
        compose.onNodeWithTag("menu_old").performClick()
        compose.onNodeWithTag("menu_rename").performClick()
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagListTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        val app = appWithFile()
        compose.setContent { RecordingList(app.record, oneLine = false) }
        compose.onNodeWithTag("menu_old").performClick()
        compose.onNodeWithTag("menu_rename").performClick()
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagShellAndDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        val app = appWithFile()
        compose.setContent {
            MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record")
            RenameDialog("old", emptyList(), {}, {})
        }
        compose.waitForIdle()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class DiagMenuThenDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun idles() {
        compose.setContent {
            var open by remember { mutableStateOf(true) }
            var dialog by remember { mutableStateOf(false) }
            Box {
                DropdownMenu(expanded = open, onDismissRequest = {}) {
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        onClick = {
                            open = false
                            dialog = true
                        },
                        modifier = Modifier.testTag("menu_rename"),
                    )
                }
            }
            if (dialog) {
                RenameDialog("old", emptyList(), {}, {})
            }
        }
        compose.onNodeWithTag("menu_rename").performClick()
        compose.waitForIdle()
    }
}
