package com.hhfps.client.input

import net.minecraft.world.entity.player.Player
import net.neoforged.fml.ModList

/** Isolated so TaCZ classes are never linked when the mod is absent. */
internal object TaczRefitBridge {
    val available: Boolean get() = ModList.get().isLoaded("tacz")

    /** Probe: open the refit screen with no player attached (main-menu feasibility test). */
    fun openRaw(): Boolean {
        if (!available) return false
        net.minecraft.client.Minecraft.getInstance().setScreen(com.tacz.guns.client.gui.GunRefitScreen())
        return true
    }

    /** Open TaCZ's native gun refit screen for the held gun. */
    fun open(player: Player): Boolean {
        if (!available) return false
        val stack = player.mainHandItem
        val gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack) ?: return false
        val gunId = gun.getGunId(stack)
        if (gunId == null || gunId.path.isEmpty()) return false
        // provide the complete candidate list for this gun, then open TaCZ's screen
        com.hhfps.client.refit.RefitSession.begin(stack, player.inventory.selected)
        net.minecraft.client.Minecraft.getInstance().setScreen(com.tacz.guns.client.gui.GunRefitScreen())
        return true
    }
}
