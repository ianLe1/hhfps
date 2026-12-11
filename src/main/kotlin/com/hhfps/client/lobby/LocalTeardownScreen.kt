package com.hhfps.client.lobby

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * Shown while the integrated (lobby) server is shutting down on the way into a match.
 *
 * Vanilla's `Minecraft#disconnect()` spin-waits for the integrated server **without rendering**, so a
 * local world that takes a moment to save turns into a black screen. Matching uses this screen
 * instead: it keeps drawing frames while [LobbyWorld] stops the server on a worker thread.
 */
class LocalTeardownScreen : Screen(Component.literal("HHFPS")) {

    private var ticks = 0

    /** The screen keeps living as a matchmaking progress screen once the world is gone. */
    var matchmaking = false
    var matchmakingTicks = 0
    var phaseText = "正在退出本地世界…"
    var subText = "准备进入匹配"

    override fun tick() {
        ticks++
        if (matchmaking) matchmakingTicks++
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(0, 0, width, height, 0xFF0A0D12.toInt())
        val cx = width / 2
        val cy = height / 2
        g.drawCenteredString(font, phaseText, cx, cy - 14, 0xFFFFFFFF.toInt())
        val dots = ".".repeat((ticks / 8) % 4)
        g.drawCenteredString(font, "$subText$dots", cx, cy + 4, 0xFF8C949E.toInt())
        // simple indeterminate bar so the screen never looks frozen
        val w = 160
        val x = cx - w / 2
        g.fill(x, cy + 24, x + w, cy + 28, 0xFF23282F.toInt())
        val span = w - 40
        val pos = ((ticks * 3) % (span * 2))
        val barX = if (pos <= span) pos else span * 2 - pos
        g.fill(x + barX, cy + 24, x + barX + 40, cy + 28, 0xFFFF7A1A.toInt())
    }

    override fun isPauseScreen(): Boolean = true

    /** Once the world is gone this is just a progress screen: ESC returns to the menu (the queue keeps running there). */
    override fun shouldCloseOnEsc(): Boolean = matchmaking

    override fun onClose() {
        if (matchmaking) minecraft?.setScreen(com.hhfps.client.screen.HhfpsMainMenuScreen())
    }
}
