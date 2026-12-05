package com.hhpps.common.match

enum class MatchState {
    CREATED,
    PREPARING,
    LIVE,
    ENDING,
    CLEANUP,
    DEAD,
    ABORTED,
}
