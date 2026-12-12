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
    private var loggedPanel = false
    private var initialTabApplied = false
    private var btnOpenLoadout = Rect(0, 0, 0, 0)
    private var btnPartyA = Rect(0, 0, 0, 0)
    private var btnPartyB = Rect(0, 0, 0, 0)
    private var btnRange = Rect(0, 0, 0, 0)
    private var inviteRects: List<Pair<String, Rect>> = emptyList()
    private var onlineRects: List<Pair<String, Rect>> = emptyList()

    private data class Rect(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Int, my: Int) = mx in x until (x + w) && my in y until (y + h)
        fun right() = x + w
        fun bottom() = y + h
    }

    private var startRect = Rect(0, 0, 0, 0)
    private var mapRect = Rect(0, 0, 0, 0)
    private var modeRect = Rect(0, 0, 0, 0)
    private var contentX = 272
    private var contentTop = 100
    private var topBar = 46
    private var compact = false

    /** Compact (narrow) layout: horizontal tab strip, cards in a narrow left column. */
    private fun computeLayout() {
        compact = width < 760 || height < 400
        topBar = if (compact) 36 else 46
        contentX = if (compact) 8 else 272
        contentTop = if (compact) topBar + 34 else 162
        // the middle of the screen belongs to the player model: the column never takes more than
        // half the width, so the 3D scene stays visible
        val cap = if (compact) (width * 0.52f).toInt().coerceAtLeast(180) else 470
        val contentRight = (contentX + cap).coerceAtMost(width - 8)
        val cw = (contentRight - contentX).coerceAtLeast(110)
        val cardH = if (compact) 34 else 76
        val gap = if (compact) 6 else 8
        val stack = cw < 470
        if (!stack) {
            modeRect = Rect(contentX, contentTop, 220, cardH)
            mapRect = Rect(contentX + 236, contentTop, (cw - 236).coerceAtLeast(200), cardH)
            startRect = Rect(contentX, contentTop + cardH + 22, cw.coerceAtMost(420), if (compact) 44 else 64)
        } else {
            modeRect = Rect(contentX, contentTop, cw, cardH)
            mapRect = Rect(contentX, contentTop + cardH + gap, cw, cardH)
            startRect = Rect(contentX, contentTop + 2 * cardH + gap * 2, cw.coerceAtMost(420), if (compact) 40 else 64)
        }
    }

    private fun navRect(index: Int): Rect =
        if (compact) {
            val w = ((width - 16) / 5).coerceIn(48, 96)
            Rect(8 + index * w, topBar + 6, w - 4, 18)
        } else {
            Rect(28, 110 + index * 52, 220, 46)
        }

    override fun init() {
        computeLayout()
        if (!initialTabApplied) {
            initialTabApplied = true
            System.getenv("HHFPS_TAB")?.toIntOrNull()?.let { selectedTab = it.coerceIn(0, 4) }
        }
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
            1 -> drawLoadout(guiGraphics, mouseX, mouseY)
            2 -> drawRanks(guiGraphics)
            else -> drawComingSoon(guiGraphics)
        }
        contentPose.popPose()
        drawBottomBar(guiGraphics)
        if (compact) addressBox.visible = false
        super.render(guiGraphics, mouseX, mouseY, partialTick)
    }

    private fun drawTopBar(g: GuiGraphics) {
        g.fill(0, 0, width, topBar, 0xD0080A0E.toInt())
        g.fill(0, topBar, width, topBar + 2, UiKit.ORANGE)
        g.fill(28, 15, 38, 25, UiKit.ORANGE)
        UiKit.bigText(g, font, "HHFPS", 46, 8, 1.6f, UiKit.WHITE)
        if (!compact) UiKit.smallLabel(g, font, "MODERN COMBAT CORE  ·  MC 1.21.1 / NEOFORGE", 46, 32, UiKit.DIM)
        val ver = "v0.1.0"
        g.drawString(font, ver, width - 28 - font.width(ver), 15, UiKit.DIM, false)
    }

    private fun drawNav(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        hoverNav = -1
        val labels = listOf("匹配 MATCHMAKING", "装备 LOADOUT", "排行 RANKS", "设置 OPTIONS", "退出 EXIT")
        val shortLabels = listOf("匹配", "装备", "排行", "设置", "退出")
        val subs = listOf("选择模式与地图，排队匹配", "配装与改枪台", "枪械等级与段位（即将推出）", "游戏设置", "退出游戏")
        if (compact) {
            for (i in shortLabels.indices) {
                val r = navRect(i)
                val hovered = r.contains(mouseX, mouseY)
                if (hovered) hoverNav = i
                val active = i == selectedTab
                g.fill(r.x, r.y, r.right(), r.bottom(), if (active) 0x55FF7A1A else if (hovered) 0x33FFFFFF else 0xE00C1016.toInt())
                if (active) g.fill(r.x, r.y, r.right(), r.y + 2, UiKit.ORANGE)
                g.drawCenteredString(font, shortLabels[i], r.x + r.w / 2, r.y + 5, if (active) UiKit.WHITE else UiKit.DIM)
            }
            return
        }
        // opaque navigation column: the labels must stay readable over the live scene
        val panelX = 8
        val panelW = 252
        g.fill(panelX, topBar, panelX + panelW, height, 0xEE090C11.toInt())
        g.fill(panelX + panelW, topBar, panelX + panelW + 1, height, 0x66FFFFFF)
        for (i in labels.indices) {
            val r = navRect(i)
            val hovered = r.contains(mouseX, mouseY)
            if (hovered) hoverNav = i
            val active = i == selectedTab
            if (active) {
                g.fill(r.x, r.y, r.right(), r.bottom(), 0x33FF7A1A)
            } else if (hovered) {
                g.fill(r.x, r.y, r.right(), r.bottom(), 0x22FFFFFF)
            }
            g.drawString(font, labels[i], r.x + 16, r.y + 9, if (active) UiKit.WHITE else 0xFFDDE3EC.toInt(), false)
            g.drawString(font, subs[i], r.x + 16, r.y + 26, if (active) 0xFFB9C2CD.toInt() else 0xFF8B94A0.toInt(), false)
        }
        val at = ((Util.getMillis() - tabAnimStart).coerceIn(0L, 160L) / 160f)
        val fromY = navRect(tabAnimFrom).y.toFloat()
        val toY = navRect(tabAnimTo).y.toFloat()
        val barY = (fromY + (toY - fromY) * at).toInt()
        g.fill(28, barY, 32, barY + 46, UiKit.ORANGE)
    }

    private fun drawMatchmaking(g: GuiGraphics, mouseX: Int, mouseY: Int, t: Long) {
        val x = contentX
        if (compact) {
            UiKit.bigText(g, font, "匹配", x, contentTop - 24, 1.3f, UiKit.WHITE)
            UiKit.smallLabel(g, font, "TDM · 3v3 x 5", x + 40, contentTop - 16, UiKit.DIM)
        } else {
            UiKit.bigText(g, font, "匹配", x, contentTop - 62, 1.5f, UiKit.WHITE)
            UiKit.smallLabel(g, font, "MATCHMAKING · 3v3 x 5 · TDM", x + 44, contentTop - 52, UiKit.DIM)
            UiKit.accentUnderline(g, x, contentTop - 18, 96)
        }

        val mr = modeRect
        g.fill(mr.x, mr.y, mr.right(), mr.bottom(), 0xEC0C1016.toInt())
        g.fill(mr.x, mr.y, mr.right(), mr.y + 3, 0x44FFFFFF)
        UiKit.smallLabel(g, font, "模式 MODE", mr.x + 12, mr.y + 8, UiKit.DIM)
        g.drawString(font, "团队死斗", mr.x + 12, mr.y + 24, UiKit.WHITE, false)
        if (!compact) UiKit.smallLabel(g, font, "TEAM DEATHMATCH · 5 队", mr.x + 12, mr.y + 46, UiKit.DIM)

        val rr = mapRect
        g.fill(rr.x, rr.y, rr.right(), rr.bottom(), 0xEC0C1016.toInt())
        g.fill(rr.x, rr.y, rr.right(), rr.y + 3, 0x44FFFFFF)
        UiKit.smallLabel(g, font, "地图池 MAP POOL", rr.x + 12, rr.y + 8, UiKit.DIM)
        val pool = MatchmakerClient.mapEntries()
        if (pool.isEmpty()) {
            UiKit.smallLabel(g, font, "连接匹配服务后加载…", rr.x + 12, rr.y + 24, UiKit.FAINT)
        } else {
            pool.take(if (compact) 2 else 3).forEachIndexed { i, e ->
                val line = "%02d  %s".format(i + 1, e.second)
                g.drawString(font, line, rr.x + 12, rr.y + 24 + i * 11, if (i == 0) UiKit.ORANGE else UiKit.WHITE, false)
            }
        }

        drawStartButton(g, mouseX, mouseY, t)

        // matchmaker status line under the primary button
        val phase = MatchmakerClient.phase
        val dot = when (phase) {
            MatchmakerClient.Phase.ASSIGNED -> 0xFFFFB020.toInt()
            MatchmakerClient.Phase.QUEUED -> 0xFF4CD964.toInt()
            else -> 0xFF5A626B.toInt()
        }
        val sy = startRect.bottom() + 10
        g.fill(startRect.x + 2, sy, startRect.x + 10, sy + 8, dot)
        val notice = com.hhfps.client.ClientState.lastNotice
        val msg = notice ?: MatchmakerClient.message.ifBlank { "服务器外匹配，成功后自动连接" }
        UiKit.smallLabel(g, font, msg, startRect.x + 18, sy, UiKit.DIM)

        // ---- party (组队) ----
        val py = sy + 14
        val inParty = MatchmakerClient.partyCode.isNotBlank()
        val bw = ((startRect.w - 8) / 2).coerceAtLeast(70)
        btnPartyA = Rect(startRect.x, py, bw, 18)
        btnPartyB = Rect(startRect.x + bw + 8, py, bw, 18)
        if (inParty) {
            UiKit.smallLabel(g, font, "队伍 ${MatchmakerClient.partyCode} · ${MatchmakerClient.partySize} 人", startRect.x, py + 4, UiKit.ORANGE)
            partyButton(g, btnPartyA, "复制邀请码", mouseX, mouseY)
            partyButton(g, btnPartyB, "离开队伍", mouseX, mouseY)
        } else {
            partyButton(g, btnPartyA, "创建队伍", mouseX, mouseY)
            partyButton(g, btnPartyB, "加入队伍(剪贴板)", mouseX, mouseY)
        }

        // ---- party invites (one click to accept) ----
        var y2 = py + 24
        val inviteList = MatchmakerClient.pendingInvites()
        inviteRects = emptyList()
        if (inviteList.isNotEmpty()) {
            val irec = mutableListOf<Pair<String, Rect>>()
            inviteList.take(2).forEach { (from, code) ->
                UiKit.smallLabel(g, font, "$from 邀请你加入队伍 $code", startRect.x, y2, UiKit.ORANGE)
                val acceptR = Rect(startRect.x + startRect.w - 96, y2 - 2, 44, 14)
                val declineR = Rect(startRect.x + startRect.w - 48, y2 - 2, 44, 14)
                partyButton(g, acceptR, "接受", mouseX, mouseY)
                partyButton(g, declineR, "拒绝", mouseX, mouseY)
                irec += "$from|accept" to acceptR
                irec += "$from|decline" to declineR
                y2 += 18
            }
            inviteRects = irec
        }

        // ---- online players (menu presence counts) ----
        val me = Minecraft.getInstance().user.name.lowercase()
        val players = MatchmakerClient.onlinePlayers().filter { it.first != me }
        val header = if (players.isEmpty()) "在线 ONLINE · 暂无其他玩家" else "在线 ONLINE · ${players.size} 人（点击邀请入队）"
        UiKit.smallLabel(g, font, header, startRect.x, y2 + 2, UiKit.DIM)
        onlineRects = emptyList()
        val orec = mutableListOf<Pair<String, Rect>>()
        players.take(5).forEachIndexed { i, (name, state) ->
            val r = Rect(startRect.x, y2 + 14 + i * 14, startRect.w.coerceAtMost(240), 13)
            val hovered = r.contains(mouseX, mouseY)
            if (hovered) g.fill(r.x, r.y - 1, r.right(), r.bottom(), 0x22FFFFFF)
            val stateText = when (state) {
                "in_game" -> "对局中"
                "queued" -> "排队中"
                "party" -> "组队中"
                "assigned" -> "匹配成功"
                else -> "主菜单"
            }
            g.drawString(font, name, r.x + 4, r.y + 1, 0xFFDDE2EA.toInt(), false)
            UiKit.smallLabel(g, font, stateText, r.right() - 44, r.y + 1, UiKit.FAINT)
            orec += name to r
        }
        onlineRects = orec
    }

    private fun partyButton(g: GuiGraphics, r: Rect, label: String, mouseX: Int, mouseY: Int) {
        val hovered = r.contains(mouseX, mouseY)
        g.fill(r.x, r.y, r.right(), r.bottom(), if (hovered) 0x33FFFFFF else 0x1AFFFFFF)
        g.fill(r.x, r.y, r.x + 2, r.bottom(), UiKit.ORANGE)
        g.drawCenteredString(font, label, r.x + r.w / 2, r.y + 4, 0xFFE8EAED.toInt())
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

    /** Compact summary tab; the real editing happens in the dedicated [LoadoutScreen]. */
    private fun drawLoadout(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val x = contentX
        val y = contentTop - 62
        UiKit.bigText(g, font, "配装", x, y, 1.5f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "LOADOUT · 点开配装台改枪", x + 52, y + 12, UiKit.DIM)
        UiKit.accentUnderline(g, x, y + 40, 96)

        val loadout = com.hhfps.client.loadout.LoadoutController.loadout
        var rowY = y + 54
        val right = (x + 470).coerceAtMost(width - 28)
        val rowW = (right - x).coerceAtLeast(200).coerceAtMost(430)
        com.hhfps.core.Loadout.ALL_SLOTS.forEach { slot ->
            g.fill(x, rowY, x + rowW, rowY + 30, 0xEC0C1016.toInt())
            g.fill(x, rowY, x + 3, rowY + 30, UiKit.ORANGE)
            g.drawString(font, com.hhfps.core.Loadout.slotDisplayName(slot), x + 10, rowY + 4, UiKit.DIM, false)
            val spec = loadout.gunOf(slot)
            val name = if (slot == com.hhfps.core.Loadout.SLOT_SPECIAL) {
                loadout.special.ifBlank { "未选择" }.substringAfter(':')
            } else {
                spec?.let { com.hhfps.client.loadout.GunPresetStore.shortGunName(it.gunId) } ?: "未选择"
            }
            val extra = spec?.attachments?.size?.takeIf { it > 0 }?.let { " · $it 配件" } ?: ""
            g.drawString(font, name + extra, x + 10, rowY + 16, if (spec == null && slot != com.hhfps.core.Loadout.SLOT_SPECIAL) 0xFF8C949E.toInt() else UiKit.WHITE, false)
            rowY += 34
        }
        btnOpenLoadout = Rect(x, rowY + 6, rowW.coerceAtMost(260), 26)
        val hovered = btnOpenLoadout.contains(mouseX, mouseY)
        g.fill(btnOpenLoadout.x, btnOpenLoadout.y, btnOpenLoadout.right(), btnOpenLoadout.bottom(),
            if (hovered) 0xFFFF8A2A.toInt() else UiKit.ORANGE)
        g.drawCenteredString(font, "打开配装台 · GUNSMITH", btnOpenLoadout.x + btnOpenLoadout.w / 2, btnOpenLoadout.y + 9, UiKit.TEXT_DARK)
        UiKit.smallLabel(g, font, "点枪即装备 · 改枪在 TACZ 改枪台里完成", x, btnOpenLoadout.bottom() + 8, UiKit.FAINT)
        if (com.hhfps.client.ClientState.loadoutMessage.isNotBlank()) {
            UiKit.smallLabel(g, font, com.hhfps.client.ClientState.loadoutMessage, x, btnOpenLoadout.bottom() + 22, UiKit.DIM)
        }
    }

    /** P4 ranking tab: points + rank text + K/D, straight from the server snapshot. */
    private fun drawRanks(g: GuiGraphics) {
        val x = contentX
        val y = contentTop - 62
        UiKit.bigText(g, font, "排行", x, y, 1.5f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "RANKS · 10 点 = 1 级 · 100 级 = 1 三角 · 1000 三角 = 1 六角星", x + 52, y + 12, UiKit.DIM)
        UiKit.accentUnderline(g, x, y + 40, 96)

        val right = (x + 500).coerceAtMost(width - 28)
        val rowW = (right - x).coerceAtLeast(220).coerceAtMost(460)
        val headerY = y + 52
        g.fill(x, headerY, x + rowW, headerY + 16, 0xEC0C1016.toInt())
        g.drawString(font, "#", x + 6, headerY + 4, UiKit.DIM, false)
        g.drawString(font, "玩家", x + 22, headerY + 4, UiKit.DIM, false)
        g.drawString(font, "点数", x + 150, headerY + 4, UiKit.DIM, false)
        g.drawString(font, "段位", x + 205, headerY + 4, UiKit.DIM, false)
        g.drawString(font, "K / D", x + rowW - 66, headerY + 4, UiKit.DIM, false)

        val rows = com.hhfps.client.ClientState.progressionRows()
        if (rows.isEmpty()) {
            UiKit.smallLabel(g, font, "还没有数据：打一场对局后这里会出现排行（离线时显示缓存）", x, headerY + 26, UiKit.FAINT)
        } else {
            rows.take(10).forEachIndexed { i, r ->
                val yy = headerY + 18 + i * 17
                if (i % 2 == 0) g.fill(x, yy, x + rowW, yy + 16, 0x330C1016)
                g.drawString(font, "${i + 1}", x + 6, yy + 4, if (i == 0) UiKit.ORANGE else UiKit.DIM, false)
                g.drawString(font, r[0], x + 22, yy + 4, if (i == 0) UiKit.ORANGE else 0xFFDDE2EA.toInt(), false)
                g.drawString(font, r[1], x + 150, yy + 4, UiKit.WHITE, false)
                g.drawString(font, r[2], x + 205, yy + 4, 0xFFFFD24C.toInt(), false)
                g.drawString(font, "${r[3]} / ${r[4]}", x + rowW - 66, yy + 4, UiKit.DIM, false)
            }
            UiKit.smallLabel(g, font, "对局 / 胜场：${rows.firstOrNull()?.let { "${it[5]} / ${it[6]}" } ?: "-"}", x, headerY + 18 + 10 * 17 + 6, UiKit.FAINT)
        }
    }

    private fun drawComingSoon(g: GuiGraphics) {
        val x = contentX
        UiKit.bigText(g, font, "即将推出", x, 130, 1.6f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "COMING SOON · 该页面将在后续版本开放", x, 190, UiKit.DIM)
    }

    private fun drawBottomBar(g: GuiGraphics) {
        val barH = if (compact) 24 else 28
        val y = height - barH
        g.fill(0, y, width, height, 0xD0080A0E.toInt())
        g.fill(0, y, width, y + 2, 0x33FFFFFF)
        val queueText = "队列 " + MatchmakerClient.queueSize + " 人"
        UiKit.pill(g, if (compact) 10 else 28, y + 4, queueText, font)
        val hint = if (compact) "服务器外匹配 · 成功后自动连接" else "服务器外匹配 · 成功后自动连接 · 对局中按 M"
        if (width > 360) g.drawString(font, hint, width / 2 - font.width(hint) / 2, y + 8, UiKit.FAINT, false)
        val url = "MATCHMAKER · " + MatchmakerClient.baseUrl()
        if (!compact && width >= 900) g.drawString(font, url, width - 28 - font.width(url), y + 8, UiKit.FAINT, false)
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
            run {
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
                            4 -> com.hhfps.client.HhfpsClient.quitGame()
                        }
                        return true
                    }
                }
            }
            if (selectedTab == 0) {
                if (startRect.contains(x, y)) { UiKit.click(); onStartMatch(); return true }
                if (btnPartyA.contains(x, y)) {
                    UiKit.click()
                    val name = Minecraft.getInstance().user.name
                    if (MatchmakerClient.partyCode.isNotBlank()) {
                        Minecraft.getInstance().keyboardHandler.setClipboard(MatchmakerClient.partyCode)
                    } else {
                        MatchmakerClient.createParty(name)
                    }
                    return true
                }
                inviteRects.firstOrNull { it.second.contains(x, y) }?.let { (key, _) ->
                    val from = key.substringBefore('|')
                    val action = key.substringAfter('|')
                    val me = Minecraft.getInstance().user.name
                    if (action == "accept") MatchmakerClient.acceptInvite(me, from) else MatchmakerClient.declineInvite(me, from)
                    return true
                }
                onlineRects.firstOrNull { it.second.contains(x, y) }?.let { (target, _) ->
                    UiKit.click()
                    val me = Minecraft.getInstance().user.name
                    if (MatchmakerClient.partyCode.isBlank()) {
                        MatchmakerClient.createParty(me)
                        MatchmakerClient.message = "已创建队伍，正在邀请 $target…"
                    }
                    MatchmakerClient.invite(me, target)
                    return true
                }
                if (btnRange.contains(x, y)) {
                    UiKit.click()
                    val mc0 = Minecraft.getInstance()
                    if (mc0.player != null && mc0.hasSingleplayerServer()) {
                        // range lives in the same local world: instant teleport, no server connect
                        mc0.player!!.connection.sendCommand("hhfps range")
                        mc0.setScreen(null)
                        return true
                    }
                    com.hhfps.client.ClientState.pendingRangeEntry = true
                    com.hhfps.client.lobby.LobbyWorld.suppress()
                    val addr = HhfpsClientConfig.serverAddress.get().ifBlank { "localhost" }
                    val data = net.minecraft.client.multiplayer.ServerData(
                        "HHFPS-Range", addr, net.minecraft.client.multiplayer.ServerData.Type.OTHER,
                    )
                    net.minecraft.client.gui.screens.ConnectScreen.startConnecting(
                        this, Minecraft.getInstance(),
                        net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(addr), data, false, null,
                    )
                    return true
                }
                if (btnPartyB.contains(x, y)) {
                    UiKit.click()
                    val name = Minecraft.getInstance().user.name
                    if (MatchmakerClient.partyCode.isNotBlank()) {
                        MatchmakerClient.leaveParty(name)
                    } else {
                        val clip = Minecraft.getInstance().keyboardHandler.getClipboard().trim().uppercase()
                        if (clip.length in 3..8) MatchmakerClient.joinParty(name, clip)
                        else MatchmakerClient.message = "剪贴板里没有有效的队伍邀请码"
                    }
                    return true
                }
            }
            if (selectedTab == 1 && btnOpenLoadout.contains(x, y)) {
                UiKit.click()
                Minecraft.getInstance().setScreen(LoadoutScreen(this))
                return true
            }
        }
        return false
    }

    private fun onStartMatch() {
        val name = Minecraft.getInstance().user.name
        when (MatchmakerClient.phase) {
            MatchmakerClient.Phase.QUEUED, MatchmakerClient.Phase.ASSIGNED -> {
                MatchmakerClient.leave(name)
                // cancelling is not a match attempt any more: the lobby world went away when the queue
                // started, so bring it straight back instead of leaving the player in the flat menu
                val mc = Minecraft.getInstance()
                if (mc.connection == null) {
                    com.hhfps.client.lobby.LobbyWorld.resume()
                    if (mc.screen !is HhfpsMainMenuScreen) mc.setScreen(HhfpsMainMenuScreen())
                } else if (com.hhfps.client.lobby.LobbyWorld.leftForQueue) {
                    // we are still on the matchmaking server: drop that connection and reopen the hall
                    com.hhfps.client.lobby.LobbyWorld.leftForQueue = false
                    com.hhfps.HhfpsMod.LOGGER.info("queue cancelled: leaving the matchmaking server, restoring the hall")
                    mc.disconnect()
                    com.hhfps.client.lobby.LobbyWorld.resume()
                    mc.setScreen(HhfpsMainMenuScreen())
                }
            }
            MatchmakerClient.Phase.IDLE -> {
                // probe the matchmaker first: tearing the hall down for a service that is not there
                // left the player in the flat 2D menu until the watchdog rebuilt the world
                MatchmakerClient.preflight { reachable ->
                    if (!reachable) {
                        com.hhfps.client.ClientState.lastNotice =
                            "匹配服务不可用（" + MatchmakerClient.baseUrl() + "），已留在大厅"
                        val mc0 = Minecraft.getInstance()
                        if (mc0.screen !is HhfpsMainMenuScreen) mc0.setScreen(HhfpsMainMenuScreen())
                        return@preflight
                    }
                    startMatchNow(name)
                }
            }
        }
    }

    /** Called once the matchmaker answered the preflight: only now may the local hall be torn down. */
    private fun startMatchNow(name: String) {
        // the connect that follows a match must not have to shut an integrated server down
        // (that is what looked like a black screen)
        com.hhfps.client.lobby.LobbyWorld.leaveForMatch {
            val mc = Minecraft.getInstance()
            // keep the dark progress screen: dropping back to the 2D menu for the moment
            // between the teardown and the connect flashes the menu background
            val progress = mc.screen as? com.hhfps.client.lobby.LocalTeardownScreen
            if (progress != null) {
                progress.matchmaking = true
                progress.phaseText = "正在进入匹配…"
                progress.subText = "向匹配服务排队"
            } else {
                runCatching { mc.setScreen(HhfpsMainMenuScreen()) }
            }
            com.hhfps.client.ClientState.lastNotice = null
            MatchmakerClient.join(name, "")
        }
    }

    override fun onClose() {
        // stay on the main menu (title screen replacement)
    }

    /** Keep the lobby world ticking underneath the menu (live 3D background). */
    override fun isPauseScreen(): Boolean = false
}
