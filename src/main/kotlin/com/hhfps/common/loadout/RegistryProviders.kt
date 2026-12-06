package com.hhfps.common.loadout

import net.minecraft.core.HolderLookup
import net.neoforged.fml.loading.FMLEnvironment

/**
 * Resolves the [HolderLookup.Provider] TaCZ needs to serialise attachments into a gun stack.
 *
 * `GunItemBuilder.build()` throws `IllegalArgumentException: 'provider' must not be null if
 * attachments are present` without it, which is why every gun with attachments used to fail to
 * build (empty refit screen / character with a bare gun).
 */
object RegistryProviders {
    fun current(): HolderLookup.Provider? {
        net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer()?.let { return it.registryAccess() }
        return if (FMLEnvironment.dist.isClient) ClientProviders.level() else null
    }

    /** Kept in its own class so the dedicated server never loads client-only types. */
    private object ClientProviders {
        fun level(): HolderLookup.Provider? = net.minecraft.client.Minecraft.getInstance().level?.registryAccess()
    }
}
