package com.muffledduck.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowLayoutTest {
    @Test
    fun phoneLayouts() {
        assertEquals(ToolLayout.Portrait, toolLayoutFor(411, 891))   // phone, portrait
        assertEquals(ToolLayout.Landscape, toolLayoutFor(891, 411))  // phone, landscape
    }

    @Test
    fun tabletsAndSplitScreen() {
        assertEquals(ToolLayout.Portrait, toolLayoutFor(800, 1280))   // tablet, portrait
        assertEquals(ToolLayout.Landscape, toolLayoutFor(1280, 800))  // tablet, landscape: expanded width
        assertEquals(ToolLayout.Portrait, toolLayoutFor(411, 400))    // half of a split screen: almost square
        assertEquals(ToolLayout.Portrait, toolLayoutFor(700, 600))    // medium, not compact height
    }

    @Test
    fun sizeClasses() {
        assertEquals(SizeClass.Compact, widthSizeClass(599))
        assertEquals(SizeClass.Medium, widthSizeClass(600))
        assertEquals(SizeClass.Expanded, widthSizeClass(840))
        assertEquals(SizeClass.Compact, heightSizeClass(479))
        assertEquals(SizeClass.Medium, heightSizeClass(480))
    }
}
