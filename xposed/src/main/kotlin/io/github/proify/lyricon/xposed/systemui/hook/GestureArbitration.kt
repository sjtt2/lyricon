/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.xposed.systemui.hook

import kotlin.math.abs
import kotlin.math.max

/** Direction arbitration for a single, still undecided status-bar gesture. */
object GestureArbitration {
    const val YIELD_RATIO = 1.15f
    const val LYRIC_SWIPE_MIN_PX = 24f
    const val LYRIC_SWIPE_RATIO = 1.5f

    /** A vertical drag belongs to the shade regardless of how slowly it crossed touch slop. */
    fun shouldYieldToSystem(
        dx: Float, dy: Float, touchSlop: Int,
        swipeLeftEnabled: Boolean = true, swipeRightEnabled: Boolean = true
    ): Boolean {
        val horizontal = abs(dx)
        val vertical = abs(dy)
        val slop = max(1f, touchSlop.toFloat())
        val swipeEnabled = if (dx < 0) swipeLeftEnabled else swipeRightEnabled
        return (vertical >= slop && vertical > horizontal * YIELD_RATIO) ||
                (!swipeEnabled && horizontal >= slop && horizontal > vertical * LYRIC_SWIPE_RATIO)
    }

    /** Match the lyric widget's minimum travel and direction before locking a horizontal swipe. */
    fun shouldKeepToLyric(
        dx: Float, dy: Float, touchSlop: Int,
        swipeLeftEnabled: Boolean = true, swipeRightEnabled: Boolean = true
    ): Boolean {
        if (!(if (dx < 0) swipeLeftEnabled else swipeRightEnabled)) return false
        val horizontal = abs(dx)
        if (horizontal < max(LYRIC_SWIPE_MIN_PX, touchSlop * 2f)) return false
        return horizontal > abs(dy) * LYRIC_SWIPE_RATIO
    }
}
