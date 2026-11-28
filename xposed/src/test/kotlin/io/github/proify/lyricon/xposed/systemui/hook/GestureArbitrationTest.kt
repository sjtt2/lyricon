/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 */

package io.github.proify.lyricon.xposed.systemui.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureArbitrationTest {
    private val slop = 24

    @Test fun `vertical pulls in either direction yield at touch slop`() {
        for (sign in listOf(-1f, 1f)) {
            assertFalse(GestureArbitration.shouldYieldToSystem(0f, sign * (slop - 1), slop))
            assertTrue(GestureArbitration.shouldYieldToSystem(0f, sign * slop, slop))
            assertTrue(GestureArbitration.shouldYieldToSystem(30f, sign * 200f, slop))
            assertFalse(GestureArbitration.shouldKeepToLyric(30f, sign * 200f, slop))
        }
    }

    @Test fun `a clear horizontal swipe stays with lyrics only past their threshold`() {
        assertFalse(GestureArbitration.shouldYieldToSystem(200f, 30f, slop))
        assertTrue(GestureArbitration.shouldKeepToLyric(200f, 30f, slop))
        assertFalse(GestureArbitration.shouldKeepToLyric(10f, 0f, slop))
        val threshold = GestureArbitration.LYRIC_SWIPE_MIN_PX
        assertFalse(GestureArbitration.shouldKeepToLyric(threshold - 1f, 0f, 4))
        assertTrue(GestureArbitration.shouldKeepToLyric(threshold + 1f, 0f, 4))
    }

    @Test fun `unsettled diagonal or tap remains pending`() {
        for (offset in listOf(2f, 100f)) {
            assertFalse(GestureArbitration.shouldKeepToLyric(offset, offset, slop))
            assertFalse(GestureArbitration.shouldYieldToSystem(offset, offset, slop))
        }
    }

    @Test fun `disabled horizontal directions yield independently at touch slop`() {
        for (sign in listOf(-1f, 1f)) {
            val left = sign > 0
            val right = !left
            assertFalse(GestureArbitration.shouldYieldToSystem(sign * 2f, 0f, slop, left, right))
            assertTrue(GestureArbitration.shouldYieldToSystem(sign * slop, 0f, slop, left, right))
            assertFalse(GestureArbitration.shouldKeepToLyric(sign * 120f, 0f, slop, left, right))
            assertTrue(GestureArbitration.shouldKeepToLyric(-sign * 120f, 0f, slop, left, right))
            assertFalse(GestureArbitration.shouldYieldToSystem(-sign * 120f, 0f, slop, left, right))
            assertTrue(GestureArbitration.shouldYieldToSystem(sign * 120f, 0f, slop, false, false))
        }
    }
}
