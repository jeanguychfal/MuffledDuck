package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.muffledduck.app.R
import com.muffledduck.app.ui.settings.InstrumentControls

/**
 * Landscape: the tool gets the whole area; its settings hide behind a ⚙ button that opens a
 * bottom sheet with the same controls as portrait.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheetHost(context: ToolContext, content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        content()
        IconButton(onClick = { open = true }, modifier = Modifier.align(Alignment.TopEnd).testTag("open_settings_sheet")) {
            Icon(painterResource(R.drawable.ic_tool_settings), contentDescription = stringResource(R.string.tool_settings))
        }
    }
    if (open) {
        ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            InstrumentControls(context.settings, Modifier.padding(16.dp).testTag("settings_sheet"))
        }
    }
}
