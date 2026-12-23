package com.muffledduck.app.pc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import com.muffledduck.app.ui.ToolLayout

/**
 * Gives [content] a new state registry per [layout], filled with what the previous one saves: what the phone does on a
 * rotation. Only state saved under a name of its own is found again (ADR 0006, "Resizing the PC window").
 */
@Composable
internal fun KeepStateAcrossLayouts(layout: ToolLayout, content: @Composable () -> Unit) {
    val last = remember { arrayOfNulls<SaveableStateRegistry>(1) }
    key(layout) {
        val registry = remember { SaveableStateRegistry(last[0]?.performSave()) { true }.also { last[0] = it } }
        CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = content)
    }
}
