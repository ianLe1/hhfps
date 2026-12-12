package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MatchRulesTest {
    private val rules = MatchRules(scoreLimitPerTeam = 75, timeLimitSeconds = 600)

    @Test
    fun scoreLimitWins() {
        assertEquals(75, rules.scoreLimitPerTeam)
        assertEquals(2, rules.winner(intArrayOf(10, 20, 75, 0, 0)))
        assertNull(rules.winner(intArrayOf(10, 20, 30, 40, 50)))
    }

    @Test
    fun timeOutWinner() {
        assertEquals(3, rules.timeoutWinner(intArrayOf(1, 2, 3, 9, 4)))
        assertEquals(-1, rules.timeoutWinner(intArrayOf(5, 7, 7, 1, 0)))
    }

    @Test
    fun matchOverBooleans() {
        assertTrue(rules.isOver(intArrayOf(75, 0, 0, 0, 0), 0))
        assertTrue(rules.isOver(intArrayOf(0, 0, 0, 0, 0), 600))
        assertFalse(rules.isOver(intArrayOf(1, 2, 3, 4, 5), 599))
    }

    @Test
    fun matchFoodLevelDisablesRegenButKeepsSprint() {
        // vanilla rules: natural regeneration needs 18+, sprinting needs 7+
        assertTrue(MATCH_FOOD_LEVEL < 18)
        assertTrue(MATCH_FOOD_LEVEL > 6)
    }
}
