package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RankMathTest {
    @Test
    fun displayChain() {
        val d0 = RankMath.display(0)
        assertEquals(0, d0.rank); assertEquals(0, d0.triangle); assertEquals(0, d0.hexagram)

        val d1 = RankMath.display(10)
        assertEquals(1, d1.rank); assertEquals(0, d1.triangle)

        val d2 = RankMath.display(1000) // 1 triangle
        assertEquals(100, d2.rank); assertEquals(1, d2.triangle); assertEquals(0, d2.hexagram)

        val d3 = RankMath.display(1_000_000) // 1 hexagram
        assertEquals(100_000, d3.rank); assertEquals(1000, d3.triangle); assertEquals(1, d3.hexagram)

        val d4 = RankMath.display(RankMath.POINTS_CAP)
        assertEquals(RankMath.HEXAGRAM_CAP, d4.hexagram)
        assertEquals(RankMath.POINTS_CAP, d4.points)
    }

    @Test
    fun saturatesAtCap() {
        assertEquals(RankMath.POINTS_CAP, RankMath.add(RankMath.POINTS_CAP - 5, 10))
        assertEquals(RankMath.POINTS_CAP, RankMath.add(RankMath.POINTS_CAP, 1))
        assertEquals(RankMath.POINTS_CAP, RankMath.add(Long.MAX_VALUE, 1))
        assertEquals(3L, RankMath.add(1, 2))
        assertTrue(RankMath.isAtCap(RankMath.POINTS_CAP))
    }

    @Test
    fun killAndAssistGain() {
        assertEquals(500L, RankMath.killGain(500))
        assertEquals(0L, RankMath.killGain(-5))
        assertEquals(500L, RankMath.assistGain(1000, 0.5))
        assertEquals(0L, RankMath.assistGain(1000, 0.0))
        assertEquals(1000L, RankMath.assistGain(1000, 2.0))
    }
}
