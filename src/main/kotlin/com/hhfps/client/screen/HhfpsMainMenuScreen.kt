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
    private var hoverStart = false
    private var hoverNav = -1
    private var tabAnimFrom = 0
    private var tabAnimTo = 0
    private var tabAnimStart = 0L

    private data class Rect(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Int, my: Int) = mx in x until (x + w) && my in y until (y + h)
        fun right() = x + w
        fun bottom() = y + h
    }

    private var startRect = Rect(0, 0, 0, 0)
    private var mapRect = Rect(0, 0, 0, 0)
    private var modeRect = Rect(0, 0, 0, 0)

    /** Responsive layout: cards stack vertically on narrow windows; operator panel is hidden below 1150px. */
    private fun computeLayout() {
        val contentX = 272
        val opW = when {
            width >= 1150 -> 288
            width >= 760 -> 200
            else -> 0
        }
        val opX = if (opW > 0) width - opW - 28 else width
        val contentRight = if (opW > 0) opX - 16 else width - 40
        val cw = (contentRight - contentX).coerceAtLeast(180)
        val cardTop = 162
        if (cw >= 470) {
            modeRect = Rect(contentX, cardTop, 220, 76)
            mapRect = Rect(contentX + 236, cardTop, (cw - 236).coerceAtLeast(200), 76)
            startRect = Rect(contentX, cardTop + 98, cw.coerceAtMost(420), 64)
        } else {
            modeRect = Rect(contentX, cardTop, cw, 76)
            mapRect = Rect(contentX, cardTop + 88, cw, 76)
            startRect = Rect(contentX, cardTop + 186, cw.coerceAtMost(420), 64)
        }
    }

    private fun navRect(index: Int): Rect {
        val x = 28
        val y = 110 + index * 52
        return Rect(x, y, 220, 46)
    }

    override fun init() {
        computeLayout()
        val aw = (width - 272 - 40).coerceIn(120, 280)
        addressBox = EditBox(font, 272, height - 72, aw, 18, Component.literal("服务器地址"))
        addressBox.setMaxLength(128)
        addressBox.value = HhfpsClientConfig.serverAddress.get()
        addRenderableWidget(addressBox)
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        UiKit.background(guiGraphics, width, height)
        computeLayout()
        val t = Util.getMillis()

        drawTopBar(guiGraphics)
        drawNav(guiGraphics, mouseX, mouseY)
        val animT = ((Util.getMillis() - tabAnimStart).coerceIn(0L, 160L) / 160f)
        val slide = ((1f - animT) * 10).toInt()
        val contentPose = guiGraphics.pose()
        contentPose.pushPose()
        contentPose.translate(0.0, slide.toDouble(), 0.0)
        when (selectedTab) {
            0 -> drawMatchmaking(guiGraphics, mouseX, mouseY, t)
            else -> drawComingSoon(guiGraphics)
        }
        contentPose.popPose()
        if (width >= 760) drawOperator(guiGraphics, t, partialTick)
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
            } else if (hovered) {
                g.fill(r.x, r.y, r.right(), r.bottom(), 0x14FFFFFF)
            }
            g.drawString(font, labels[i], r.x + 16, r.y + 9, if (active) UiKit.WHITE else UiKit.FAINT, false)
            g.drawString(font, subs[i], r.x + 16, r.y + 26, if (active) UiKit.DIM else 0x44A0A8B4, false)
        }
        // sliding active indicator
        val at = ((Util.getMillis() - tabAnimStart).coerceIn(0L, 160L) / 160f)
        val fromY = navRect(tabAnimFrom).y.toFloat()
        val toY = navRect(tabAnimTo).y.toFloat()
        val barY = (fromY + (toY - fromY) * at).toInt()
        g.fill(28, barY, 32, barY + 46, UiKit.ORANGE)
    }

    private fun drawMatchmaking(g: GuiGraphics, mouseX: Int, mouseY: Int, t: Long) {
        val x = 272
        val y = 100
        UiKit.bigText(g, font, "匹配", x, y, 1.5f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "MATCHMAKING · 3v3 x 5 · TDM", x + 44, y + 10, UiKit.DIM)
        UiKit.accentUnderline(g, x, y + 44, 96)

        // mode card
        val mr = modeRect
        g.fill(mr.x, mr.y, mr.right(), mr.bottom(), 0x8C0C1016.toInt())
        g.fill(mr.x, mr.y, mr.right(), mr.y + 3, 0x44FFFFFF)
        UiKit.smallLabel(g, font, "模式 MODE", mr.x + 12, mr.y + 12, UiKit.DIM)
        g.drawString(font, "团队死斗", mr.x + 12, mr.y + 30, UiKit.WHITE, false)
        UiKit.smallLabel(g, font, "TEAM DEATHMATCH · 5 队", mr.x + 12, mr.y + 52, UiKit.DIM)

        // map pool: priority order, display only (players do not pick maps)
        val rr = mapRect
        g.fill(rr.x, rr.y, rr.right(), rr.bottom(), 0x8C0C1016.toInt())
        g.fill(rr.x, rr.y, rr.right(), rr.y + 3, 0x44FFFFFF)
        UiKit.smallLabel(g, font, "地图池 MAP POOL（按优先级排序）", rr.x + 12, rr.y + 10, UiKit.DIM)
        val pool = MatchmakerClient.mapEntries()
        if (pool.isEmpty()) {
            UiKit.smallLabel(g, font, "连接匹配服务后加载…", rr.x + 12, rr.y + 28, UiKit.FAINT)
        } else {
            pool.take(4).forEachIndexed { i, e ->
                val line = "%02d  %s".format(i + 1, e.second)
                g.drawString(font, line, rr.x + 12, rr.y + 28 + i * 11, if (i == 0) UiKit.ORANGE else UiKit.WHITE, false)
            }
        }

        drawStartButton(g, mouseX, mouseY, t)

        // matchmaker status
        val phase = MatchmakerClient.phase
        val dot = when (phase) {
            MatchmakerClient.Phase.ASSIGNED -> 0xFFFFB020.toInt()
            MatchmakerClient.Phase.QUEUED -> 0xFF4CD964.toInt()
            else -> 0xFF5A626B.toInt()
        }
        g.fill(x + 2, startRect.bottom() + 20, x + 10, startRect.bottom() + 28, dot)
        val msg = MatchmakerClient.message.ifBlank { "未匹配 · 服务器外匹配，成功后自动连接" }
        UiKit.smallLabel(g, font, msg, x + 18, startRect.bottom() + 20, UiKit.DIM)

        UiKit.smallLabel(g, font, "服务器地址 SERVER", x, height - 82, UiKit.DIM)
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

    private fun drawOperator(g: GuiGraphics, t: Long, tickDelta: Float) {
        if (width < 760) return
        val pw = if (width >= 1150) 288 else 200
        val px = width - pw - 28
        val py = 100
        val ph = height - py - 80
        UiKit.panel(g, px, py, pw, ph, accent = true)
        g.drawString(font, "OPERATOR", px + 16, py + 16, UiKit.ORANGE, false)
        g.drawString(font, "干员展示", px + 16 + font.width("OPERATOR") + 12, py + 16, UiKit.DIM, false)

        val cx = px + pw / 2
        val modelH = ((ph - 190).coerceAtLeast(96)).coerceAtMost(210)
        val feetY = py + 42 + modelH
        val yaw = 16f + (kotlin.math.sin(t / 1800.0) * 7.0).toFloat()
        OperatorRenderer.render(g, cx, feetY, modelH, tickDelta, yaw)

        val name = Minecraft.getInstance().user.name
        g.drawCenteredString(font, name, cx, feetY + 8, UiKit.WHITE)
        g.drawCenteredString(font, "READY · 待命", cx, feetY + 24, UiKit.ORANGE)

        val statsY = py + ph - 92
        UiKit.statBar(g, font, px + 20, statsY, pw - 40, "机动", 0.72f)
        UiKit.statBar(g, font, px + 20, statsY + 16, pw - 40, "火力", 0.88f)
        UiKit.statBar(g, font, px + 20, statsY + 32, pw - 40, "防护", 0.64f)
        UiKit.rifle(g, px + 90, py + ph - 34, 1.1f)
    }

    private fun drawBottomBar(g: GuiGraphics) {
        val y = height - 28
        g.fill(0, y, width, height, 0xD0080A0E.toInt())
        g.fill(0, y, width, y + 2, 0x33FFFFFF)
        val queueText = "队列 " + MatchmakerClient.queueSize + " 人"
        UiKit.pill(g, 28, y + 4, queueText, font)
        val hint = "服务器外匹配 · 成功后自动连接 · 对局中按 M"
        g.drawString(font, hint, width / 2 - font.width(hint) / 2, y + 8, UiKit.FAINT, false)
        val url = "MATCHMAKER · " + MatchmakerClient.baseUrl()
        if (width >= 900) g.drawString(font, url, width - 28 - font.width(url), y + 8, UiKit.FAINT, false)
    }

    // draw our own backdrop; skip vanilla panorama/blur (ModernUI would blur the whole UI)
    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
    }

    // ---- interaction ----

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        if (button == 0) {
            for (i in 0 until 5) {
                if (navRect(i).contains(x, y)) {
                    UiKit.click()
                    tabAnimFrom = tabAnimTo
                    tabAnimTo = i
                    tabAnimStart = Util.getMillis()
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
                if (startRect.contains(x, y)) { UiKit.click(); onStartMatch(); return true }
            }
        }
        return false
    }

    private fun onStartMatch() {
        val name = Minecraft.getInstance().user.name
        when (MatchmakerClient.phase) {
            MatchmakerClient.Phase.QUEUED, MatchmakerClient.Phase.ASSIGNED -> MatchmakerClient.leave(name)
            MatchmakerClient.Phase.IDLE -> MatchmakerClient.join(name, "")
        }
    }

    override fun onClose() {
        // stay on the main menu (title screen replacement)
    }
}
