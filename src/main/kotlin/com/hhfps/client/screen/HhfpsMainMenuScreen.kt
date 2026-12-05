package com.hhfps.client.screen

import com.hhfps.client.MatchmakerClient
import com.hhfps.config.HhfpsClientConfig
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.minecraft.network.chat.Component

/**
 * COD/CS2-style main menu replacing the vanilla title screen.
 *
 * Layout: top bar (logo/version), left navigation tabs, center matchmaking cards with the
 * primary START MATCH button, right operator showcase (character + rifle + stat bars),
 * bottom status bar. Matchmaking itself runs over the pre-connection HTTP service.
 */
class HhfpsMainMenuScreen : Screen(Component.literal("HHFPS")) {

    private lateinit var addressBox: EditBox
    private var selectedTab = 0
    private var mapIndex = 0
    private var hoverStart = false
    private var hoverMap = false
    private var hoverNav = -1

    private data class Rect(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Int, my: Int) = mx in x until (x + w) && my in y until (y + h)
        fun right() = x + w
        fun bottom() = y + h
    }

    private var startRect = Rect(0, 0, 0, 0)
    private var mapRect = Rect(0, 0, 0, 0)

    private fun mapOptions(): List<String> =
        HhfpsClientConfig.mapOptions.get().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun selectedMap(): String = mapOptions().getOrElse(mapIndex) { "" }

    private fun navRect(index: Int): Rect {
        val x = 28
        val y = 110 + index * 52
        return Rect(x, y, 220, 46)
    }

    override fun init() {
        addressBox = EditBox(font, 272, height - 94, 280, 18, Component.literal("服务器地址"))
        addressBox.setMaxLength(128)
        addressBox.value = HhfpsClientConfig.serverAddress.get()
        addRenderableWidget(addressBox)

        startRect = Rect(272, 100 + 160, 420, 64)
        mapRect = Rect(272 + 236, 100 + 62, 300, 76)
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        UiKit.background(guiGraphics, width, height)
        val t = Util.getMillis()

        drawTopBar(guiGraphics)
        drawNav(guiGraphics, mouseX, mouseY)
        when (selectedTab) {
            0 -> drawMatchmaking(guiGraphics, mouseX, mouseY, t)
            else -> drawComingSoon(guiGraphics)
        }
        drawOperator(guiGraphics, t)
        drawBottomBar(guiGraphics)
        super.render(guiGraphics, mouseX, mouseY, partialTick)
    }

    private fun drawTopBar(g: GuiGraphics) {
        g.fill(0, 0, width, 46, 0xD0080A0E.toInt())
        g.fill(0, 46, width, 48, UiKit.ORANGE)
        g.fill(28, 17, 38, 27, UiKit.ORANGE)
        UiKit.bigText(g, font, "HHFPS", 46, 10, 1.6f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "MODERN COMBAT CORE  ·  MC 1.21.1 / NEOFORGE", 46, 32, UiKit.DIM)
        val ver = "v0.1.0"
        g.drawString(font, ver, width - 28 - font.width(ver), 17, UiKit.DIM, false)
    }

    private fun drawNav(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        hoverNav = -1
        val labels = listOf("匹配 MATCHMAKING", "装备 LOADOUT", "排行 RANKS", "设置 OPTIONS", "退出 EXIT")
        val subs = listOf("选择模式与地图，排队匹配", "配装与改枪码（即将推出）", "枪械等级与段位（即将推出）", "游戏设置", "退出游戏")
        for (i in labels.indices) {
            val r = navRect(i)
            val hovered = r.contains(mouseX, mouseY)
            if (hovered) hoverNav = i
            val active = i == selectedTab
            if (active) {
                g.fill(r.x, r.y, r.right(), r.bottom(), 0x26FFFFFF)
                g.fill(r.x, r.y, r.x + 4, r.bottom(), UiKit.ORANGE)
            } else if (hovered) {
                g.fill(r.x, r.y, r.right(), r.bottom(), 0x14FFFFFF)
            }
            g.drawString(font, labels[i], r.x + 16, r.y + 9, if (active) UiKit.WHITE else UiKit.FAINT, false)
            g.drawString(font, subs[i], r.x + 16, r.y + 26, if (active) UiKit.DIM else 0x44A0A8B4, false)
        }
    }

    private fun drawMatchmaking(g: GuiGraphics, mouseX: Int, mouseY: Int, t: Long) {
        val x = 272
        val y = 100
        UiKit.bigText(g, font, "匹配", x, y, 1.5f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "MATCHMAKING · 3v3 x 5 · TDM", x + 44, y + 10, UiKit.DIM)
        UiKit.accentUnderline(g, x, y + 44, 96)

        // mode card
        g.fill(x, y + 62, x + 220, y + 138, 0x8C0C1016.toInt())
        g.fill(x, y + 62, x + 220, y + 65, 0x44FFFFFF)
        UiKit.smallLabel(g, font, "模式 MODE", x + 12, y + 74, UiKit.DIM)
        g.drawString(font, "团队死斗", x + 12, y + 92, UiKit.WHITE, false)
        UiKit.smallLabel(g, font, "TEAM DEATHMATCH · 5 队", x + 12, y + 114, UiKit.DIM)

        // map card
        hoverMap = mapRect.contains(mouseX, mouseY)
        g.fill(mapRect.x, mapRect.y, mapRect.right(), mapRect.bottom(), 0x8C0C1016.toInt())
        g.fill(mapRect.x, mapRect.y, mapRect.right(), mapRect.y + 3, if (hoverMap) UiKit.ORANGE else 0x44FFFFFF)
        UiKit.smallLabel(g, font, "地图 MAP（点击切换）", mapRect.x + 12, mapRect.y + 12, UiKit.DIM)
        val mapName = mapOptions().getOrNull(mapIndex)?.ifBlank { "自动选择" } ?: "自动选择"
        g.drawString(font, "« $mapName »", mapRect.x + 12, mapRect.y + 32, if (hoverMap) UiKit.ORANGE else UiKit.WHITE, false)
        val pref = HhfpsClientConfig.preferredMap.get()
        UiKit.smallLabel(g, font, "上次选择: " + pref.ifBlank { "无" }, mapRect.x + 12, mapRect.y + 54, UiKit.DIM)

        drawStartButton(g, mouseX, mouseY, t)

        // matchmaker status
        val phase = MatchmakerClient.phase
        val dot = when (phase) {
            MatchmakerClient.Phase.ASSIGNED -> 0xFFFFB020.toInt()
            MatchmakerClient.Phase.QUEUED -> 0xFF4CD964.toInt()
            else -> 0xFF5A626B.toInt()
        }
        g.fill(x + 2, startRect.bottom() + 22, x + 10, startRect.bottom() + 30, dot)
        val msg = MatchmakerClient.message.ifBlank { "未匹配 · 匹配在服务器外完成，成功后自动连接" }
        UiKit.smallLabel(g, font, msg, x + 18, startRect.bottom() + 22, UiKit.DIM)

        UiKit.smallLabel(g, font, "服务器地址 SERVER（匹配成功后自动连接）", x, height - 116, UiKit.DIM)

        if (selectedTab == 0) addressBox.visible = true
    }

    private fun drawStartButton(g: GuiGraphics, mouseX: Int, mouseY: Int, t: Long) {
        val r = startRect
        hoverStart = r.contains(mouseX, mouseY)
        val phase = MatchmakerClient.phase
        val pulse = (kotlin.math.sin(t / 420.0) * 0.5 + 0.5).toFloat()
        if (phase == MatchmakerClient.Phase.QUEUED || phase == MatchmakerClient.Phase.ASSIGNED) {
            val grow = (4 + (pulse * 6).toInt())
            g.fill(r.x - grow, r.y - grow, r.right() + grow, r.bottom() + grow, ((0.25f + pulse * 0.2f) * 255).toInt() shl 24 or (UiKit.ORANGE and 0xFFFFFF))
        }
        g.fill(r.x, r.y, r.right(), r.bottom(), if (hoverStart) 0xFFFF8A2A.toInt() else UiKit.ORANGE)
        g.fill(r.x, r.y, r.right(), r.y + 2, UiKit.WHITE)
        g.fill(r.x, r.bottom() - 2, r.right(), r.bottom(), 0xFFB05A12.toInt())
        val label = when (phase) {
            MatchmakerClient.Phase.QUEUED -> "取消匹配  ·  排队中 " + MatchmakerClient.queueSize + " 人"
            MatchmakerClient.Phase.ASSIGNED -> "匹配成功  ·  正在连接服务器…"
            else -> "开始匹配  ·  START MATCH"
        }
        g.drawCenteredString(font, label, r.x + r.w / 2, r.y + r.h / 2 - 4, UiKit.TEXT_DARK)
        UiKit.smallLabel(g, font, "ENTER 快速匹配", r.x + 12, r.y + r.h - 16, 0x66101010)
    }

    private fun drawComingSoon(g: GuiGraphics) {
        val x = 272
        UiKit.bigText(g, font, "即将推出", x, 130, 1.6f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "COMING SOON · 该页面将在后续版本开放", x, 190, UiKit.DIM)
    }

    private fun drawOperator(g: GuiGraphics, t: Long) {
        val pw = 288
        val px = width - pw - 28
        val py = 100
        val ph = height - py - 80
        UiKit.panel(g, px, py, pw, ph, accent = true)
        g.drawString(font, "OPERATOR", px + 16, py + 16, UiKit.ORANGE, false)
        g.drawString(font, "干员展示", px + 16 + font.width("OPERATOR") + 12, py + 16, UiKit.DIM, false)

        val sway = (kotlin.math.sin(t / 900.0) * 3.0).toInt()
        val cx = px + pw / 2
        val top = py + 44 + sway
        UiKit.character(g, cx, top, 5.2f)

        val name = Minecraft.getInstance().user.name
        g.drawCenteredString(font, name, cx, top + 208, UiKit.WHITE)
        g.drawCenteredString(font, "READY · 待命", cx, top + 224, UiKit.ORANGE)

        val statsY = top + 256
        UiKit.statBar(g, font, px + 20, statsY, pw - 40, "机动", 0.72f)
        UiKit.statBar(g, font, px + 20, statsY + 16, pw - 40, "火力", 0.88f)
        UiKit.statBar(g, font, px + 20, statsY + 32, pw - 40, "防护", 0.64f)

        UiKit.rifle(g, px + 40, py + ph - 66, 1.4f)
        g.drawString(font, "TACZ · 军械库就绪", px + 16, py + ph - 24, UiKit.DIM, false)
    }

    private fun drawBottomBar(g: GuiGraphics) {
        val y = height - 44
        g.fill(0, y, width, height, 0xD0080A0E.toInt())
        g.fill(0, y, width, y + 2, 0x33FFFFFF)
        val queueText = "队列 " + MatchmakerClient.queueSize + " 人"
        UiKit.pill(g, 28, y + 12, queueText, font)
        val hint = "匹配在服务器之外完成 · 成功后自动连接 · 对局中按 M 打开面板"
        g.drawString(font, hint, width / 2 - font.width(hint) / 2, y + 18, UiKit.FAINT, false)
        val url = "MATCHMAKER · " + MatchmakerClient.baseUrl()
        g.drawString(font, url, width - 28 - font.width(url), y + 18, UiKit.FAINT, false)
    }

    // ---- interaction ----

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        if (button == 0) {
            for (i in 0 until 5) {
                if (navRect(i).contains(x, y)) {
                    when (i) {
                        0 -> selectedTab = 0
                        1, 2 -> selectedTab = i
                        3 -> Minecraft.getInstance().setScreen(OptionsScreen(this, Minecraft.getInstance().options))
                        4 -> Minecraft.getInstance().stop()
                    }
                    return true
                }
            }
            if (selectedTab == 0) {
                if (startRect.contains(x, y)) { onStartMatch(); return true }
                if (mapRect.contains(x, y)) {
                    if (mapOptions().isNotEmpty()) mapIndex = (mapIndex + 1) % mapOptions().size
                    HhfpsClientConfig.preferredMap.set(selectedMap())
                    return true
                }
            }
        }
        return false
    }

    private fun onStartMatch() {
        val name = Minecraft.getInstance().user.name
        when (MatchmakerClient.phase) {
            MatchmakerClient.Phase.QUEUED, MatchmakerClient.Phase.ASSIGNED -> MatchmakerClient.leave(name)
            MatchmakerClient.Phase.IDLE -> MatchmakerClient.join(name, selectedMap())
        }
    }

    override fun onClose() {
        // stay on the main menu (title screen replacement)
    }
}
