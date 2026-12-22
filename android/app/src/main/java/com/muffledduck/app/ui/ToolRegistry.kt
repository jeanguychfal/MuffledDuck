package com.muffledduck.app.ui

import com.muffledduck.app.ui.piano.PianoTool
import com.muffledduck.app.ui.record.RecordTool
import com.muffledduck.app.ui.settings.SettingsTool
import com.muffledduck.app.ui.spectrum.SpectrumTool
import com.muffledduck.app.ui.tuner.TunerTool

/** Every tool of the app, in navigation order. Past about 5 tools, move to a drawer or a "More" entry. */
object ToolRegistry {
    val tools: List<Tool> = listOf(TunerTool, SpectrumTool, RecordTool, PianoTool, SettingsTool)

    fun byId(id: String?): Tool? = tools.firstOrNull { it.id == id }
}
