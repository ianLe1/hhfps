package com.hhpps

import net.minecraft.resources.ResourceLocation

/**
 * Global identifiers and constants for the HHPPs core mod.
 */
object HhppsConstants {
    const val MOD_ID: String = "hhpps"

    fun id(path: String): ResourceLocation = ResourceLocation.fromNamespaceAndPath(MOD_ID, path)
}
