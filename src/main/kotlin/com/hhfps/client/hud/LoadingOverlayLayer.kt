package com.hhfps.client.hud

import com.hhfps.HhfpsConstants
import com.hhfps.client.ClientState
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.LayeredDraw
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent

/** Full-screen "loading" overlay used while a match map is being prepared (decision 2.2.6). */
object LoadingOverlayLayer {
    fun register(event: RegisterGuiLayersEvent) {
        event.registerAboveAll(HhfpsConstants.id("loading_overlay"), LayeredDraw.Layer { guiGraphics, _ ->
            val text = ClientState.loadingOverlayText
            if (text != null) {
                val w = guiGraphics.guiWidth()
                val h = guiGraphics.guiHeight()
                guiGraphics.fill(0, 0, w, h, 0xFF000000.toInt())
                guiGraphics.drawCenteredString(Minecraft.getInstance().font, text, w / 2, h / 2, 0xFFFFFF)
            }
        })
    }
}
