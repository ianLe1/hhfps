package com.hhfps.core

/**
 * Pure TDM rule set. No Minecraft imports so it can be unit-tested offline.
 * Defaults per docs/decisions.md §2 (user left win conditions unstated - marked default, easy to change).
 */
data class MatchRules(
    val scoreLimitPerTeam: Int = 75,
    val timeLimitSeconds: Int = 10 * 60,
    val respawnDelayTicks: Int = 100,
    val teams: Int = 5,
    val teamSize: Int = 3,
) {
    val totalPlayers: Int get() = teams * teamSize

    fun teamHasWon(score: Int): Boolean = score >= scoreLimitPerTeam

    fun winner(scores: IntArray): Int? {
        for (i in scores.indices) if (teamHasWon(scores[i])) return i
        return null
    }

    /** True when the match should end: a team reached the score limit, or the timer expired. */
    fun isOver(scores: IntArray, elapsedSeconds: Int): Boolean =
        winner(scores) != null || elapsedSeconds >= timeLimitSeconds

    /** Winning team on timeout: highest score; -1 = draw. */
    fun timeoutWinner(scores: IntArray): Int {
        var best = -1
        var bestScore = Int.MIN_VALUE
        var tie = false
        scores.forEachIndexed { i, s ->
            if (s > bestScore) { bestScore = s; best = i; tie = false } else if (s == bestScore) tie = true
        }
        return if (tie) -1 else best
    }
}
