package com.muffledduck.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.muffledduck.app.settings.ThemeMode

object TunerColors {
    val InTune = Color(0xFF4CC870)
    val Close = Color(0xFFF2B33D)
    val Off = Color(0xFFEF5A4C)
    val NoAdvice = Color(0xFF8DB8FF)

    /** Green within ±5 cents, amber within ±15, red beyond; blue when no advice is given (piano). */
    fun forCents(cents: Float, advice: Boolean): Color = when {
        !advice -> NoAdvice
        kotlin.math.abs(cents) <= 5f -> InTune
        kotlin.math.abs(cents) <= 15f -> Close
        else -> Off
    }
}

private val Dark = darkColorScheme(primary = Color(0xFFF2C14E), secondary = Color(0xFF8DB8FF))
private val Light = lightColorScheme(primary = Color(0xFF8A5A00), secondary = Color(0xFF2F5FA8))

@Composable
fun MuffledDuckTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
