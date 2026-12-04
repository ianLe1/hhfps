package com.hhpps.core

/**
 * Pure 3D vector used by respawn/radar math so those algorithms stay unit-testable.
 */
data class Vec(val x: Double, val y: Double, val z: Double) {
    fun distanceTo(other: Vec): Double = Math.sqrt(sqDistanceTo(other))
    fun sqDistanceTo(other: Vec): Double {
        val dx = x - other.x
        val dy = y - other.y
        val dz = z - other.z
        return dx * dx + dy * dy + dz * dz
    }

    /** Horizontal-only distance (FOV/radar checks ignore pitch on purpose). */
    fun horizontalDistanceTo(other: Vec): Double {
        val dx = x - other.x
        val dz = z - other.z
        return Math.sqrt(dx * dx + dz * dz)
    }

    operator fun minus(other: Vec): Vec = Vec(x - other.x, y - other.y, z - other.z)
    val length: Double get() = Math.sqrt(x * x + y * y + z * z)
    fun normalized(): Vec {
        val l = length
        return if (l == 0.0) Vec(0.0, 0.0, 0.0) else Vec(x / l, y / l, z / l)
    }
}

object RayMath {
    /**
     * Horizontal 180-degree front hemisphere: radar/visibility rule decided in 2.5.2
     * ("FOV 180"). A target exactly at the side (dot == 0) counts as inside (inclusive boundary).
     */
    fun isInFrontHemisphere(look: Vec, selfEye: Vec, target: Vec): Boolean {
        val lookH = Vec(look.x, 0.0, look.z).normalized()
        val toTargetH = Vec(target.x - selfEye.x, 0.0, target.z - selfEye.z).normalized()
        return lookH.x * toTargetH.x + lookH.z * toTargetH.z >= 0.0
    }
}
