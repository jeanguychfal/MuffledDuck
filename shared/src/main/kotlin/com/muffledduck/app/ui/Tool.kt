package com.muffledduck.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.edit.ImportController
import com.muffledduck.app.projects.ProjectsController
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.settings.SettingsStore
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.wiring.AppControllers

/** What a tool's screen may use: results to read and commands to send. It owns no resources. */
class ToolContext(
    val audio: AudioController,
    val settings: SettingsStore,
    val controllers: AppControllers,
    val platform: AppPlatform = AppPlatform(),
) {
    val record: RecordController get() = controllers.record
    val tracks: TracksController get() = controllers.tracks
    val importer: ImportController get() = controllers.importer
    val projects: ProjectsController get() = controllers.projects
}

/**
 * One tool of the toolbox: an id, a title, an icon, a portrait and a landscape layout, and the
 * engine results it needs. The app shell builds its navigation from [ToolRegistry]; adding a tool
 * means writing one of these and adding it to the list.
 */
class Tool(
    val id: String,
    val title: Phrase,
    val icon: ImageVector,
    val needs: Set<AudioNeed>,
    /** Whether the landscape layout hides the settings behind the ⚙ button. */
    val hasSettingsSheet: Boolean,
    val portrait: @Composable (ToolContext) -> Unit,
    val landscape: @Composable (ToolContext) -> Unit,
)

/** Goes to the tab of the tool with this id; an unknown id does nothing. Given by [AppShell]. Main thread. */
internal val LocalOpenTool = staticCompositionLocalOf<(id: String) -> Unit> { {} }
