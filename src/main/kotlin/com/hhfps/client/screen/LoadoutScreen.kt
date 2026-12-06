package com.hhfps.client.screen

import com.hhfps.client.ClientState
import com.hhfps.client.loadout.GunPresetStore
import com.hhfps.client.loadout.LoadoutController
import com.hhfps.core.AttachmentTypes
import com.hhfps.core.Loadout
import com.hhfps.core.LoadoutCodec
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.neoforged.neoforge.network.PacketDistributor

/**
 * Full-screen loadout designer ("配装台"): pick a slot on the left, click a gun in the middle to
 * equip it immediately, and set attachments on the right. Nothing here needs a "save" button -
 * every click applies at once (server pushes it, so a running match or the practice range updates).
 */
class LoadoutScreen(private val parent: Screen?) : Screen(Component.literal("HHFPS 配装台")) {

    private data class R(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Int, my: Int) = mx in x until (x + w) && my in y until (y + h)
        fun right() = x + w
        fun bottom() = y + h
    }

    private var slot: String = Loadout.SLOT_PRIMARY
    private var gunScroll = 0
    private var attPage = 0

    private val slotRects = mutableListOf<Pair<String, R>>()
    private val gunRects = mutableListOf<Pair<String, R>>()
    private var btnBack = R(0, 0, 0, 0)
    private var btnClear = R(0, 0, 0, 0)
    private var btnRefit = R(0, 0, 0, 0)
    private var btnEnterRange = R(0, 0, 0, 0)
    private var btnUp = R(0, 0, 0, 0)
    private var btnDown = R(0, 0, 0, 0)
    private var statusText = ""
    private var statusAt = 0L

    private fun msg(text: String) {
        statusText = text
        statusAt = System.currentTimeMillis()
    }

    private fun guns(): List<String> = ClientState.knownGunIds()

    private fun selectedGun(): String? = LoadoutController.loadout.gunOf(slot)?.gunId

    /** Attachment options for a gun: server snapshot -> disk cache -> computed locally (works offline). */
    private fun attachmentOptions(gunId: String): List<Pair<String, String>>? {
        ClientState.attachmentsFor(gunId)?.let { return it }
        com.hhfps.client.loadout.AttachmentCache.get(gunId)?.let { cached ->
            ClientState.onGunAttachments(gunId, cached.joinToString("\n") { (a, t) -> "$a|$t" })
            return cached
        }
        val live = runCatching { com.hhfps.common.loadout.TaczBridge.allowedAttachments(gunId) }.getOrDefault(emptyList())
        if (live.isNotEmpty()) {
            ClientState.onGunAttachments(gunId, live.joinToString("\n") { (a, t) -> "$a|$t" })
            com.hhfps.client.loadout.AttachmentCache.put(gunId, live)
            return live
        }
        val bundled = com.hhfps.common.loadout.BundledCatalog.attachments(gunId)
        if (bundled.isNotEmpty()) {
            ClientState.onGunAttachments(gunId, bundled.joinToString("\n") { (a, t) -> "$a|$t" })
            com.hhfps.client.loadout.AttachmentCache.put(gunId, bundled)
            return bundled
        }
        val local = runCatching { com.hhfps.common.loadout.TaczBridge.allowedAttachments(gunId) }.getOrDefault(emptyList())
        if (local.isNotEmpty()) {
            ClientState.onGunAttachments(gunId, local.joinToString("\n") { (a, t) -> "$a|$t" })
            com.hhfps.client.loadout.AttachmentCache.put(gunId, local)
            com.hhfps.HhfpsMod.LOGGER.info("attachments for {} resolved locally: {}", gunId, local.size)
            return local
        }
        val mc = Minecraft.getInstance()
        if (mc.connection != null) {
            PacketDistributor.sendToServer(com.hhfps.net.HhfpsPackets.GunAttachQueryPayload(gunId))
        }
        return null
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        UiKit.background(g, width, height)
        val font = font
        val t = net.minecraft.Util.getMillis()

        // top bar
        g.fill(0, 0, width, 32, 0xE00A0D12.toInt())
        g.fill(0, 32, width, 34, UiKit.ORANGE)
        UiKit.bigText(g, font, "配装台", 16, 8, 1.2f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "LOADOUT & GUNSMITH · 点枪即装备 · 点配件即生效", 84, 13, UiKit.DIM)
        btnBack = R(width - 96, 7, 80, 18)
        fillButton(g, font, btnBack, "返回 ESC", mouseX, mouseY, UiKit.ORANGE)

        val top = 44
        val bottomBar = height - 30
        val leftW = 150
        val attW = (width * 0.30f).toInt().coerceIn(190, 300)
        val midX = 16 + leftW + 12
        val midW = (width - attW - midX - 16).coerceAtLeast(180)
        val attX = width - attW - 12

        // ---- slots ----
        UiKit.smallLabel(g, font, "槽位 SLOTS", 16, top - 2, UiKit.DIM)
        slotRects.clear()
        Loadout.ALL_SLOTS.forEachIndexed { i, s ->
            val r = R(16, top + 10 + i * 52, leftW, 46)
            slotRects += s to r
            val active = s == slot
            g.fill(r.x, r.y, r.right(), r.bottom(), if (active) 0x33FF7A1A else 0xEC0C1016.toInt())
            g.fill(r.x, r.y, r.x + 3, r.bottom(), if (active) UiKit.ORANGE else 0xFF3A4048.toInt())
            g.drawString(font, Loadout.slotDisplayName(s), r.x + 10, r.y + 7, if (active) UiKit.WHITE else 0xFFB9C0CA.toInt(), false)
            val spec = LoadoutController.loadout.gunOf(s)
            val name = if (s == Loadout.SLOT_SPECIAL) {
                com.hhfps.core.SpecialEquipment.displayNameOf(LoadoutController.loadout.special)
            } else {
                spec?.let { sp ->
                    ClientState.catalogFor(s).firstOrNull { it.first == sp.gunId }?.second
                        ?: com.hhfps.core.GunSlots.greenGrapeName(sp.gunId).ifBlank { GunPresetStore.shortGunName(sp.gunId) }
                } ?: "未选择"
            }
            g.drawString(font, name, r.x + 10, r.y + 22, if (active) UiKit.ORANGE else 0xFF8C949E.toInt(), false)
            spec?.let { sp ->
                if (sp.attachments.isNotEmpty()) {
                    UiKit.smallLabel(g, font, "${sp.attachments.size} 个配件", r.x + 10, r.y + 33, UiKit.DIM)
                }
            }
        }

        // ---- gun list ----
        val listTop = top + 10
        val rows = 11
        val specialSlot = slot == Loadout.SLOT_SPECIAL
        val catalog = ClientState.catalogFor(slot)
        // server catalog is authoritative (it knows TaCZ types + names); offline falls back to the cache
        val entries: List<Pair<String, String>> = if (catalog.isNotEmpty()) {
            catalog.filter { !specialSlot || com.hhfps.core.SpecialEquipment.isValid(it.first) }
        } else if (specialSlot) {
            com.hhfps.core.SpecialEquipment.POOL.map { it.id to it.displayName }
        } else {
            // last resort: filter the raw gun list locally (never show every gun in every slot)
            guns()
                .filter {
                    com.hhfps.core.GunSlots.acceptsItem(
                        slot, it, com.hhfps.common.loadout.TaczBridge.gunType(it),
                    )
                }
                .map { it to GunPresetStore.shortGunName(it) }
        }
        val all: List<String> = entries.map { it.first }
        g.fill(midX, listTop - 8, midX + midW, listTop, 0x00000000)
        UiKit.smallLabel(
            g, font,
            if (specialSlot) "特殊装备 POOL · ${all.size} 件（第 1/2 批）"
            else "${com.hhfps.core.GunSlots.describe(slot)} · ${all.size} 把",
            midX, top - 2, UiKit.DIM,
        )
        gunRects.clear()
        val start = gunScroll.coerceIn(0, (all.size - rows).coerceAtLeast(0))
        val visible = all.drop(start).take(rows)
        if (visible.isEmpty() && !specialSlot) {
            UiKit.smallLabel(g, font, "这个槽位没有可用枪械（检查 TACZ 枪包）", midX, listTop + 8, UiKit.FAINT)
        }
        visible.forEachIndexed { i, gunId ->
            val r = R(midX, listTop + i * 20, midW - 18, 19)
            gunRects += gunId to r
            val equippedHere = selectedGun() == gunId
            val equippedElsewhere = !specialSlot && Loadout.GUN_SLOTS.any { it != slot && LoadoutController.loadout.gunOf(it)?.gunId == gunId }
            val hovered = r.contains(mouseX, mouseY)
            g.fill(r.x, r.y, r.right(), r.bottom(), if (equippedHere) 0x44FF7A1A else if (hovered) 0x22FFFFFF else 0xE00C1016.toInt())
            if (equippedHere) g.fill(r.x, r.y, r.x + 3, r.bottom(), UiKit.ORANGE)
            val display = entries.getOrNull(start + i)?.second ?: gunId
            if (specialSlot) {
                val item = com.hhfps.core.SpecialEquipment.byId(gunId)
                g.drawString(font, item?.displayName ?: display, r.x + 10, r.y + 2,
                    if (equippedHere) UiKit.WHITE else 0xFFDDE2EA.toInt(), false)
                UiKit.smallLabel(g, font, item?.description ?: "", r.x + 10, r.y + 11, UiKit.FAINT)
                UiKit.smallLabel(g, font, "第 ${item?.batch ?: "-"} 批", r.right() - 44, r.y + 6, UiKit.DIM)
            } else {
                g.drawString(font, display, r.x + 10, r.y + 5,
                    if (equippedHere) UiKit.WHITE else 0xFFDDE2EA.toInt(), false)
            }
            if (equippedElsewhere) UiKit.smallLabel(g, font, "已装在其它槽", r.right() - 74, r.y + 6, UiKit.FAINT)
        }
        btnUp = R(midX + midW - 14, listTop + 4, 15, 40)
        btnDown = R(midX + midW - 14, listTop + 52, 15, 40)
        fillButton(g, font, btnUp, "▲", mouseX, mouseY, 0xFF3A4048.toInt(), small = true)
        fillButton(g, font, btnDown, "▼", mouseX, mouseY, 0xFF3A4048.toInt(), small = true)
        UiKit.smallLabel(g, font, "${start + 1}-${start + visible.size} / ${all.size}", midX, bottomBar - 16, UiKit.FAINT)

        // ---- gunsmith (attachments) ----
        val gunId = selectedGun()
        g.fill(attX, top - 8, attX + attW, bottomBar - 34, 0xEC0C1016.toInt())
        g.fill(attX, top - 8, attX + attW, top - 6, UiKit.ORANGE)
        UiKit.smallLabel(
            g, font,
            if (slot == Loadout.SLOT_SPECIAL) "特殊装备 SPECIAL" else "改装 GUNSMITH",
            attX + 10, top + 2, UiKit.ORANGE,
        )

        if (slot == Loadout.SLOT_SPECIAL) {
            val item = com.hhfps.core.SpecialEquipment.byId(LoadoutController.loadout.special)
            if (item == null) {
                UiKit.smallLabel(g, font, "在中间列表里选一件特殊装备", attX + 10, top + 24, UiKit.FAINT)
            } else {
                g.drawString(font, item.displayName, attX + 10, top + 24, UiKit.WHITE, false)
                UiKit.smallLabel(g, font, "批次：第 ${item.batch} 批", attX + 10, top + 40, UiKit.DIM)
                wrapText(g, font, item.description, attX + 10, top + 56, attW - 20, 0xFFC8CED8.toInt())
                UiKit.smallLabel(g, font, "id: ${item.id}", attX + 10, top + 104, UiKit.FAINT)
            }
        } else if (gunId == null) {
            UiKit.smallLabel(g, font, "先在左侧选槽位，中间点一把枪", attX + 10, top + 24, UiKit.FAINT)
        } else {
            g.drawString(font, GunPresetStore.shortGunName(gunId), attX + 10, top + 18, UiKit.WHITE, false)
            val spec = LoadoutController.loadout.gunOf(slot)
            var y = top + 34
            // read-only attachment summary: all editing happens in TaCZ's own refit screen
            AttachmentTypes.NAMES.forEach { type ->
                val label = when (type) {
                    "scope" -> "瞄准镜"
                    "muzzle" -> "枪口"
                    "stock" -> "枪托"
                    "grip" -> "握把"
                    "laser" -> "激光"
                    "extended_mag" -> "扩容弹匣"
                    else -> type
                }
                val cur = spec?.attachments?.get(type)
                UiKit.smallLabel(g, font, label, attX + 10, y, UiKit.DIM)
                g.drawString(
                    font,
                    cur?.let { GunPresetStore.shortGunName(it) } ?: "—",
                    attX + 66, y,
                    if (cur == null) 0xFF7C848E.toInt() else UiKit.ORANGE,
                    false,
                )
                y += 13
            }
            y += 6
            val inMatch = ClientState.inMatch
            btnRefit = R(attX + 10, y, (attW - 20).coerceAtLeast(120), 24)
            fillButton(
                g, font, btnRefit,
                if (inMatch) "对局中禁止改枪" else "打开 TACZ 改枪台",
                mouseX, mouseY,
                if (inMatch) 0xFF5A3040.toInt() else UiKit.ORANGE,
            )
            y += 32
            UiKit.smallLabel(g, font, "改枪台里可保存方案 / 载入方案 / 复制粘贴改枪码", attX + 10, y, UiKit.FAINT)
            UiKit.smallLabel(g, font, "改完直接退出，配件会立刻应用到配装", attX + 10, y + 12, UiKit.FAINT)
        }

        // ---- bottom bar ----
        g.fill(0, bottomBar - 4, width, height, 0xE00A0D12.toInt())
        btnClear = R(16, bottomBar + 2, 110, 20)
        fillButton(g, font, btnClear, "清空当前槽", mouseX, mouseY, 0xFF5A3040.toInt())
        btnEnterRange = R(134, bottomBar + 2, 130, 20)
        fillButton(g, font, btnEnterRange, "进靶场试枪", mouseX, mouseY, 0xFF2E7BE0.toInt())
        val hint = "改枪：点右侧「打开 TACZ 改枪台」 · 配件保存后自动同步"
        val now = System.currentTimeMillis()
        if (statusText.isNotBlank() && now - statusAt < 2500) {
            g.drawString(font, statusText, width - 16 - font.width(statusText), bottomBar + 8, UiKit.ORANGE, false)
        } else {
            g.drawString(font, hint, width - 16 - font.width(hint), bottomBar + 8, UiKit.FAINT, false)
        }
        super.render(g, mouseX, mouseY, partialTick)
    }

    /** Naive CJK-aware word wrap for the special-equipment description. */
    private fun wrapText(g: GuiGraphics, font: net.minecraft.client.gui.Font, text: String, x: Int, y: Int, width: Int, color: Int) {
        var line = StringBuilder()
        var yy = y
        for (ch in text) {
            if (font.width(line.toString() + ch) > width) {
                g.drawString(font, line.toString(), x, yy, color, false)
                line = StringBuilder()
                yy += 10
            }
            line.append(ch)
        }
        if (line.isNotEmpty()) g.drawString(font, line.toString(), x, yy, color, false)
    }

    private fun fillButton(
        g: GuiGraphics,
        font: net.minecraft.client.gui.Font,
        r: R,
        label: String,
        mx: Int,
        my: Int,
        color: Int,
        small: Boolean = false,
    ) {
        val hovered = r.contains(mx, my)
        g.fill(r.x, r.y, r.right(), r.bottom(), if (hovered) color or 0x33FFFFFF else color)
        g.fill(r.x, r.y, r.right(), r.y + 1, 0x44FFFFFF)
        g.drawCenteredString(font, label, r.x + r.w / 2, r.y + (r.h - 8) / 2, 0xFFE8EAED.toInt())
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) = Unit

    // ---- interaction ----

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val mx = mouseX.toInt()
        val my = mouseY.toInt()
        if (button == 0) {
            if (btnBack.contains(mx, my)) {
                back()
                return true
            }
            if (btnRefit.contains(mx, my)) {
                if (ClientState.inMatch) {
                    msg("对局中禁止改枪／换配装")
                    return true
                }
                val spec = LoadoutController.loadout.gunOf(slot)
                if (spec == null) {
                    msg("这个槽位还没有枪")
                    return true
                }
                // always refit the slot's own gun through a virtual session: works in the menu and
                // in-world, and never depends on what the player happens to hold
                val opened = com.hhfps.client.refit.VirtualRefit.open(slot, spec.gunId, spec.attachments)
                if (!opened) {
                    msg(
                        if (!com.hhfps.client.input.TaczRefitBridge.available) "未安装 TaCZ，无法打开改枪台"
                        else "枪械数据缺失：${spec.gunId}（换一把枪或重新载入枪械列表）",
                    )
                }
                return true
            }
            if (btnEnterRange.contains(mx, my)) {
                val mc0 = Minecraft.getInstance()
                if (mc0.player != null && mc0.hasSingleplayerServer()) {
                    // the range lives in the same local world as the menu: plain teleport, no connect
                    mc0.player!!.connection.sendCommand("hhfps range")
                    mc0.setScreen(null)
                    return true
                }
                com.hhfps.client.ClientState.pendingRangeEntry = true
                com.hhfps.client.lobby.LobbyWorld.suppress()
                val addr = com.hhfps.config.HhfpsClientConfig.serverAddress.get().ifBlank { "localhost" }
                val data = net.minecraft.client.multiplayer.ServerData(
                    "HHFPS-Range", addr, net.minecraft.client.multiplayer.ServerData.Type.OTHER,
                )
                val parsed = net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(addr)
                net.minecraft.client.gui.screens.ConnectScreen.startConnecting(this, Minecraft.getInstance(), parsed, data, false, null)
                msg("正在连接本地服务器并进入靶场…")
                return true
            }
            if (btnClear.contains(mx, my)) {
                LoadoutController.clearSlot(slot)
                msg("已清空 ${Loadout.slotDisplayName(slot)}")
                return true
            }
            if (btnUp.contains(mx, my)) {
                gunScroll = (gunScroll - 1).coerceAtLeast(0)
                return true
            }
            if (btnDown.contains(mx, my)) {
                gunScroll += 1
                return true
            }
            slotRects.firstOrNull { it.second.contains(mx, my) }?.let {
                slot = it.first
                UiKit.click()
                return true
            }
            gunRects.firstOrNull { it.second.contains(mx, my) }?.let { (gunId, _) ->
                UiKit.click()
                if (slot == Loadout.SLOT_SPECIAL) {
                    LoadoutController.setSpecial(gunId)
                    msg("特殊装备：${com.hhfps.core.SpecialEquipment.displayNameOf(gunId)}")
                } else {
                    LoadoutController.equip(slot, gunId)
                    msg("已装备 ${GunPresetStore.shortGunName(gunId)}（立即生效）")
                }
                return true
            }
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY < 0) {
            gunScroll += 1
        } else if (scrollY > 0) {
            gunScroll = (gunScroll - 1).coerceAtLeast(0)
        }
        return true
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (keyCode == 256) {   // ESC
            back()
            return true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun onClose() {
        back()
    }

    /** Keep the lobby world ticking underneath the menu (live 3D background). */
    override fun isPauseScreen(): Boolean = false

    /** Return to the screen we came from, logging what we actually land on (blank-screen debugging). */
    private fun back() {
        val mc = Minecraft.getInstance()
        // always build a fresh menu: reusing the old instance could land on a removed/blank screen
        val target = HhfpsMainMenuScreen()
        com.hhfps.HhfpsMod.LOGGER.info(
            "loadout screen: back -> {} (parent={})",
            target.javaClass.simpleName, parent?.javaClass?.simpleName,
        )
        mc.setScreen(target)
        com.hhfps.HhfpsMod.LOGGER.info("loadout screen: after setScreen -> {}", Minecraft.getInstance().screen?.javaClass?.simpleName)
    }
}
