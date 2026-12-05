package com.hhfps.client.screen

import com.hhfps.client.ClientState
import com.hhfps.client.loadout.GunPresetStore
import com.hhfps.core.GunSpec
import com.hhfps.core.Loadout
import com.hhfps.core.LoadoutCodec
import com.hhfps.net.HhfpsPackets
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.neoforged.neoforge.network.PacketDistributor

/**
 * "配装 LOADOUT" tab: 4 slots, the TaCZ gun list (paged), preset save/apply and gun-code
 * import/export through the clipboard. Everything it mutates locally is a [Loadout]; the
 * authoritative copy lives on the server and is pushed back as a `HHL1.` code.
 */
class LoadoutPanel {

    private data class R(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Int, my: Int) = mx in x until (x + w) && my in y until (y + h)
        fun right() = x + w
        fun bottom() = y + h
    }

    var selectedSlot: String = Loadout.SLOT_PRIMARY
        private set
    var gunPage: Int = 0
        private set

    private var slotRects: List<Pair<String, R>> = emptyList()
    private var gunRects: List<Pair<String, R>> = emptyList()
    private var presetRects: List<Pair<String, R>> = emptyList()
    private var btnApply: R = R(0, 0, 0, 0)
    private var btnSave: R = R(0, 0, 0, 0)
    private var btnCopy: R = R(0, 0, 0, 0)
    private var btnPaste: R = R(0, 0, 0, 0)
    private var btnClear: R = R(0, 0, 0, 0)
    private var btnPrev: R = R(0, 0, 0, 0)
    private var btnNext: R = R(0, 0, 0, 0)

    private var local: Loadout = parseLocal()
    private var lastSyncedCode: String = ""
    private var status: String = ""
    private var statusAt: Long = 0

    private fun parseLocal(): Loadout {
        val code = ClientState.loadoutCode
        if (code.isBlank()) return Loadout()
        return when (val r = LoadoutCodec.decode(code)) {
            is LoadoutCodec.DecodeResult.Ok -> r.loadout
            is LoadoutCodec.DecodeResult.Err -> Loadout()
        }
    }

    /** Re-read the server snapshot whenever it changed (login / after a save round trip). */
    private fun refreshFromServer() {
        val code = ClientState.loadoutCode
        if (code != lastSyncedCode) {
            lastSyncedCode = code
            local = parseLocal()
        }
        if (ClientState.loadoutMessage.isNotBlank() && ClientState.loadoutSyncedAt > statusAt) {
            status = ClientState.loadoutMessage
            statusAt = ClientState.loadoutSyncedAt
        }
    }

    private fun guns(): List<String> = ClientState.knownGunIds()

    private fun pageSize(): Int = 6

    private fun sendToServer() {
        val code = runCatching { LoadoutCodec.encode(local) }.getOrElse { e ->
            status = "配装不合法：${e.message}"
            statusAt = System.currentTimeMillis()
            return
        }
        PacketDistributor.sendToServer(HhfpsPackets.SetLoadoutPayload(code))
        status = "已提交配装…"
        statusAt = System.currentTimeMillis()
    }

    fun render(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, mouseX: Int, mouseY: Int) {
        refreshFromServer()
        val font = Minecraft.getInstance().font

        UiKit.bigText(g, font, "配装", x, y, 1.5f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "LOADOUT · 4 槽位 · 改枪码可分享", x + 52, y + 8, UiKit.DIM)

        if (!com.hhfps.common.loadout.TaczBridge.available) {
            UiKit.smallLabel(g, font, "未检测到 TACZ：可选枪列表为空，配装仍会保存", x, y + 26, 0xFFFFB020.toInt())
        }

        // ---- slots ----
        val slotH = 34
        val slotTop = y + 34
        slotRects = emptyList()
        val rects = mutableListOf<Pair<String, R>>()
        Loadout.ALL_SLOTS.forEachIndexed { i, slot ->
            val r = R(x, slotTop + i * (slotH + 4), (w * 0.46f).toInt().coerceAtLeast(150), slotH)
            rects += slot to r
            val active = slot == selectedSlot
            g.fill(r.x, r.y, r.right(), r.bottom(), if (active) 0x33FF7A1A else 0x8C0C1016.toInt())
            g.fill(r.x, r.y, r.x + 3, r.bottom(), if (active) UiKit.ORANGE else 0xFF3A4048.toInt())
            UiKit.smallLabel(g, font, Loadout.slotDisplayName(slot), r.x + 10, r.y + 4, UiKit.DIM)
            val label = when (slot) {
                Loadout.SLOT_SPECIAL -> local.special.ifBlank { "未选择" }.substringAfter(':')
                else -> local.gunOf(slot)?.let {
                    GunPresetStore.shortGunName(it.gunId) + if (it.attachments.isEmpty()) "" else " · ${it.attachments.size} 配件"
                } ?: "未选择"
            }
            g.drawString(font, label, r.x + 10, r.y + 17, if (slot == selectedSlot) UiKit.WHITE else 0xFFC8CED8.toInt(), false)
        }
        slotRects = rects

        // ---- gun list (paged) ----
        val listX = x + (w * 0.46f).toInt() + 10
        val listW = (x + w - listX).coerceAtLeast(120)
        val listTop = slotTop
        g.fill(listX, listTop, listX + listW, listTop + slotH, 0x8C0C1016.toInt())
        UiKit.smallLabel(g, font, "枪械 GUNS（点击装备到选中槽）", listX + 8, listTop + 6, UiKit.DIM)
        val all = guns()
        val size = pageSize()
        val maxPage = ((all.size - 1).coerceAtLeast(0)) / size
        if (gunPage > maxPage) gunPage = maxPage
        val pageGuns = all.drop(gunPage * size).take(size)
        gunRects = emptyList()
        val grects = mutableListOf<Pair<String, R>>()
        if (pageGuns.isEmpty()) {
            UiKit.smallLabel(g, font, "（无可用枪械）", listX + 8, listTop + slotH + 8, UiKit.FAINT)
        } else {
            pageGuns.forEachIndexed { i, gunId ->
                val r = R(listX, listTop + slotH + 4 + i * 18, listW, 16)
                val equipped = Loadout.GUN_SLOTS.any { local.gunOf(it)?.gunId == gunId }
                val hovered = r.contains(mouseX, mouseY)
                if (hovered) g.fill(r.x, r.y, r.right(), r.bottom(), 0x26FFFFFF)
                if (equipped) g.fill(r.x, r.y, r.x + 2, r.bottom(), UiKit.ORANGE)
                g.drawString(font, GunPresetStore.shortGunName(gunId), r.x + 8, r.y + 4,
                    if (equipped) UiKit.ORANGE else 0xFFDDE2EA.toInt(), false)
                grects += gunId to r
            }
            gunRects = grects
        }
        // pager
        val pageY = listTop + slotH + 4 + size * 18 + 2
        btnPrev = R(listX, pageY, 46, 16)
        btnNext = R(listX + 52, pageY, 46, 16)
        smallButton(g, font, btnPrev, "◀", mouseX, mouseY)
        smallButton(g, font, btnNext, "▶", mouseX, mouseY)
        UiKit.smallLabel(g, font, "${gunPage + 1}/${maxPage + 1}", listX + 104, pageY + 4, UiKit.DIM)

        // ---- presets ----
        val presetTop = slotTop + 4 * (slotH + 4) + 4
        UiKit.smallLabel(g, font, "预设 PRESETS", x, presetTop, UiKit.DIM)
        val names = GunPresetStore.names()
        presetRects = emptyList()
        val prects = mutableListOf<Pair<String, R>>()
        names.take(3).forEachIndexed { i, name ->
            val r = R(x + i * 96, presetTop + 12, 92, 16)
            val active = GunPresetStore.active == name
            g.fill(r.x, r.y, r.right(), r.bottom(), if (active) 0x33FF7A1A else 0x1AFFFFFF)
            g.fill(r.x, r.y, r.x + 2, r.bottom(), if (active) UiKit.ORANGE else 0xFF5A626B.toInt())
            g.drawCenteredString(font, name, r.x + r.w / 2, r.y + 4, 0xFFE8EAED.toInt())
            prects += name to r
        }
        presetRects = prects
        if (names.isEmpty()) UiKit.smallLabel(g, font, "（还没有预设，装备好枪后点“保存预设”）", x, presetTop + 13, UiKit.FAINT)

        // ---- action buttons ----
        val by = presetTop + 34
        val bw = ((w - 4 * 6) / 5).coerceAtLeast(64)
        btnSave = R(x, by, bw, 20)
        btnApply = R(x + bw + 6, by, bw, 20)
        btnCopy = R(x + 2 * (bw + 6), by, bw, 20)
        btnPaste = R(x + 3 * (bw + 6), by, bw, 20)
        btnClear = R(x + 4 * (bw + 6), by, bw, 20)
        actionButton(g, font, btnSave, "保存预设", UiKit.ORANGE, mouseX, mouseY)
        actionButton(g, font, btnApply, "发送服务器", 0xFF2E7BE0.toInt(), mouseX, mouseY)
        actionButton(g, font, btnCopy, "复制改枪码", 0xFF3A4048.toInt(), mouseX, mouseY)
        actionButton(g, font, btnPaste, "粘贴导入", 0xFF3A4048.toInt(), mouseX, mouseY)
        actionButton(g, font, btnClear, "清空", 0xFF5A3040.toInt(), mouseX, mouseY)

        val statusText = status.ifBlank { "改枪码：${if (ClientState.loadoutCode.isBlank()) "（空）" else ClientState.loadoutCode.take(28) + "…"}" }
        UiKit.smallLabel(g, font, statusText, x, by + 26, if (status.isBlank()) UiKit.DIM else UiKit.WHITE)
    }

    private fun smallButton(g: GuiGraphics, font: net.minecraft.client.gui.Font, r: R, label: String, mx: Int, my: Int) {
        val hovered = r.contains(mx, my)
        g.fill(r.x, r.y, r.right(), r.bottom(), if (hovered) 0x33FFFFFF else 0x1AFFFFFF)
        g.drawCenteredString(font, label, r.x + r.w / 2, r.y + 4, 0xFFE8EAED.toInt())
    }

    private fun actionButton(g: GuiGraphics, font: net.minecraft.client.gui.Font, r: R, label: String, color: Int, mx: Int, my: Int) {
        val hovered = r.contains(mx, my)
        g.fill(r.x, r.y, r.right(), r.bottom(), if (hovered) brighten(color) else color)
        g.fill(r.x, r.y, r.right(), r.y + 1, 0x55FFFFFF)
        g.drawCenteredString(font, label, r.x + r.w / 2, r.y + 6, 0xFF101010.toInt())
    }

    private fun brighten(c: Int): Int {
        val a = c ushr 24 and 0xFF
        val r = ((c shr 16 and 0xFF) + 24).coerceAtMost(255)
        val g = ((c shr 8 and 0xFF) + 24).coerceAtMost(255)
        val b = ((c and 0xFF) + 24).coerceAtMost(255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun flash(text: String) {
        status = text
        statusAt = System.currentTimeMillis()
    }

    /** Returns true when the click was consumed. */
    fun mouseClicked(mx: Int, my: Int, button: Int): Boolean {
        if (button != 0) return false
        slotRects.firstOrNull { it.second.contains(mx, my) }?.let {
            selectedSlot = it.first
            UiKit.click()
            return true
        }
        gunRects.firstOrNull { it.second.contains(mx, my) }?.let { (gunId, _) ->
            UiKit.click()
            if (selectedSlot == Loadout.SLOT_SPECIAL) {
                local = local.copy(special = gunId)
            } else {
                val prev = local.gunOf(selectedSlot)
                // keep attachments when re-picking the same gun, otherwise start clean
                local = local.withGun(selectedSlot, GunSpec(gunId, if (prev?.gunId == gunId) prev.attachments else emptyMap()))
            }
            flash("已装备 ${GunPresetStore.shortGunName(gunId)}（记得点“发送服务器”）")
            return true
        }
        presetRects.firstOrNull { it.second.contains(mx, my) }?.let { (name, _) ->
            UiKit.click()
            val code = GunPresetStore.code(name)
            if (code != null) {
                when (val r = LoadoutCodec.decode(code)) {
                    is LoadoutCodec.DecodeResult.Ok -> {
                        local = r.loadout
                        GunPresetStore.setActive(name)
                        flash("已载入预设 $name")
                    }
                    is LoadoutCodec.DecodeResult.Err -> flash("预设损坏：${r.reason}")
                }
            }
            return true
        }
        if (btnPrev.contains(mx, my)) { gunPage = (gunPage - 1).coerceAtLeast(0); return true }
        if (btnNext.contains(mx, my)) { gunPage++; return true }
        if (btnSave.contains(mx, my)) {
            val name = local.gunOf(Loadout.SLOT_PRIMARY)?.let { GunPresetStore.shortGunName(it.gunId) }
                ?: "预设${GunPresetStore.names().size + 1}"
            val code = runCatching { LoadoutCodec.encode(local) }.getOrElse { flash("保存失败：${it.message}"); return true }
            GunPresetStore.save(name, code)
            flash("已保存预设 $name")
            return true
        }
        if (btnApply.contains(mx, my)) { sendToServer(); return true }
        if (btnCopy.contains(mx, my)) {
            val code = runCatching { LoadoutCodec.encode(local) }.getOrElse { flash("编码失败：${it.message}"); return true }
            Minecraft.getInstance().keyboardHandler.setClipboard(code)
            flash("改枪码已复制到剪贴板")
            return true
        }
        if (btnPaste.contains(mx, my)) {
            val clip = Minecraft.getInstance().keyboardHandler.getClipboard().trim()
            when (val r = LoadoutCodec.decode(clip)) {
                is LoadoutCodec.DecodeResult.Ok -> {
                    local = r.loadout
                    flash("已导入改枪码（点“发送服务器”生效）")
                }
                is LoadoutCodec.DecodeResult.Err -> flash("剪贴板不是有效改枪码：${r.reason}")
            }
            return true
        }
        if (btnClear.contains(mx, my)) {
            local = Loadout()
            flash("已清空（点“发送服务器”生效）")
            return true
        }
        return false
    }
}
