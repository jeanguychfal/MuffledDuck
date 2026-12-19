package com.muffledduck.app.ui

/** Window size classes, as in Material's guidance (widths and heights in dp). */
enum class SizeClass { Compact, Medium, Expanded }

fun widthSizeClass(widthDp: Int): SizeClass = when {
    widthDp < 600 -> SizeClass.Compact
    widthDp < 840 -> SizeClass.Medium
    else -> SizeClass.Expanded
}

fun heightSizeClass(heightDp: Int): SizeClass = when {
    heightDp < 480 -> SizeClass.Compact
    heightDp < 900 -> SizeClass.Medium
    else -> SizeClass.Expanded
}

/**
 * Portrait = use and configure (bottom bar, settings inline).
 * Landscape = watch (navigation rail, settings behind a ⚙ sheet, the most room for visuals).
 * Chosen from the window size, not from "is it a phone", so split screen and tablets work too.
 */
enum class ToolLayout { Portrait, Landscape }

fun toolLayoutFor(widthDp: Int, heightDp: Int): ToolLayout {
    // Clearly wider than tall: an almost square window (half of a split screen) stays portrait.
    val wide = widthDp >= heightDp * 1.2f
    return if (wide && (heightSizeClass(heightDp) == SizeClass.Compact || widthSizeClass(widthDp) == SizeClass.Expanded)) {
        ToolLayout.Landscape
    } else {
        ToolLayout.Portrait
    }
}
