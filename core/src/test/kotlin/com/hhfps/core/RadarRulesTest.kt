package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RadarRulesTest {
    private val eye = Vec(0.0, 1.62, 0.0)
    private val forward = Vec(0.0, 0.0, 1.0)   // looking +Z

    @Test
    fun seesTargetInsideCone() {
        val obs = RadarRules.Observation(eye, forward, Vec(0.0, 1.62, 10.0), lineOfSightClear = true)
        assertTrue(RadarRules.canSee(obs))
    }

    @Test
    fun doesNotSeeBehind() {
        val obs = RadarRules.Observation(eye, forward, Vec(0.0, 1.62, -10.0), lineOfSightClear = true)
        assertFalse(RadarRules.canSee(obs))
    }

    @Test
    fun doesNotSeeThroughWalls() {
        val obs = RadarRules.Observation(eye, forward, Vec(0.0, 1.62, 10.0), lineOfSightClear = false)
        assertFalse(RadarRules.canSee(obs))
    }

    @Test
    fun doesNotSeeBeyondRange() {
        val obs = RadarRules.Observation(eye, forward, Vec(0.0, 1.62, 200.0), lineOfSightClear = true)
        assertFalse(RadarRules.canSee(obs))
    }

    @Test
    fun edgeOfConeIsInclusive() {
        // exactly 90 degrees to the side of the look vector
        val obs = RadarRules.Observation(eye, forward, Vec(10.0, 1.62, 0.0), lineOfSightClear = true)
        assertTrue(RadarRules.canSee(obs))
    }

    @Test
    fun visibilityUnion() {
        assertTrue(RadarRules.isVisible(seenBySelf = true, seenByAnyTeammate = false, heardRecently = false))
        assertTrue(RadarRules.isVisible(seenBySelf = false, seenByAnyTeammate = true, heardRecently = false))
        assertTrue(RadarRules.isVisible(seenBySelf = false, seenByAnyTeammate = false, heardRecently = true))
        assertFalse(RadarRules.isVisible(false, false, false))
    }

    @Test
    fun soundMemoryWindow() {
        assertTrue(RadarRules.shouldRememberSound(0))
        assertTrue(RadarRules.shouldRememberSound(RadarRules.SOUND_MEMORY_SECONDS))
        assertFalse(RadarRules.shouldRememberSound(RadarRules.SOUND_MEMORY_SECONDS + 1))
        assertFalse(RadarRules.shouldRememberSound(-1))
    }
}
