package com.muffledduck.app.ui

import android.app.Application
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.mix.MixSound
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What of the mix needs Android: the back button, a rotation and the sizes on a small phone. The rest is in the PC's
 * MixScreenTest, and the pictures are in ScreenshotTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = RecordToolTest.SMALL_PORTRAIT)
class MixTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = TestApp()
    private val mixer = app.record.mixer
    private val sounds: List<MixSound> get() = mixer.state.value.sounds

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun addRecordings() {
        for (name in listOf("take", "sax solo")) {
            FakeRecorderEngine.writeWav(File(app.folder, "$name.wav"), 3000)
        }
        app.record.start()
    }

    private fun show() {
        addRecordings()
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "edit") }
        compose.waitForIdle()
    }

    private fun mixOfOne() {
        show()
        click("mix_sounds")
        click("mix_add_take")
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun startATake() {
        compose.runOnUiThread { app.record.record() }
        compose.waitForIdle()
    }

    @Test
    fun backGoesFromTheListToTheMixThenToTheFirstScreen() {
        mixOfOne()
        click("mix_add")
        back()
        compose.onNodeWithTag("mix").assertIsDisplayed()
        back()
        compose.onNodeWithTag("edit_home").assertIsDisplayed()
        click("mix_sounds")
        compose.onNodeWithTag("mix").assertIsDisplayed()
        assertEquals(1, sounds.size)
    }

    @Test
    fun backFromAnEmptyListGoesToTheFirstScreen() {
        show()
        click("mix_sounds")
        back()
        compose.onNodeWithTag("edit_home").assertIsDisplayed()
    }

    // AC21

    @Test
    fun backDoesNothingInTheMixDuringATake() {
        mixOfOne()
        startATake()
        back()
        compose.onNodeWithTag("mix").assertIsDisplayed()
        compose.onNodeWithTag("mix_back").assertIsNotEnabled()
        compose.onNodeWithTag("mix_info").assertTextEquals("Stop recording to edit.")
        assertFalse(compose.activity.isFinishing)
    }

    // AC5

    @Test
    fun theMixSurvivesARotation() {
        addRecordings()
        var landscape = false
        var turn = false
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
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "edit")
            }
        }
        compose.waitForIdle()
        click("mix_sounds")
        click("mix_add_take")
        click("mix_later")
        compose.runOnUiThread {
            mixer.setLevel(sounds[0].id, -6)
            mixer.seekTo(1000)
        }
        val before = mixer.state.value
        turn = true
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("layout_landscape").assertExists()
        compose.onNodeWithTag("mix").assertIsDisplayed()
        assertEquals(before, mixer.state.value)
        assertEquals(1000L, mixer.positionMs.value)
    }

    // AC29

    @Test
    fun aLaneIsAlsoASliderAndEveryControlIsAtLeast48DpToTouch() {
        mixOfOne()
        val lane = "mix_lane_${sounds[0].id}"
        compose.onNodeWithTag(lane).assertContentDescriptionEquals("take, starts at 0:00.00, 0:10.00 long")
        compose.onNodeWithTag(lane).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag(lane).performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.waitForIdle()
        assertEquals(100L, sounds[0].startCs)
        val range = compose.onNodeWithTag(lane).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertTrue(range.current > 0f)
        for (tag in listOf("mix_back", "mix_save", "mix_mute", "mix_remove", "mix_earlier", "mix_later", "mix_add", "play_Mix")) {
            compose.onNodeWithTag(tag).assertTouchHeightIsEqualTo(48.dp)
        }
    }
}
