package com.hhpps.common.match

import java.util.UUID

/** One team inside a match: up to [teamSize] human/bot slots, a shared score. */
class MatchTeam(val index: Int) {
    val players: MutableSet<UUID> = mutableSetOf()
    var score: Int = 0
}
