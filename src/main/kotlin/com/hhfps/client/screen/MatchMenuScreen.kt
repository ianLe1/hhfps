package com.hhfps.client.screen

import com.hhfps.client.ClientState
import com.hhfps.client.MatchUi
import com.hhfps.config.HhfpsClientConfig
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.network.chat.Component

/**
 * "对局大厅" panel shown while waiting for a match (auto-opened after connecting,
 * closed when a match starts, reopened after it ends).
 */
class MatchMenuScreen : Screen(Component.literal("HHFPS 对局大厅")) {

    private var mapIndex: Int = 0
    private var startRect: Rect = Rect(0, 0, 0, 0)
    private var leaveRect: Rect = Rect(0, 0, 0, 0)
    private var backRect: Rect = Rect(0, 0, 0, 0)
    private var closeRect: Rect = Rect(0, 0, 0, 0)
    private var mapRect: Rect = Rect(0, 0, 0, 0)

    private fun mapEntries(): List<Pair<String, String>> = MatchUi.mapEntries()

    private fun selectedMap(): String {
        val entries = mapEntries()
        return entries.getOrNull(mapIndex)?.first ?: HhfpsClientConfig.preferredMap.get()
    }

    override fun init() {
        val lx = 52
        val top = height / 2 - 120
        startRect = Rect(lx, top + 210, 300, 44)
        leaveRect = Rect(lx, top + 262, 145, 24)
        backRect = Rect(lx + 155, top + 262, 145, 24)
        mapRect = Rect(lx + 96, top + 64, 200, 18)
        closeRect = Rect(width - 46, 24, 30, 20)
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val orange = 0xFFFF7A1A.toInt()
        val white = 0xFFFFFFFF.toInt()
        val dim = 0xFF8A9099.toInt()

        // dim game view behind the lobby panel
        guiGraphics.fill(0, 0, width, height, 0xAA000000.toInt())

        val lx = 52
        val top = height / 2 - 120
        val pw = 320
        val ph = 300
        guiGraphics.fill(lx - 14, top - 14, lx + pw, top + ph, 0xD914181F.toInt())
        guiGraphics.fill(lx - 14, top - 14, lx + pw, top - 11, orange)
        guiGraphics.fill(lx - 14, top + ph - 3, lx + pw, top + ph, orange)

        guiGraphics.drawString(font, "对局大厅", lx, top, white, false)
        guiGraphics.drawString(font, "MATCH LOBBY", lx + 92, top + 1, dim, false)
        guiGraphics.fill(lx, top + 14, lx + pw - 30, top + 15, 0x33FFFFFF)

        val status = MatchUi.lastStatus
        val queue = status?.queueSize ?: 0
        val state = when {
            status == null -> "已连接 · 等待队列数据"
            ClientState.inMatch -> "对局中"
            status.inQueue -> "排队中"
            else -> "空闲"
        }

        guiGraphics.drawString(font, "模式", lx, top + 30, dim, false)
        guiGraphics.drawString(font, "团队死斗 · 3v3 x 5", lx + 96, top + 30, white, false)
        guiGraphics.drawString(font, "队列", lx, top + 52, dim, false)
        guiGraphics.drawString(font, "当前 $queue 人", lx + 96, top + 52, white, false)
        guiGraphics.drawString(font, "状态", lx, top + 74, dim, false)
        guiGraphics.drawString(font, state, lx + 96, top + 74, if (state == "排队中") orange else white, false)
        guiGraphics.drawString(font, "地图", lx, top + 96, dim, false)
        val mapName = mapEntries().firstOrNull { it.first == selectedMap() }?.second ?: selectedMap().ifBlank { "自动选择" }
        guiGraphics.drawString(font, "‹ " + mapName + "  ›", lx + 96, top + 96, if (mapRect.contains(mouseX, mouseY)) orange else white, false)
        guiGraphics.drawString(font, "按 M 可随时打开/关闭本面板", lx, top + ph - 24, 0xFF5A626B.toInt(), false)

        // primary
        val startHover = startRect.contains(mouseX, mouseY)
        guiGraphics.fill(startRect.x, startRect.y, startRect.right(), startRect.bottom(), if (startHover) 0xFFFF8A2A.toInt() else orange)
        guiGraphics.fill(startRect.x, startRect.y, startRect.right(), startRect.y + 2, white)
        guiGraphics.drawCenteredString(font, if (status?.inQueue == true) "排队中…（点击取消）" else "开始匹配", startRect.x + startRect.w / 2, startRect.y + 16, 0xFF101010.toInt())

        drawSmall(guiGraphics, leaveRect, "取消匹配", mouseX, mouseY)
        drawSmall(guiGraphics, backRect, "返回主菜单", mouseX, mouseY)
        drawSmall(guiGraphics, closeRect, "×", mouseX, mouseY)

        // character card on the right
        val cx = width - 200
        val panelX = cx - 110
        guiGraphics.fill(panelX, top, panelX + 220, top + 240, 0xBB141820.toInt())
        guiGraphics.fill(panelX, top, panelX + 220, top + 3, orange)
        val skin = DefaultPlayerSkin.getDefaultTexture()
        fun part(u: Int, v: Int, uw: Int, vh: Int, x: Int, y: Int) {
            guiGraphics.blit(skin, x, y, (uw * 4).toInt(), (vh * 4).toInt(), u.toFloat(), v.toFloat(), uw, vh, 64, 64)
        }
        part(8, 8, 8, 8, cx - 16, top + 30)
        part(20, 20, 8, 12, cx - 16, top + 62)
        part(44, 20, 4, 12, cx - 32, top + 62)
        part(36, 52, 4, 12, cx + 16, top + 62)
        part(4, 20, 4, 12, cx - 16, top + 110)
        part(20, 52, 4, 12, cx, top + 110)
        guiGraphics.drawCenteredString(font, Minecraft.getInstance().user.name, cx, top + 170, white)
        guiGraphics.drawCenteredString(font, if (ClientState.inMatch) "对局中" else "准备中", cx, top + 186, orange)
        guiGraphics.drawCenteredString(font, "语音：队内自动接通（需 PV）", cx, top + 216, 0xFF5A626B.toInt())

        super.render(guiGraphics, mouseX, mouseY, partialTick)
    }

    // Draw our own backdrop; skip vanilla/ModernUI background (ModernUI would blur the whole UI).
    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
    }

    private fun drawSmall(guiGraphics: GuiGraphics, r: Rect, label: String, mouseX: Int, mouseY: Int) {
        val hovered = r.contains(mouseX, mouseY)
        val orange = 0xFFFF7A1A.toInt()
        guiGraphics.fill(r.x, r.y, r.right(), r.bottom(), if (hovered) 0x33FFFFFF else 0x1AFFFFFF)
        guiGraphics.fill(r.x, r.y, r.x + 2, r.bottom(), if (hovered) orange else 0xFF5A626B.toInt())
        guiGraphics.drawCenteredString(font, label, r.x + r.w / 2, r.y + 8, 0xFFE8EAED.toInt())
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        if (button == 0) {
            if (startRect.contains(x, y)) {
                val status = MatchUi.lastStatus
                MatchUi.sendQueueAction(if (status?.inQueue == true) "leave" else "join", selectedMap())
                return true
            }
            if (leaveRect.contains(x, y)) { MatchUi.sendQueueAction("leave", ""); return true }
            if (backRect.contains(x, y)) {
                Minecraft.getInstance().disconnect()
                return true
            }
            if (closeRect.contains(x, y)) { onClose(); return true }
            if (mapRect.contains(x, y)) {
                val entries = mapEntries()
                if (entries.isNotEmpty()) mapIndex = (mapIndex + 1) % entries.size
                return true
            }
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (keyCode == InputConstants.KEY_M) { onClose(); return true }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    private data class Rect(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Int, my: Int): Boolean = mx in x until (x + w) && my in y until (y + h)
        fun right() = x + w
        fun bottom() = y + h
    }
}
