package com.hhfps

import net.minecraft.resources.ResourceLocation

/**
 * Global identifiers and constants for the HHFPS core mod.
 */
object HhfpsConstants {
    const val MOD_ID: String = "hhfps"

    fun id(path: String): ResourceLocation = ResourceLocation.fromNamespaceAndPath(MOD_ID, path)
}
