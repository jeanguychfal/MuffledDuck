package com.muffledduck.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/** The app on the phone: [AppShell] at the size of the screen's configuration. */
@Composable
fun MuffledDuckApp(
    context: ToolContext,
    onRequestMicPermission: () -> Unit,
    initialToolId: String? = null,
    onLayoutChanged: (ToolLayout) -> Unit = {},
    tools: List<Tool> = ToolRegistry.tools,
    onKeepScreenOn: (Boolean) -> Unit = {},
) {
    val configuration = LocalConfiguration.current
    AppShell(
        context,
        widthDp = configuration.screenWidthDp,
        heightDp = configuration.screenHeightDp,
        onRequestMicPermission = onRequestMicPermission,
        initialToolId = initialToolId,
        onLayoutChanged = onLayoutChanged,
        tools = tools,
        onKeepScreenOn = onKeepScreenOn,
    )
}
