package com.hhpps.core

/**
 * Pure math for the gun-level / rank display system. No Minecraft imports here on purpose:
 * this file must stay unit-testable offline.
 *
 * Unit chain (see docs/decisions.md §4 and docs/schemas.md §3):
 *   10 points = 1 rank (级)
 *   100 ranks = 1 triangle (三角形)
 *   1000 triangles = 1 hexagram (六角星)
 *   10000 hexagrams = account cap
 *
 * So 1 hexagram = 10k points... wait: 1 triangle = 100 ranks = 1000 points;
 * 1 hexagram = 1000 triangles = 1_000_000 points; cap = 10^10 points.
 *
 * Storage is Long everywhere; a single kill gain saturates at MAX_POINTS instead of wrapping.
 */
object RankMath {
    const val POINTS_PER_RANK: Long = 10L
    const val RANKS_PER_TRIANGLE: Long = 100L
    const val TRIANGLES_PER_HEXAGRAM: Long = 1000L
    const val HEXAGRAM_CAP: Long = 10_000L

    const val POINTS_CAP: Long =
        POINTS_PER_RANK * RANKS_PER_TRIANGLE * TRIANGLES_PER_HEXAGRAM * HEXAGRAM_CAP // 10^10

    data class Display(val points: Long, val rank: Long, val triangle: Long, val hexagram: Long)

    /** Split raw points into the four independent display counters. */
    fun display(points: Long): Display {
        val p = points.coerceIn(0L, POINTS_CAP)
        val rank = p / POINTS_PER_RANK
        val triangle = rank / RANKS_PER_TRIANGLE
        val hexagram = triangle / TRIANGLES_PER_HEXAGRAM
        return Display(points = p, rank = rank, triangle = triangle, hexagram = hexagram)
    }

    /** Saturating add: never wraps, never exceeds the cap. */
    fun add(current: Long, gain: Long): Long {
        val sum = current + gain
        if (sum < current) return POINTS_CAP // overflowed Long
        return sum.coerceAtMost(POINTS_CAP)
    }

    /** Gain awarded to the killer: victim's current held weapon points (per decision 2.7.2). */
    fun killGain(victimHeldPoints: Long): Long = victimHeldPoints.coerceIn(0L, POINTS_CAP)

    /** Assist gain: share of the killer's gain proportional to damage contribution (decision 2.7.2). */
    fun assistGain(victimHeldPoints: Long, damageShare: Double): Long {
        if (damageShare <= 0.0) return 0L
        val raw = (victimHeldPoints.toDouble() * damageShare.coerceAtMost(1.0)).toLong()
        return raw.coerceIn(0L, POINTS_CAP)
    }

    fun isAtCap(points: Long): Boolean = points >= POINTS_CAP
}
