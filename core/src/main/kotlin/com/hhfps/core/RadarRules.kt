package com.hhfps.core

/**
 * Radar visibility rules (P3): an enemy is only shown when
 *   1. the observer can see them directly (own FOV cone + line of sight), or
 *   2. a teammate of the observer sees them (their FOV + LOS), or
 *   3. they made a loud noise recently (gunshot / sprint) — "sound radar".
 * Everything is pure math on vectors + angles so the judgement table can be unit-tested.
 */
object RadarRules {
    /** Half-angle of the "sees them" cone, degrees (user spec: forward 180 degrees). */
    const val HALF_FOV_DEGREES = 90.0

    /** A gunshot keeps an enemy visible to the sound radar for this long. */
    const val SOUND_MEMORY_SECONDS = 4

    /** Max distance the radar ever reveals anything. */
    const val MAX_REVEAL_DISTANCE = 96.0

    data class Observation(
        val observerEye: Vec,
        val observerLook: Vec,
        val targetEye: Vec,
        /** false when a block/wall blocks the sight line */
        val lineOfSightClear: Boolean,
        val maxDistance: Double = MAX_REVEAL_DISTANCE,
    )

    /** Forward-cone + LOS test used for both "my own eyes" and "teammate's eyes". */
    fun canSee(obs: Observation): Boolean {
        if (!obs.lineOfSightClear) return false
        val delta = Vec(obs.targetEye.x - obs.observerEye.x, obs.targetEye.y - obs.observerEye.y, obs.targetEye.z - obs.observerEye.z)
        val distance = delta.length
        if (distance < 1.0e-4 || distance > obs.maxDistance) return false
        val look = normalize(obs.observerLook)
        val dir = normalize(delta)
        if (look == null || dir == null) return false
        val cos = look.x * dir.x + look.y * dir.y + look.z * dir.z
        val angle = Math.toDegrees(kotlin.math.acos(cos.coerceIn(-1.0, 1.0)))
        return angle <= HALF_FOV_DEGREES
    }

    /** Final decision for one enemy relative to one observing team. */
    fun isVisible(
        seenBySelf: Boolean,
        seenByAnyTeammate: Boolean,
        heardRecently: Boolean,
    ): Boolean = seenBySelf || seenByAnyTeammate || heardRecently

    private fun normalize(v: Vec): Vec? {
        val len = v.length
        if (len < 1.0e-6) return null
        return Vec(v.x / len, v.y / len, v.z / len)
    }

    fun shouldRememberSound(secondsSinceNoise: Int): Boolean =
        secondsSinceNoise in 0..SOUND_MEMORY_SECONDS
}
