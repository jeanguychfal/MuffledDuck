package com.muffledduck.app

import com.muffledduck.app.ui.tightRailItemHeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The height of the rail's items when the window is low. A name's line is 16 dp at 100%, 24 at 150%, 32 at 200%. */
class RailMetricsTest {
    @Test
    fun sixItemsThatFitAreLeftAsTheyAre() {
        assertNull(tightRailItemHeight(roomDp = 364f, labelLineDp = 16f, items = 6))
        assertNull(tightRailItemHeight(roomDp = 411f, labelLineDp = 16f, items = 6))
    }

    @Test
    fun sixItemsShareALowerRoomAndAreRoundedDown() {
        assertEquals(55, tightRailItemHeight(roomDp = 363.9f, labelLineDp = 16f, items = 6))
        assertEquals(51, tightRailItemHeight(roomDp = 336f, labelLineDp = 16f, items = 6))
        assertEquals(48, tightRailItemHeight(roomDp = 316f, labelLineDp = 16f, items = 6))
    }

    @Test
    fun theSameRoomGivesTheSameHeightAtEveryTextSize() {
        assertEquals(51, tightRailItemHeight(roomDp = 336f, labelLineDp = 24f, items = 6))
        assertEquals(51, tightRailItemHeight(roomDp = 336f, labelLineDp = 32f, items = 6))
    }

    @Test
    fun largeTextNeedsMoreRoomThanTheItemsOfMaterial() {
        // 64 dp each at 150%: 412 in all.
        assertEquals(56, tightRailItemHeight(roomDp = 411f, labelLineDp = 24f, items = 6))
        assertNull(tightRailItemHeight(roomDp = 412f, labelLineDp = 24f, items = 6))
    }

    @Test
    fun anItemIsNeverLowerThan48() {
        assertEquals(48, tightRailItemHeight(roomDp = 200f, labelLineDp = 16f, items = 6))
    }

    @Test
    fun fiveItemsFitAPhoneWithNormalAndWithLargeText() {
        assertNull(tightRailItemHeight(roomDp = 336f, labelLineDp = 16f, items = 5))
        assertNull(tightRailItemHeight(roomDp = 360f, labelLineDp = 24f, items = 5))
    }
}
