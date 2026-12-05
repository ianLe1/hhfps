package com.hhfps.client.input

import com.hhfps.client.screen.MatchMenuScreen
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent

/** Keybind opening the match menu (default M). */
object MatchMenuKey {
    val KEY: KeyMapping = KeyMapping("key.hhfps.match_menu", InputConstants.KEY_M, "key.categories.hhfps")

    fun register(event: RegisterKeyMappingsEvent) {
        event.register(KEY)
    }

    fun onClientTick() {
        while (KEY.consumeClick()) {
            val mc = Minecraft.getInstance()
            if (mc.screen == null) {
                mc.setScreen(MatchMenuScreen())
            }
        }
    }
}
