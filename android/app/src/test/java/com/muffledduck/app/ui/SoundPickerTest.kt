package com.muffledduck.app.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.muffledduck.app.edit.ImportState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The phone's picker, with a registry that shows nothing and answers when the test says. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class SoundPickerTest {
    private class Picker : ActivityResultRegistry(), ActivityResultRegistryOwner {
        val launches = mutableListOf<Int>()
        val inputs = mutableListOf<Any?>()
        var missing = false

        override val activityResultRegistry: ActivityResultRegistry get() = this

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            if (missing) {
                throw ActivityNotFoundException("no app")
            }
            launches.add(requestCode)
            inputs.add(input)
        }
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = TestApp()
    private val picker = Picker()

    private fun content(): @Composable () -> Unit = {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
            MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "edit")
        }
    }

    private fun tapImport() {
        compose.onNodeWithTag("import_button").performClick()
        compose.waitForIdle()
    }

    /** Null: the picker was closed without a choice. */
    private fun answer(uri: Uri?) {
        compose.runOnUiThread { picker.dispatchResult(picker.launches.last(), uri) }
        compose.waitForIdle()
    }

    // AC24

    @Test
    fun aSecondTapWhileItIsOpenDoesNothingAndClosingItChangesNothing() {
        app.controllers.start()
        compose.setContent(content())

        tapImport()
        tapImport()

        assertEquals(1, picker.launches.size)
        assertArrayEquals(arrayOf("*/*"), picker.inputs.single() as Array<*>)

        answer(null)

        assertEquals(ImportState(), app.controllers.importer.state.value)
        assertTrue(app.record.recordings.value!!.isEmpty())
        tapImport()
        assertEquals(2, picker.launches.size)
    }

    @Test
    fun withoutAnAppToChooseFilesNothingHappensAndTheButtonStillWorks() {
        app.controllers.start()
        compose.setContent(content())
        picker.missing = true

        tapImport()
        assertEquals(ImportState(), app.controllers.importer.state.value)

        picker.missing = false
        tapImport()
        assertEquals(1, picker.launches.size)
    }

    @Test
    fun theAnswerIsImportedAfterARotationAndAfterTheScreenWasRecreated() {
        app.controllers.start()
        var landscape = false
        var turn = false
        val screen = content()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DisposableEffect(Unit) {
                onDispose {
                    if (turn) {
                        landscape = true
                    }
                }
            }
            val configuration = Configuration(LocalConfiguration.current)
            if (landscape) {
                configuration.screenWidthDp = 891
                configuration.screenHeightDp = 411
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) { screen() }
        }
        tapImport()

        turn = true
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("layout_landscape").assertIsDisplayed()
        // No file of this app answers: the import ends, with a name nobody gave.
        answer(Uri.parse("content://com.muffledduck.app.none/1"))

        assertTrue(app.controllers.importer.state.value.problem != null)
        // The screen that was recreated does not think that the picker is still open.
        tapImport()
        assertEquals(2, picker.launches.size)
    }
}
