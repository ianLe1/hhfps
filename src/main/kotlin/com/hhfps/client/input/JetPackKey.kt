package com.hhfps.client.input

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import org.lwjgl.glfw.GLFW

/**
 * 特殊装备「喷气背包」的独立按键，默认 X。
 *
 * 用独立按键而不是复用蹲键：服务端拿不到"空中按蹲"以外的意图，蹲键还要用来下落/滑铲，
 * 而喷气是"空中只能来一次"的一次性动作，用独立键才不会和别的操作打架。
 */
object JetPackKey {
    val KEY: KeyMapping = KeyMapping("key.hhfps.jet_pack", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X, "key.categories.hhfps")

    fun register(event: RegisterKeyMappingsEvent) {
        event.register(KEY)
    }

    /** true once per press; the caller turns it into a C2S intent. */
    fun consume(): Boolean {
        var pressed = false
        while (KEY.consumeClick()) pressed = true
        return pressed
    }
}
