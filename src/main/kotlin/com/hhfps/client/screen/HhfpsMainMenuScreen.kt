package com.hhfps.client.screen

import com.hhfps.client.ClientState
import com.hhfps.client.MatchUi
import com.hhfps.client.MatchmakerClient
import com.hhfps.config.HhfpsClientConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.client.multiplayer.resolver.ServerAddress
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.network.chat.Component

/**
 * CS2-style main menu replacing the vanilla title screen.
 *
 * Dark tactical gradient + orange accent, big title block on the left, primary
 * "开始匹配" button and match configuration rows, character billboard on the right.
 * Matchmaking configuration lives here; the live queue screen appears after connecting.
 */
class HhfpsMainMenuScreen : Screen(Component.literal("HHFPS")) {

    private lateinit var addressBox: EditBox
    private var mapIndex: Int = 0

    private var startRect: Rect = Rect(0, 0, 0, 0)
    private var mapRect: Rect = Rect(0, 0, 0, 0)
    private var settingsRect: Rect = Rect(0, 0, 0, 0)
    private var quitRect: Rect = Rect(0, 0, 0, 0)

    private fun mapOptions(): List<String> =
        HhfpsClientConfig.mapOptions.get().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun selectedMap(): String = mapOptions().getOrElse(mapIndex) { "" }

    private fun leftX(): Int = 52
    private fun contentTop(): Int = height / 2 - 88

    override fun init() {
        addressBox = EditBox(font, leftX(), height - 36, 190, 18, Component.literal("服务器地址"))
        addressBox.setMaxLength(128)
        addressBox.value = HhfpsClientConfig.serverAddress.get()
        addRenderableWidget(addressBox)

        val lx = leftX()
        val top = contentTop()
        startRect = Rect(lx, top + 44, 300, 46)
        mapRect = Rect(lx, top + 104, 300, 24)
        settingsRect = Rect(lx, top + 138, 145, 24)
        quitRect = Rect(lx + 155, top + 138, 145, 24)
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        drawBackdrop(guiGraphics)
        drawTitle(guiGraphics)
        drawCharacterPanel(guiGraphics)

        val lx = leftX()
        val top = contentTop()
        val orange = 0xFFFF7A1A.toInt()
        val dim = 0xFF8A9099.toInt()
        val white = 0xFFFFFFFF.toInt()

        // primary "start match" button (matchmaking happens BEFORE joining the server)
        val startHover = startRect.contains(mouseX, mouseY)
        guiGraphics.fill(startRect.x, startRect.y, startRect.right(), startRect.bottom(), if (startHover) 0xFFFF8A2A.toInt() else orange)
        guiGraphics.fill(startRect.x, startRect.y, startRect.right(), startRect.y + 2, white)
        val startLabel = when (MatchmakerClient.phase) {
            MatchmakerClient.Phase.QUEUED -> "取消匹配  ·  排队中 ${MatchmakerClient.queueSize} 人"
            MatchmakerClient.Phase.ASSIGNED -> "匹配成功  ·  正在连接服务器…"
            MatchmakerClient.Phase.IDLE -> "开始匹配  ·  START MATCH"
        }
        guiGraphics.drawCenteredString(font, startLabel, startRect.x + startRect.w / 2, startRect.y + 16, 0xFF101010.toInt())

        // match config rows
        guiGraphics.drawString(font, "匹配模式", lx, top + 88, dim, false)
        guiGraphics.drawString(font, "团队死斗 · 3v3 x 5 · 15 人", lx + 96, top + 88, white, false)

        guiGraphics.drawString(font, "地图", lx, top + 110, dim, false)
        val mapText = "‹ " + selectedMap().ifBlank { "自动选择" } + "  ›"
        guiGraphics.drawString(font, mapText, lx + 96, top + 110, if (mapRect.contains(mouseX, mouseY)) orange else 0xFFE8EAED.toInt(), false)

        drawSmallButton(guiGraphics, settingsRect, "设置", mouseX, mouseY)
        drawSmallButton(guiGraphics, quitRect, "退出游戏", mouseX, mouseY)

        // footer: server + matchmaking status
        guiGraphics.drawString(font, "服务器地址", lx, height - 52, dim, false)
        guiGraphics.drawString(font, "服务器地址（匹配成功后自动连接，无需先连服）", lx, height - 64, dim, false)
        val mm = MatchmakerClient.message.ifBlank { "未匹配（匹配在服务器外完成，成功后才连接）" }
        guiGraphics.drawString(font, mm, lx + 96, height - 52, if (MatchmakerClient.phase != MatchmakerClient.Phase.IDLE) orange else dim, false)
        guiGraphics.drawString(font, "对局中按 M 打开对局面板", lx, height - 14, 0xFF5A626B.toInt(), false)

        super.render(guiGraphics, mouseX, mouseY, partialTick)
    }

    // Draw our own backdrop; skip vanilla/ModernUI background (ModernUI would blur the whole UI).
    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
    }

    private fun drawBackdrop(guiGraphics: GuiGraphics) {
        val w = width
        val h = height
        for (i in 0 until 16) {
            val color = lerpColor(0xFF0B0E14.toInt(), 0xFF161B22.toInt(), i / 15f)
            val y0 = (h * i / 16f).toInt()
            val y1 = (h * (i + 1) / 16f).toInt()
            guiGraphics.fill(0, y0, w, y1.coerceAtMost(h), color)
        }
        for (i in 0 until 5) {
            val x = w - 120 - i * 70
            guiGraphics.fill(x, 0, x + 18, h, 0x0DFF7A1A)
        }
        guiGraphics.fill(32, 0, 35, h, 0xFFFF7A1A.toInt())
        guiGraphics.fill(0, 0, w, 3, 0xFFFF7A1A.toInt())
        guiGraphics.fill(0, h - 96, w, h, 0xB0000000.toInt())
    }

    private fun drawTitle(guiGraphics: GuiGraphics) {
        val pose = guiGraphics.pose()
        val lx = leftX()
        pose.pushPose()
        pose.scale(4.0f, 4.0f, 1.0f)
        guiGraphics.drawString(font, "HHFPS", lx / 4 + 1, 30, 0xFFFFFFFF.toInt(), false)
        pose.popPose()
        guiGraphics.fill(lx, 82, lx + 56, 85, 0xFFFF7A1A.toInt())
        guiGraphics.drawString(font, "MODERN COMBAT CORE", lx + 66, 74, 0xFFFFFFFF.toInt(), false)
        guiGraphics.drawString(font, "MINECRAFT 1.21.1  ·  NEOFORGE", lx + 66, 90, 0xFF8A9099.toInt(), false)
    }

    private fun drawCharacterPanel(guiGraphics: GuiGraphics) {
        val pw = 250
        val ph = 300
        val px = width - pw - 44
        val py = height / 2 - ph / 2
        guiGraphics.fill(px, py, px + pw, py + ph, 0x9914181F.toInt())
        guiGraphics.fill(px, py, px + pw, py + 3, 0xFFFF7A1A.toInt())
        guiGraphics.fill(px, py + ph - 3, px + pw, py + ph, 0xFFFF7A1A.toInt())

        drawCharacter(guiGraphics, px + pw / 2, py + 26)

        val name = Minecraft.getInstance().user.name
        guiGraphics.drawCenteredString(font, name, px + pw / 2, py + ph - 66, 0xFFFFFFFF.toInt())
        guiGraphics.drawCenteredString(font, "OPERATOR · 待命", px + pw / 2, py + ph - 50, 0xFFFF7A1A.toInt())
        guiGraphics.drawString(font, "等待加入对局 · 点击左侧开始匹配", px + 16, py + ph - 32, 0xFF5A626B.toInt(), false)
    }

    /** Billboard character built from the default skin texture (64x64 layout). */
    private fun drawCharacter(guiGraphics: GuiGraphics, cx: Int, top: Int) {
        val skin = DefaultPlayerSkin.getDefaultTexture()
        val s = 6f
        val head = (8f * s).toInt()
        val bodyW = (8f * s).toInt()
        val bodyH = (12f * s).toInt()
        val armW = (4f * s).toInt()
        val armH = (12f * s).toInt()
        val footY = top + head + bodyH + armH + 8

        guiGraphics.fill(cx - 60, footY, cx + 60, footY + 3, 0xFFFF7A1A.toInt())
        guiGraphics.fill(cx - 46, footY + 3, cx + 46, footY + 6, 0x33000000)

        fun part(u: Int, v: Int, uw: Int, vh: Int, x: Int, y: Int) {
            guiGraphics.blit(skin, x, y, (uw * s).toInt(), (vh * s).toInt(), u.toFloat(), v.toFloat(), uw, vh, 64, 64)
        }

        part(8, 8, 8, 8, cx - head / 2, top)
        part(20, 20, 8, 12, cx - bodyW / 2, top + head)
        part(44, 20, 4, 12, cx - bodyW / 2 - armW, top + head)
        part(36, 52, 4, 12, cx + bodyW / 2, top + head)
        part(4, 20, 4, 12, cx - bodyW / 2, top + head + bodyH)
        part(20, 52, 4, 12, cx, top + head + bodyH)
    }

    private fun drawSmallButton(guiGraphics: GuiGraphics, r: Rect, label: String, mouseX: Int, mouseY: Int) {
        val hovered = r.contains(mouseX, mouseY)
        guiGraphics.fill(r.x, r.y, r.right(), r.bottom(), if (hovered) 0x33FFFFFF else 0x1AFFFFFF)
        guiGraphics.fill(r.x, r.y, r.x + 2, r.bottom(), if (hovered) 0xFFFF7A1A.toInt() else 0xFF5A626B.toInt())
        guiGraphics.drawCenteredString(font, label, r.x + r.w / 2, r.y + 8, 0xFFE8EAED.toInt())
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        val ar = (a shr 16) and 0xFF; val ag = (a shr 8) and 0xFF; val ab = a and 0xFF; val aa = (a ushr 24) and 0xFF
        val br = (b shr 16) and 0xFF; val bg = (b shr 8) and 0xFF; val bb = b and 0xFF; val ba = (b ushr 24) and 0xFF
        fun l(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
        return (l(aa, ba) shl 24) or (l(ar, br) shl 16) or (l(ag, bg) shl 8) or l(ab, bb)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        if (button == 0) {
            if (startRect.contains(x, y)) { onStartMatch(); return true }
            if (mapRect.contains(x, y)) {
                if (mapOptions().isNotEmpty()) mapIndex = (mapIndex + 1) % mapOptions().size
                HhfpsClientConfig.preferredMap.set(selectedMap())
                return true
            }
            if (settingsRect.contains(x, y)) {
                val mc = Minecraft.getInstance()
                mc.setScreen(OptionsScreen(this, mc.options))
                return true
            }
            if (quitRect.contains(x, y)) { Minecraft.getInstance().stop(); return true }
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    /** Queue before joining the server; connection happens after ASSIGNED. */
    private fun onStartMatch() {
        val name = Minecraft.getInstance().user.name
        when (MatchmakerClient.phase) {
            MatchmakerClient.Phase.QUEUED, MatchmakerClient.Phase.ASSIGNED -> MatchmakerClient.leave(name)
            MatchmakerClient.Phase.IDLE -> MatchmakerClient.join(name, selectedMap())
        }
    }

    private fun connectToServer() {
        val addr = addressBox.value.trim().ifBlank { "localhost" }
        HhfpsClientConfig.serverAddress.set(addr)
        val mc = Minecraft.getInstance()
        val serverData = ServerData("HHFPS", addr, ServerData.Type.OTHER)
        net.minecraft.client.gui.screens.ConnectScreen.startConnecting(
            this, mc, ServerAddress.parseString(addr), serverData, false, null,
        )
    }

    private data class Rect(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Int, my: Int): Boolean = mx in x until (x + w) && my in y until (y + h)
        fun right() = x + w
        fun bottom() = y + h
    }
}
