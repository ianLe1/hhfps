package com.hhfps.client.refit

import net.minecraft.client.Minecraft

/**
 * TaCZ's GUI screens are authored for a fixed design size (~480x300 logical pixels). On a small
 * window (854x480 with GUI scale 2 => only 427x240 logical) they get clipped, which is exactly the
 * "界面显示不全" symptom. Temporarily lower the GUI scale while such a screen is open so the whole
 * panel fits, then restore the player's setting on close.
 */
object GuiScaleBoost {
    private const val DESIGN_W = 480
    private const val DESIGN_H = 300
    private var previous: Int? = null

    fun ensureFits() {
        val mc = Minecraft.getInstance()
        val current = mc.options.guiScale().get()
        if (current == 0) return          // "auto": vanilla already picked the best fit
        val window = mc.window
        val byWidth = window.width / DESIGN_W
        val byHeight = window.height / DESIGN_H
        val needed = minOf(byWidth, byHeight).coerceAtLeast(1)
        if (needed >= current) return
        previous = current
        mc.options.guiScale().set(needed)
        mc.resizeDisplay()
        com.hhfps.HhfpsMod.LOGGER.info("gui scale lowered {} -> {} so the refit UI fits", current, needed)
    }

    fun restore() {
        val old = previous ?: return
        previous = null
        val mc = Minecraft.getInstance()
        if (mc.options.guiScale().get() == old) return
        mc.options.guiScale().set(old)
        mc.resizeDisplay()
        com.hhfps.HhfpsMod.LOGGER.info("gui scale restored to {}", old)
    }
}
