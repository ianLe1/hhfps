package com.hhfps.core

/**
 * 对局内的饥饿值锁定值。
 *
 * 19 点饥饿值（满格 20）的含义：低于 18 就不会自然回血，但高于 6 仍然允许疾跑。
 * 追求的是"回血只能靠补给包/治疗，而不是站在角落等自然恢复"，同时不误伤疾跑。
 */
const val MATCH_FOOD_LEVEL = 17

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
