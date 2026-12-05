package com.hhfps.client.screen

import com.hhfps.client.ClientState
import com.hhfps.client.MatchUi
import com.hhfps.config.HhfpsClientConfig
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * "对局大厅" panel (auto-opened after direct connect; closed when a match starts).
 * Styled like the main menu: tactical background, status cards, operator card.
 */
class MatchMenuScreen : Screen(Component.literal("HHFPS 对局大厅")) {

    private data class Rect(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Int, my: Int) = mx in x until (x + w) && my in y until (y + h)
        fun right() = x + w
        fun bottom() = y + h
    }

    private var startRect = Rect(0, 0, 0, 0)
    private var backRect = Rect(0, 0, 0, 0)
    private var closeRect = Rect(0, 0, 0, 0)
    private var mapRect = Rect(0, 0, 0, 0)
    private var mapIndex = 0

    private fun mapEntries(): List<Pair<String, String>> = MatchUi.mapEntries()

    private fun selectedMap(): String {
        val entries = mapEntries()
        return entries.getOrNull(mapIndex)?.first ?: HhfpsClientConfig.preferredMap.get()
    }

    override fun init() {
        val cx = 52
        val top = height / 2 - 150
        startRect = Rect(cx, top + 232, 340, 60)
        backRect = Rect(cx, top + 306, 165, 26)
        closeRect = Rect(width - 46, 24, 30, 20)
        mapRect = Rect(cx + 110, top + 118, 260, 20)
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        UiKit.background(guiGraphics, width, height)
        guiGraphics.fill(0, 0, width, height, 0x88000000.toInt())
        val t = Util.getMillis()

        // top bar
        guiGraphics.fill(0, 0, width, 46, 0xD0080A0E.toInt())
        guiGraphics.fill(0, 46, width, 48, UiKit.ORANGE)
        guiGraphics.fill(28, 17, 38, 27, UiKit.ORANGE)
        UiKit.bigText(guiGraphics, font, "HHFPS", 46, 10, 1.6f, UiKit.WHITE)
        UiKit.smallLabel(guiGraphics, font, "对局大厅 · MATCH LOBBY", 46, 32, UiKit.DIM)
        drawSmall(guiGraphics, closeRect, "×", mouseX, mouseY)

        // status panel
        val cx = 52
        val top = height / 2 - 150
        UiKit.panel(guiGraphics, cx - 16, top - 16, 372, 380, accent = true)
        UiKit.bigText(guiGraphics, font, "对局大厅", cx, top, 1.5f, UiKit.WHITE)
        UiKit.smallLabel(guiGraphics, font, "MATCH LOBBY · 等待对局", cx + 96, top + 10, UiKit.DIM)
        UiKit.accentUnderline(guiGraphics, cx, top + 46, 110)

        val status = MatchUi.lastStatus
        val queue = status?.queueSize ?: 0
        val state = when {
            status == null -> "已连接 · 等待队列数据"
            ClientState.inMatch -> "对局中"
            status.inQueue -> "排队中"
            else -> "空闲"
        }
        UiKit.smallLabel(guiGraphics, font, "模式", cx, top + 64, UiKit.DIM)
        guiGraphics.drawString(font, "团队死斗 · 3v3 x 5", cx + 110, top + 64, UiKit.WHITE, false)
        UiKit.smallLabel(guiGraphics, font, "队列", cx, top + 90, UiKit.DIM)
        guiGraphics.drawString(font, "$queue 人", cx + 110, top + 90, UiKit.WHITE, false)
        UiKit.smallLabel(guiGraphics, font, "状态", cx, top + 116, UiKit.DIM)
        guiGraphics.drawString(font, state, cx + 110, top + 116, if (state == "排队中") UiKit.ORANGE else UiKit.WHITE, false)
        UiKit.smallLabel(guiGraphics, font, "地图", cx, top + 142, UiKit.DIM)
        val mapName = mapEntries().firstOrNull { it.first == selectedMap() }?.second ?: selectedMap().ifBlank { "自动选择" }
        guiGraphics.drawString(font, "« $mapName »", cx + 110, top + 142, if (mapRect.contains(mouseX, mouseY)) UiKit.ORANGE else UiKit.WHITE, false)
        UiKit.smallLabel(guiGraphics, font, "M 切换面板 · 直连进服会显示此大厅", cx, top + 170, UiKit.FAINT)

        // primary button
        val queued = status?.inQueue == true
        val hover = startRect.contains(mouseX, mouseY)
        guiGraphics.fill(startRect.x, startRect.y, startRect.right(), startRect.bottom(), if (hover) 0xFFFF8A2A.toInt() else UiKit.ORANGE)
        guiGraphics.fill(startRect.x, startRect.y, startRect.right(), startRect.y + 2, UiKit.WHITE)
        val label = if (queued) "取消匹配" else "开始匹配"
        guiGraphics.drawCenteredString(font, label, startRect.x + startRect.w / 2, startRect.y + startRect.h / 2 - 4, UiKit.TEXT_DARK)
        drawSmall(guiGraphics, backRect, "返回主菜单", mouseX, mouseY)

        // operator card
        val pw = 240
        val px = width - pw - 44
        val py = height / 2 - 130
        UiKit.panel(guiGraphics, px, py, pw, 300, accent = true)
        guiGraphics.drawString(font, "OPERATOR", px + 16, py + 16, UiKit.ORANGE, false)
        val sway = (kotlin.math.sin(t / 900.0) * 2.5).toInt()
        UiKit.character(guiGraphics, px + pw / 2, py + 48 + sway, 4.0f)
        guiGraphics.drawCenteredString(font, Minecraft.getInstance().user.name, px + pw / 2, py + 218, UiKit.WHITE)
        guiGraphics.drawCenteredString(font, if (ClientState.inMatch) "对局中" else "准备中", px + pw / 2, py + 234, UiKit.ORANGE)
        UiKit.rifle(guiGraphics, px + 46, py + 262, 1.0f)

        super.render(guiGraphics, mouseX, mouseY, partialTick)
    }

    private fun drawSmall(g: GuiGraphics, r: Rect, label: String, mouseX: Int, mouseY: Int) {
        val hovered = r.contains(mouseX, mouseY)
        g.fill(r.x, r.y, r.right(), r.bottom(), if (hovered) 0x33FFFFFF else 0x1AFFFFFF)
        g.fill(r.x, r.y, r.x + 2, r.bottom(), if (hovered) UiKit.ORANGE else 0xFF5A626B.toInt())
        g.drawCenteredString(font, label, r.x + r.w / 2, r.y + 6, 0xFFE8EAED.toInt())
    }

    // ---- interaction ----

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        if (button == 0) {
            if (startRect.contains(x, y)) {
                val status = MatchUi.lastStatus
                MatchUi.sendQueueAction(if (status?.inQueue == true) "leave" else "join", selectedMap())
                return true
            }
            if (backRect.contains(x, y)) { Minecraft.getInstance().disconnect(); return true }
            if (closeRect.contains(x, y)) { onClose(); return true }
            if (mapRect.contains(x, y)) {
                val entries = mapEntries()
                if (entries.isNotEmpty()) mapIndex = (mapIndex + 1) % entries.size
                return true
            }
        }
        return false
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (keyCode == InputConstants.KEY_M) { onClose(); return true }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }
}
