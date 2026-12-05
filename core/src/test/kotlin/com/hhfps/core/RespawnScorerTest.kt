package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RespawnScorerTest {
    private val w = RespawnScorer.Weights(enemy = 0.5, ally = 0.5)

    private fun cand(index: Int, x: Double, safe: Boolean, enemy: Double, ally: Double) =
        RespawnScorer.Candidate(index, Vec(x, 64.0, 0.0), safe, enemy, ally)

    @Test
    fun unsafeCandidatesAreHardFiltered() {
        val candidates = listOf(
            cand(0, 0.0, safe = false, enemy = 1.0, ally = 1.0),   // closest but unsafe
            cand(1, 10.0, safe = true, enemy = 10.0, ally = 10.0),
            cand(2, 40.0, safe = true, enemy = 20.0, ally = 20.0),
        )
        val sel = RespawnScorer.select(candidates, w, Vec(0.0, 64.0, 0.0))
        assertFalse(sel.usedFallback)
        assertEquals(1, sel.candidate!!.index) // safe + best score
    }

    @Test
    fun closerToBothSidesWins() {
        val candidates = listOf(
            cand(0, 0.0, safe = true, enemy = 5.0, ally = 20.0),
            cand(1, 0.0, safe = true, enemy = 10.0, ally = 2.0),
        )
        // scores: 0 -> 12.5, 1 -> 6.0
        val sel = RespawnScorer.select(candidates, w, Vec(0.0, 64.0, 0.0))
        assertEquals(1, sel.candidate!!.index)
    }

    @Test
    fun weightsAreRespected() {
        val candidates = listOf(
            cand(0, 0.0, safe = true, enemy = 1.0, ally = 100.0),
            cand(1, 0.0, safe = true, enemy = 50.0, ally = 10.0),
        )
        val allyHeavy = RespawnScorer.select(candidates, RespawnScorer.Weights(0.1, 0.9), Vec(0.0, 64.0, 0.0))
        assertEquals(1, allyHeavy.candidate!!.index) // ally-weighted prefers 10 over 100
        val enemyHeavy = RespawnScorer.select(candidates, RespawnScorer.Weights(0.9, 0.1), Vec(0.0, 64.0, 0.0))
        assertEquals(0, enemyHeavy.candidate!!.index)
    }

    @Test
    fun fallbackWhenNothingSafe() {
        val candidates = listOf(
            cand(0, 0.0, safe = false, enemy = 1.0, ally = 1.0),
            cand(1, 5.0, safe = false, enemy = 2.0, ally = 2.0),
        )
        val sel = RespawnScorer.select(candidates, w, Vec(7.0, 64.0, 7.0))
        assertTrue(sel.usedFallback)
        assertEquals(Vec(7.0, 64.0, 7.0), sel.pos)
        assertNull(sel.candidate)
    }

    @Test
    fun emptyCandidatesFallback() {
        val sel = RespawnScorer.select(emptyList(), w, Vec(3.0, 64.0, 3.0))
        assertTrue(sel.usedFallback)
    }
}
