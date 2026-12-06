package com.hhfps.client.input

import com.hhfps.HhfpsMod
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import org.lwjgl.glfw.GLFW

/**
 * "改装" key (default G): opens **TaCZ's own GunRefitScreen** — the native, polished attachment UI —
 * while the player is inside a match or the practice range. TaCZ classes are only touched when the mod
 * is loaded (isolated in [TaczRefitBridge]).
 */
object GunRefitKey {
    private lateinit var key: KeyMapping

    fun register(event: RegisterKeyMappingsEvent) {
        key = KeyMapping(
            "key.hhfps.gun_refit",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            "key.categories.hhfps",
        )
        event.register(key)
    }

    fun onClientTick() {
        if (!::key.isInitialized) return
        while (key.consumeClick()) {
            openRefit()
        }
    }

    private fun openRefit() {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val level = mc.level ?: return
        val allowed = com.hhfps.client.ClientState.inMatch ||
            level.dimension().location().toString() == "com.hhfps.range".replace("com.hhfps.range", "hhfps:range")
        if (!allowed) {
            HhfpsMod.LOGGER.info("gun refit ignored: not in a match or the practice range")
            return
        }
        if (!TaczRefitBridge.available) {
            HhfpsMod.LOGGER.info("gun refit ignored: TaCZ not installed")
            return
        }
        val ok = TaczRefitBridge.open(player)
        HhfpsMod.LOGGER.info("gun refit screen opened={} (held={})", ok, player.mainHandItem.item.toString())
    }
}
