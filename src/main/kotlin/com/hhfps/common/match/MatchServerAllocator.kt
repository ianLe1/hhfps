package com.hhfps.common.match

import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level

/**
 * Distributes match dimensions to match instances. Single-server implementation pools the
 * pre-registered datapack dimensions (decision 1.1, plan A). A future multi-server
 * implementation (plan B, transfer packets) implements the same interface.
 */
interface MatchServerAllocator {
    fun acquire(): ResourceKey<Level>?
    fun release(key: ResourceKey<Level>)
    fun freeCount(): Int
}

class DimensionPoolAllocator(private val dimensions: List<ResourceKey<Level>>) : MatchServerAllocator {
    private val free: ArrayDeque<ResourceKey<Level>> = ArrayDeque(dimensions)

    override fun acquire(): ResourceKey<Level>? = free.removeFirstOrNull()

    override fun release(key: ResourceKey<Level>) {
        if (key in dimensions && key !in free) {
            free.addLast(key)
        }
    }

    override fun freeCount(): Int = free.size
}
