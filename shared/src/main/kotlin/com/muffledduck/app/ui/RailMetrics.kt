package com.muffledduck.app.ui

import kotlin.math.floor

// The measures of Material's navigation rail, in dp (docs/adr/0010-edit-tab-import.md, "Six tabs").
private const val PADDING = 4f
private const val SPACING = 4f
private const val ITEM_HEIGHT = 56

/** What an item holds besides the line of its name: the icon and the spaces around the two. */
private const val ITEM_AROUND_LABEL = 40f
private const val MIN_ITEM_HEIGHT = 48

/**
 * The height that each of [items] tabs of the rail gets when they do not fit as Material draws them; null when they do.
 * [roomDp] is the height of the rail without the system bars, [labelLineDp] that of a name at the user's text size.
 */
internal fun tightRailItemHeight(roomDp: Float, labelLineDp: Float, items: Int): Int? {
    val around = 2 * PADDING + (items - 1) * SPACING
    val needed = around + items * maxOf(ITEM_HEIGHT.toFloat(), ITEM_AROUND_LABEL + labelLineDp)
    if (roomDp >= needed) {
        return null
    }
    return floor((roomDp - around) / items).toInt().coerceIn(MIN_ITEM_HEIGHT, ITEM_HEIGHT)
}
