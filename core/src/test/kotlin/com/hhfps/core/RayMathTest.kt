package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RayMathTest {
    private val eye = Vec(0.0, 64.0, 0.0)
    private val lookNorth = Vec(0.0, 0.0, -1.0) // MC -Z is north-ish; purely directional here

    @Test
    fun frontAndBehind() {
        assertTrue(RayMath.isInFrontHemisphere(lookNorth, eye, Vec(0.0, 64.0, -10.0)))
        assertFalse(RayMath.isInFrontHemisphere(lookNorth, eye, Vec(0.0, 64.0, 10.0)))
    }

    @Test
    fun exactlyAtSideIsInclusive() {
        assertTrue(RayMath.isInFrontHemisphere(lookNorth, eye, Vec(10.0, 64.0, 0.0)))
        assertTrue(RayMath.isInFrontHemisphere(lookNorth, eye, Vec(-10.0, 64.0, 0.0)))
    }

    @Test
    fun pitchIsIgnored() {
        val highTarget = Vec(0.0, 100.0, -10.0)
        assertTrue(RayMath.isInFrontHemisphere(lookNorth, eye, highTarget))
    }

    @Test
    fun zeroVectorLookDoesNotCrash() {
        assertTrue(RayMath.isInFrontHemisphere(Vec(0.0, 0.0, 0.0), eye, Vec(0.0, 64.0, -1.0)))
    }

    @Test
    fun vecMath() {
        val a = Vec(0.0, 0.0, 0.0)
        val b = Vec(3.0, 4.0, 0.0)
        assertTrue(kotlin.math.abs(b.distanceTo(a) - 5.0) < 1e-9)
        assertTrue(kotlin.math.abs(a.horizontalDistanceTo(Vec(3.0, 99.0, 4.0)) - 5.0) < 1e-9)
    }
}
