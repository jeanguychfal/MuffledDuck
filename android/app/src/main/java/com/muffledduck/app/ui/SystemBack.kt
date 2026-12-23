package com.muffledduck.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/** The phone's back button and gesture, while this is on screen. */
@Composable
internal fun SystemBack(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
}
