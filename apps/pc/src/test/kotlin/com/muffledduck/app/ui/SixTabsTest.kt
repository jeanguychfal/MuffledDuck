package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.fakes.FakeRecorderEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Six tabs, as the app will have them, with stand-in tools: the bar, the rail, and a tool that changes the tab. */
@OptIn(ExperimentalTestApi::class)
class SixTabsTest {
    private val app = TestApp()

    /** What the microphone did at the moment of the request, before anything was drawn again. */
    private var runningAfterOpen: Boolean? = null

    private val names = listOf("Tuner", "Spectrum", "Record", "Edit", "Piano", "Settings")

    private val tools: List<Tool> = names.map { name ->
        val id = name.lowercase()
        val content: @Composable (ToolContext) -> Unit = {
            val openTool = LocalOpenTool.current
            Column {
                for (target in listOf("record", "edit", "nothing")) {
                    Button(
                        onClick = {
                            openTool(target)
                            runningAfterOpen = app.tuner.running
                        },
                        modifier = Modifier.testTag("go_$target"),
                    ) { Text("go $target") }
                }
            }
        }
        val needs = when (name) {
            "Tuner" -> setOf(AudioNeed.TunerReadings)
            "Record" -> setOf(AudioNeed.InputLevel)
            else -> emptySet()
        }
        Tool(id, Phrase(name), ToolIcons.settings, needs, hasSettingsSheet = false, portrait = content, landscape = content)
    }

    private fun DesktopComposeUiTest.show(
        width: Int,
        height: () -> Int,
        fontScale: Float = 1f,
        initial: String = "tuner",
        shown: List<Tool> = tools,
        /** The window's real height, where it is less than the one that the shell is told. */
        real: () -> Int = height,
    ) {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(Modifier.height(real().dp)) {
                    AppShell(app.context, width, height(), onRequestMicPermission = {}, initialToolId = initial, tools = shown)
                }
            }
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.label(name: String) =
        onNode(hasText(name) and hasAnyAncestor(hasTestTag("nav_${name.lowercase()}")), useUnmergedTree = true)

    private fun DesktopComposeUiTest.textLayout(name: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        label(name).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    /** The size of a name as it is drawn, in dp. */
    private fun DesktopComposeUiTest.nameSize(name: String): Float {
        val input = textLayout(name).layoutInput
        return with(input.density) { input.style.fontSize.toDp().value }
    }

    private fun DesktopComposeUiTest.item(name: String) = onNodeWithTag("nav_${name.lowercase()}").getBoundsInRoot()

    private fun assertInside(what: String, inner: DpRect, width: Int, height: Int) {
        assertTrue("$what starts outside: $inner", inner.left >= 0.dp && inner.top >= 0.dp)
        assertTrue("$what ends outside: $inner", inner.right <= width.dp && inner.bottom <= height.dp)
    }

    /** Every tab: in the window, its name whole on one line, inside its tab and at least 10 dp high. */
    private fun DesktopComposeUiTest.assertAllTabs(width: Int, height: Int) {
        for (name in names) {
            onNodeWithTag("nav_${name.lowercase()}").assertIsDisplayed()
            val item = item(name)
            assertInside("The tab $name", item, width, height)
            val text = textLayout(name)
            assertEquals("$name is on several lines", 1, text.lineCount)
            assertFalse("$name is cut", text.hasVisualOverflow)
            assertTrue("$name is too small: ${nameSize(name)} dp", nameSize(name) >= 9.99f)
            val label = label(name).getBoundsInRoot()
            assertTrue("The name $name leaves its tab: $label in $item", label.top >= item.top && label.bottom <= item.bottom)
        }
    }

    private fun bar(fontScale: Float) = runDesktopComposeUiTest(360, 640) {
        show(360, { 640 }, fontScale)
        onNodeWithTag("layout_portrait").assertIsDisplayed()
        assertAllTabs(360, 640)
    }

    @Test
    fun sixTabsFitTheBarAtNormalTextSize() = bar(1f)

    @Test
    fun sixTabsFitTheBarWithTextAt150Percent() = bar(1.5f)

    @Test
    fun sixTabsFitTheBarWithTextAt200Percent() = bar(2f)

    @Test
    fun aNameIsNeverSmallerThan10Dp() = runDesktopComposeUiTest(240, 640) {
        show(240, { 640 }, fontScale = 2f)
        assertEquals(10f, nameSize("Spectrum"), 0.05f)
    }

    @Test
    fun fiveTabsKeepTheMarginsOfMaterial() = runDesktopComposeUiTest(360, 640) {
        show(360, { 640 }, fontScale = 1.5f, shown = tools.filter { it.id != "edit" })
        val item = item("Spectrum")
        val widest = textLayout("Spectrum").layoutInput.constraints.maxWidth
        assertEquals("4 dp on each side of a name", (item.right - item.left).value - 8f, widest.toFloat(), 1f)
    }

    /** 336 dp is the room of a window of 360 with a status bar of 24. */
    private fun lowRail(fontScale: Float) = runDesktopComposeUiTest(640, 336) {
        show(640, { 336 }, fontScale)
        onNodeWithTag("layout_landscape").assertIsDisplayed()
        assertAllTabs(640, 336)
        for (name in names) {
            val item = item(name)
            assertEquals("The height of $name", 51f, (item.bottom - item.top).value, 0.5f)
            assertEquals("The size of $name", 12f, nameSize(name), 0.05f)
        }
    }

    @Test
    fun sixTabsFitALowRailAtNormalTextSize() = lowRail(1f)

    @Test
    fun sixTabsFitALowRailWithTextAt150Percent() = lowRail(1.5f)

    @Test
    fun sixTabsFitALowRailWithTextAt200Percent() = lowRail(2f)

    /** What a configuration calls the height may count the status bar: the rail measures what it has. */
    @Test
    fun theRailGoesByTheHeightItHasNotByTheOneTheShellIsTold() = runDesktopComposeUiTest(640, 336) {
        show(640, { 360 }, real = { 336 })
        assertAllTabs(640, 336)
        val item = item("Edit")
        assertEquals("Going by 360 dp, the tabs would be 55 dp high", 51f, (item.bottom - item.top).value, 0.5f)
    }

    @Test
    fun aRailWithRoomStaysAsItWas() = runDesktopComposeUiTest(1000, 640) {
        show(1000, { 640 }, fontScale = 1.5f)
        assertAllTabs(1000, 640)
        val item = item("Edit")
        assertTrue("A tab keeps Material's height: $item", item.bottom - item.top >= 56.dp)
        assertEquals("Its name grows with the text", 18f, nameSize("Edit"), 0.05f)
    }

    @Test
    fun theRailFollowsAWindowThatIsMadeLower() {
        var height by mutableStateOf(520)
        runDesktopComposeUiTest(1000, 640) {
            show(1000, { height }, fontScale = 2f)
            height = 336
            waitForIdle()
            assertAllTabs(1000, 336)
            for (name in names) {
                assertEquals("The size of $name", 12f, nameSize(name), 0.05f)
            }
        }
    }

    @Test
    fun aToolGoesToAnotherTabAndItsNeedsApplyAtOnce() = runDesktopComposeUiTest(360, 640) {
        show(360, { 640 })
        assertTrue("the tuner listens", app.tuner.running)
        onNodeWithTag("go_edit").performClick()
        waitForIdle()
        assertEquals("the microphone is closed before the click ends", false, runningAfterOpen)
        onNodeWithTag("tool_edit").assertIsDisplayed()
        assertFalse(app.tuner.running)
        onNodeWithTag("go_record").performClick()
        waitForIdle()
        assertEquals("the microphone is open before the click ends", true, runningAfterOpen)
        onNodeWithTag("tool_record").assertIsDisplayed()
    }

    @Test
    fun anUnknownTabChangesNothing() = runDesktopComposeUiTest(360, 640) {
        show(360, { 640 })
        onNodeWithTag("go_nothing").performClick()
        waitForIdle()
        onNodeWithTag("tool_tuner").assertIsDisplayed()
        assertTrue(app.tuner.running)
    }

    @Test
    fun aSoundThatIsOpenKeepsNoMicrophoneFromTheRecordTab() = runDesktopComposeUiTest(360, 640) {
        FakeRecorderEngine.writeWav(File(app.folder, "guitar_E2.wav"), 3000)
        app.controllers.start()
        app.controllers.tracks.open(app.record.recordings.value!!.single())
        show(360, { 640 }, initial = "edit")
        assertEquals("guitar_E2", app.controllers.tracks.state.value.current?.recording?.name)
        assertFalse(app.tuner.running)
        onNodeWithTag("go_record").performClick()
        waitForIdle()
        onNodeWithTag("tool_record").assertIsDisplayed()
        assertEquals("the list has its meter", true, runningAfterOpen)
    }
}
