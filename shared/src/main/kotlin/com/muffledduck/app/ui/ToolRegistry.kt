package com.muffledduck.app.ui

import com.muffledduck.app.ui.edit.EditTool
import com.muffledduck.app.ui.piano.PianoTool
import com.muffledduck.app.ui.record.RecordTool
import com.muffledduck.app.ui.settings.SettingsTool
import com.muffledduck.app.ui.spectrum.SpectrumTool
import com.muffledduck.app.ui.tuner.TunerTool

/** Every tool of the app, in navigation order. Six is the most that fit: a seventh needs another way to choose. */
object ToolRegistry {
    val tools: List<Tool> = listOf(TunerTool, SpectrumTool, RecordTool, EditTool, PianoTool, SettingsTool)

    fun byId(id: String?): Tool? = tools.firstOrNull { it.id == id }
}
