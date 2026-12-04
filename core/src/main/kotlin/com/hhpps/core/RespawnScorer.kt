package com.hhpps.core

/**
 * Pure respawn scoring (decision 2.3.1: candidates must be LOS-hidden from every enemy,
 * then prefer "close to enemies" and "close to teammates"; 2.3.2 real-time ground search).
 *
 * The MC-dependent parts (raycast LOS, ground sampling) set [Candidate.safe] and fill
 * distances; this class only does filtering/ranking and stays unit-testable.
 */
object RespawnScorer {

    data class Candidate(
        val index: Int,
        val pos: Vec,
        /** true when no enemy has line of sight to this point (hard filter) */
        val safe: Boolean,
        /** distance to nearest enemy (double.POSITIVE_INFINITY when none) */
        val minEnemyDistance: Double,
        /** distance to nearest teammate (double.POSITIVE_INFINITY when none) */
        val minAllyDistance: Double,
    )

    data class Weights(val enemy: Double = 0.4, val ally: Double = 0.6) {
        init {
            require(enemy >= 0 && ally >= 0 && enemy + ally > 0) { "bad weights" }
        }
    }

    /**
     * Lower score wins:
     *   score = wEnemy * minEnemyDistance + wAlly * minAllyDistance
     * Safety is a hard filter; unsafe candidates are only used when nothing else exists
     * (already filtered by [select]); ties keep the first candidate (stable, deterministic).
     */
    fun score(c: Candidate, w: Weights = Weights()): Double =
        w.enemy * c.minEnemyDistance + w.ally * c.minAllyDistance

    fun select(
        candidates: List<Candidate>,
        w: Weights = Weights(),
        fallback: Vec,
    ): Selection {
        if (candidates.isEmpty()) return Selection(fallback, usedFallback = true, candidate = null)

        val safe = candidates.filter { it.safe }
        if (safe.isEmpty()) return Selection(fallback, usedFallback = true, candidate = null)

        val best = safe.minWithOrNull(compareBy({ score(it, w) }, { it.index }))!!
        return Selection(best.pos, usedFallback = false, candidate = best)
    }

    data class Selection(val pos: Vec, val usedFallback: Boolean, val candidate: Candidate?)
}
