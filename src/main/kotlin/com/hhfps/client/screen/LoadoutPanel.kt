package com.hhfps.client.screen

import com.hhfps.client.ClientState
import com.hhfps.client.loadout.GunPresetStore
import com.hhfps.core.AttachmentTypes
import com.hhfps.core.GunSpec
import com.hhfps.core.Loadout
import com.hhfps.core.LoadoutCodec
import com.hhfps.net.HhfpsPackets
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.neoforged.neoforge.network.PacketDistributor

/**
 * "配装 LOADOUT" tab: 4 slots, the TaCZ gun list (paged), a gun-mod screen (one row per attachment
 * type), preset save/apply and gun-code import/export through the clipboard.
 *
 * Everything edited here is a local [Loadout]; the authoritative copy lives on the server and is
 * pushed back as an `HHL1.` code. Pre-connection edits are cached to disk and synced on login.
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
    private var gunModRects: List<Pair<String, R>> = emptyList()
    private var gunRects: List<Pair<String, R>> = emptyList()
    private var presetRects: List<Pair<String, R>> = emptyList()
    private var attachRowRects: List<Pair<String, R>> = emptyList()   // "type|+/-"
    private var btnBackToList: R = R(0, 0, 0, 0)
    private var btnPrev: R = R(0, 0, 0, 0)
    private var btnNext: R = R(0, 0, 0, 0)
    private var btnApply: R = R(0, 0, 0, 0)
    private var btnSave: R = R(0, 0, 0, 0)
    private var btnCopy: R = R(0, 0, 0, 0)
    private var btnPaste: R = R(0, 0, 0, 0)
    private var btnClear: R = R(0, 0, 0, 0)

    private var local: Loadout = parseLocal()
    private var lastSyncedCode: String = ""
    private var status: String = ""
    private var statusAt: Long = 0

    /** gunId whose attachment editor is open (null = gun list). */
    private var editingGun: String? = null
    private val requestedAttachments = HashSet<String>()

    private fun parseLocal(): Loadout {
        val code = ClientState.loadoutCode
        if (code.isBlank()) return Loadout()
        return when (val r = LoadoutCodec.decode(code)) {
            is LoadoutCodec.DecodeResult.Ok -> r.loadout
            is LoadoutCodec.DecodeResult.Err -> Loadout()
        }
    }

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

    private fun pageSize(): Int = 6

    private fun flash(text: String) {
        status = text
        statusAt = System.currentTimeMillis()
    }

    private fun sendToServer() {
        val code = runCatching { LoadoutCodec.encode(local) }.getOrElse { e ->
            flash("配装不合法：${e.message}")
            return
        }
        val mc = Minecraft.getInstance()
        if (mc.connection == null) {
            com.hhfps.client.loadout.PendingLoadout.save(code)
            flash("已保存到本地，连接服务器后自动同步")
            return
        }
        PacketDistributor.sendToServer(HhfpsPackets.SetLoadoutPayload(code))
        flash("已提交配装…")
    }

    /** The gun spec currently being modified in the gun-mod screen. */
    private fun editingSpec(gunId: String): GunSpec? =
        local.gunOf(selectedSlot)?.takeIf { it.gunId == gunId }
            ?: Loadout.GUN_SLOTS.mapNotNull { local.gunOf(it) }.firstOrNull { it.gunId == gunId }

    // ---- render ----

    fun render(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, mouseX: Int, mouseY: Int) {
        refreshFromServer()
        val font = Minecraft.getInstance().font

        UiKit.bigText(g, font, "配装", x, y, 1.5f, UiKit.WHITE)
        UiKit.smallLabel(g, font, "LOADOUT · 4 槽位 · 点“改枪”配配件", x + 52, y + 8, UiKit.DIM)

        if (!com.hhfps.common.loadout.TaczBridge.available && ClientState.knownGunIds().isEmpty()) {
            UiKit.smallLabel(g, font, "未检测到 TACZ：枪列表为空（配装仍可保存）", x, y + 26, 0xFFFFB020.toInt())
        }

        // ---- slots ----
        val slotH = 34
        val slotTop = y + 34
        val slotW = (w * 0.46f).toInt().coerceAtLeast(150)
        val rects = mutableListOf<Pair<String, R>>()
        val modRects = mutableListOf<Pair<String, R>>()
        Loadout.ALL_SLOTS.forEachIndexed { i, slot ->
            val r = R(x, slotTop + i * (slotH + 4), slotW, slotH)
            rects += slot to r
            val active = slot == selectedSlot
            g.fill(r.x, r.y, r.right(), r.bottom(), if (active) 0x33FF7A1A else 0x8C0C1016.toInt())
            g.fill(r.x, r.y, r.x + 3, r.bottom(), if (active) UiKit.ORANGE else 0xFF3A4048.toInt())
            UiKit.smallLabel(g, font, Loadout.slotDisplayName(slot), r.x + 10, r.y + 4, UiKit.DIM)
            val spec = local.gunOf(slot)
            val label = when (slot) {
                Loadout.SLOT_SPECIAL -> local.special.ifBlank { "未选择" }.substringAfter(':')
                else -> spec?.let {
                    GunPresetStore.shortGunName(it.gunId) + if (it.attachments.isEmpty()) "" else " · ${it.attachments.size} 配件"
                } ?: "未选择"
            }
            g.drawString(font, label, r.x + 10, r.y + 17, if (active) UiKit.WHITE else 0xFFC8CED8.toInt(), false)
            if (spec != null) {
                val modR = R(r.right() - 50, r.y + 7, 44, 19)
                modRects += spec.gunId to modR
                smallFillButton(g, font, modR, "改枪", mouseX, mouseY, accent = editingGun == spec.gunId)
            }
        }
        slotRects = rects
        gunModRects = modRects

        // ---- right panel ----
        val listX = x + slotW + 10
        val listW = (x + w - listX).coerceAtLeast(120)
        val listTop = slotTop
        val editing = editingGun
        if (editing != null) {
            drawAttachmentEditor(g, font, editing, listX, listTop, listW, mouseX, mouseY)
        } else {
            drawGunList(g, font, listX, listTop, listW, mouseX, mouseY)
        }

        // ---- presets ----
        val presetTop = slotTop + 4 * (slotH + 4) + 4
        UiKit.smallLabel(g, font, "预设 PRESETS", x, presetTop, UiKit.DIM)
        val names = GunPresetStore.names()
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
        if (names.isEmpty()) UiKit.smallLabel(g, font, "（还没有预设，装好枪后点“保存预设”）", x, presetTop + 13, UiKit.FAINT)

        // ---- action buttons ----
        val by = presetTop + 34
        val bw = ((w - 4 * 6) / 5).coerceAtLeast(64)
        btnSave = R(x, by, bw, 20)
        btnApply = R(x + bw + 6, by, bw, 20)
        btnCopy = R(x + 2 * (bw + 6), by, bw, 20)
        btnPaste = R(x + 3 * (bw + 6), by, bw, 20)
        btnClear = R(x + 4 * (bw + 6), by, bw, 20)
        actionButton(g, font, btnSave, "保存预设", UiKit.ORANGE, mouseX, mouseY)
        actionButton(
            g, font, btnApply,
            if (Minecraft.getInstance().connection == null) "保存(本地)" else "发送服务器",
            0xFF2E7BE0.toInt(), mouseX, mouseY,
        )
        actionButton(g, font, btnCopy, "复制改枪码", 0xFF3A4048.toInt(), mouseX, mouseY)
        actionButton(g, font, btnPaste, "粘贴导入", 0xFF3A4048.toInt(), mouseX, mouseY)
        actionButton(g, font, btnClear, "清空", 0xFF5A3040.toInt(), mouseX, mouseY)

        val statusText = status.ifBlank {
            "改枪码：${if (ClientState.loadoutCode.isBlank()) "（空）" else ClientState.loadoutCode.take(26) + "…"}"
        }
        UiKit.smallLabel(g, font, statusText, x, by + 26, if (status.isBlank()) UiKit.DIM else UiKit.WHITE)
    }

    private fun drawGunList(g: GuiGraphics, font: net.minecraft.client.gui.Font, listX: Int, listTop: Int, listW: Int, mouseX: Int, mouseY: Int) {
        val slotH = 34
        g.fill(listX, listTop, listX + listW, listTop + slotH, 0x8C0C1016.toInt())
        UiKit.smallLabel(g, font, "枪械 GUNS（点击装备到选中槽）", listX + 8, listTop + 6, UiKit.DIM)
        val all = ClientState.knownGunIds()
        val size = pageSize()
        val maxPage = ((all.size - 1).coerceAtLeast(0)) / size
        if (gunPage > maxPage) gunPage = maxPage
        val pageGuns = all.drop(gunPage * size).take(size)
        val grects = mutableListOf<Pair<String, R>>()
        if (pageGuns.isEmpty()) {
            UiKit.smallLabel(g, font, "（无可用枪械，连接服务器或检查 TACZ）", listX + 8, listTop + slotH + 8, UiKit.FAINT)
        } else {
            pageGuns.forEachIndexed { i, gunId ->
                val r = R(listX, listTop + slotH + 4 + i * 18, listW, 16)
                val equipped = Loadout.GUN_SLOTS.any { local.gunOf(it)?.gunId == gunId }
                if (r.contains(mouseX, mouseY)) g.fill(r.x, r.y, r.right(), r.bottom(), 0x26FFFFFF)
                if (equipped) g.fill(r.x, r.y, r.x + 2, r.bottom(), UiKit.ORANGE)
                g.drawString(
                    font, GunPresetStore.shortGunName(gunId), r.x + 8, r.y + 4,
                    if (equipped) UiKit.ORANGE else 0xFFDDE2EA.toInt(), false,
                )
                grects += gunId to r
            }
        }
        gunRects = grects
        val pageY = listTop + slotH + 4 + size * 18 + 2
        btnPrev = R(listX, pageY, 46, 16)
        btnNext = R(listX + 52, pageY, 46, 16)
        smallFillButton(g, font, btnPrev, "◀", mouseX, mouseY)
        smallFillButton(g, font, btnNext, "▶", mouseX, mouseY)
        UiKit.smallLabel(g, font, "${gunPage + 1}/${maxPage + 1}", listX + 104, pageY + 4, UiKit.DIM)
    }

    /** Gun-mod screen: one row per attachment type, cycled with - / + (cycling to "无" removes it). */
    private fun drawAttachmentEditor(
        g: GuiGraphics,
        font: net.minecraft.client.gui.Font,
        gunId: String,
        listX: Int,
        listTop: Int,
        listW: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val slotH = 34
        g.fill(listX, listTop, listX + listW, listTop + slotH, 0x8C0C1016.toInt())
        UiKit.smallLabel(g, font, "改枪 · ${GunPresetStore.shortGunName(gunId)}", listX + 8, listTop + 6, UiKit.ORANGE)
        btnBackToList = R(listX + listW - 54, listTop + 4, 50, 16)
        smallFillButton(g, font, btnBackToList, "返回", mouseX, mouseY)

        val allowed = ClientState.attachmentsFor(gunId)
        if (allowed == null) {
            if (requestedAttachments.add(gunId) && Minecraft.getInstance().connection != null) {
                PacketDistributor.sendToServer(HhfpsPackets.GunAttachQueryPayload(gunId))
            }
            UiKit.smallLabel(g, font, "配件表载入中…（需连接服务器一次）", listX + 8, listTop + slotH + 8, UiKit.FAINT)
            attachRowRects = emptyList()
            return
        }

        val spec = editingSpec(gunId)
        val current = spec?.attachments ?: emptyMap()
        val rows = mutableListOf<Pair<String, R>>()
        AttachmentTypes.NAMES.forEachIndexed { i, type ->
            val y = listTop + slotH + 6 + i * 19
            val typeName = when (type) {
                "scope" -> "瞄准镜"
                "muzzle" -> "枪口"
                "stock" -> "枪托"
                "grip" -> "握把"
                "laser" -> "激光"
                "extended_mag" -> "扩容弹匣"
                else -> type
            }
            g.fill(listX, y, listX + listW, y + 17, 0x1AFFFFFF)
            g.drawString(font, typeName, listX + 6, y + 5, 0xFFDDE2EA.toInt(), false)
            val options = allowed.filter { it.second == type }.map { it.first }
            val cur = current[type]
            val curLabel = cur?.let { GunPresetStore.shortGunName(it) } ?: "无"
            g.drawString(font, curLabel.take(20), listX + 58, y + 5, if (cur == null) 0xFF7A828C.toInt() else UiKit.ORANGE, false)
            if (options.isNotEmpty()) {
                val subR = R(listX + listW - 46, y + 1, 20, 15)
                val addR = R(listX + listW - 24, y + 1, 20, 15)
                rows += "$type|-" to subR
                rows += "$type|+" to addR
                smallFillButton(g, font, subR, "-", mouseX, mouseY)
                smallFillButton(g, font, addR, "+", mouseX, mouseY)
            }
        }
        attachRowRects = rows
        if (allowed.isEmpty()) {
            UiKit.smallLabel(g, font, "这把枪没有可选配件", listX + 8, listTop + slotH + 6 + 6 * 19, UiKit.FAINT)
        }
        val hintY = listTop + slotH + 6 + 6 * 19 + 4
        UiKit.smallLabel(g, font, "+ 下一个 / - 上一个 / 循环到“无”即卸下", listX + 6, hintY, UiKit.FAINT)
    }

    // ---- widgets ----

    private fun smallFillButton(
        g: GuiGraphics,
        font: net.minecraft.client.gui.Font,
        r: R,
        label: String,
        mx: Int,
        my: Int,
        accent: Boolean = false,
    ) {
        val hovered = r.contains(mx, my)
        val bg = when {
            accent -> 0x44FF7A1A
            hovered -> 0x33FFFFFF
            else -> 0x1AFFFFFF
        }
        g.fill(r.x, r.y, r.right(), r.bottom(), bg)
        if (accent) g.fill(r.x, r.y, r.x + 2, r.bottom(), UiKit.ORANGE)
        g.drawCenteredString(font, label, r.x + r.w / 2, r.y + (r.h - 8) / 2, 0xFFE8EAED.toInt())
    }

    private fun actionButton(
        g: GuiGraphics,
        font: net.minecraft.client.gui.Font,
        r: R,
        label: String,
        color: Int,
        mx: Int,
        my: Int,
    ) {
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

    // ---- interaction ----

    /** Returns true when the click was consumed. */
    fun mouseClicked(mx: Int, my: Int, button: Int): Boolean {
        if (button != 0) return false
        // the 改枪 button sits inside a slot card, so it must be tested first
        gunModRects.firstOrNull { it.second.contains(mx, my) }?.let { (gunId, _) ->
            UiKit.click()
            editingGun = if (editingGun == gunId) null else gunId
            selectedSlot = Loadout.GUN_SLOTS.firstOrNull { local.gunOf(it)?.gunId == gunId } ?: selectedSlot
            if (ClientState.attachmentsFor(gunId) == null && Minecraft.getInstance().connection != null) {
                PacketDistributor.sendToServer(HhfpsPackets.GunAttachQueryPayload(gunId))
            }
            flash("改枪：用 - / + 选择配件")
            return true
        }
        slotRects.firstOrNull { it.second.contains(mx, my) }?.let {
            selectedSlot = it.first
            UiKit.click()
            return true
        }
        if (btnBackToList.contains(mx, my)) {
            editingGun = null
            return true
        }
        attachRowRects.firstOrNull { it.second.contains(mx, my) }?.let { (key, _) ->
            val type = key.substringBefore('|')
            val forward = key.substringAfter('|') == "+"
            val gunId = editingGun ?: return true
            val spec = editingSpec(gunId) ?: return true
            val options = (ClientState.attachmentsFor(gunId) ?: emptyList())
                .filter { it.second == type }
                .map { it.first }
            val cur = spec.attachments[type]
            val next: String? = if (forward) {
                when {
                    options.isEmpty() -> cur
                    cur == null -> options.first()
                    else -> {
                        val idx = options.indexOf(cur)
                        if (idx < 0 || idx == options.size - 1) null else options[idx + 1]
                    }
                }
            } else {
                when {
                    options.isEmpty() -> cur
                    cur == null -> options.lastOrNull()
                    else -> {
                        val idx = options.indexOf(cur)
                        if (idx <= 0) null else options[idx - 1]
                    }
                }
            }
            val slotOfGun = Loadout.GUN_SLOTS.firstOrNull { local.gunOf(it)?.gunId == gunId } ?: selectedSlot
            local = local.withGun(slotOfGun, spec.withAttachment(type, next))
            flash(if (next == null) "已卸下配件" else "已装 ${GunPresetStore.shortGunName(next)}")
            return true
        }
        gunRects.firstOrNull { it.second.contains(mx, my) }?.let { (gunId, _) ->
            UiKit.click()
            if (selectedSlot == Loadout.SLOT_SPECIAL) {
                local = local.copy(special = gunId)
                flash("已选择特殊装备 ${gunId.substringAfter(':')}")
            } else {
                val prev = local.gunOf(selectedSlot)
                local = local.withGun(
                    selectedSlot,
                    GunSpec(gunId, if (prev?.gunId == gunId) prev.attachments else emptyMap()),
                )
                editingGun = gunId
                if (ClientState.attachmentsFor(gunId) == null && Minecraft.getInstance().connection != null) {
                    PacketDistributor.sendToServer(HhfpsPackets.GunAttachQueryPayload(gunId))
                }
                flash("已装备 ${GunPresetStore.shortGunName(gunId)}，右侧可改枪")
            }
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
        if (btnPrev.contains(mx, my)) {
            gunPage = (gunPage - 1).coerceAtLeast(0)
            return true
        }
        if (btnNext.contains(mx, my)) {
            gunPage++
            return true
        }
        if (btnSave.contains(mx, my)) {
            val name = local.gunOf(Loadout.SLOT_PRIMARY)?.let { GunPresetStore.shortGunName(it.gunId) }
                ?: "预设${GunPresetStore.names().size + 1}"
            val code = runCatching { LoadoutCodec.encode(local) }.getOrElse {
                flash("保存失败：${it.message}")
                return true
            }
            GunPresetStore.save(name, code)
            flash("已保存预设 $name")
            return true
        }
        if (btnApply.contains(mx, my)) {
            sendToServer()
            return true
        }
        if (btnCopy.contains(mx, my)) {
            val code = runCatching { LoadoutCodec.encode(local) }.getOrElse {
                flash("编码失败：${it.message}")
                return true
            }
            Minecraft.getInstance().keyboardHandler.setClipboard(code)
            flash("改枪码已复制到剪贴板")
            return true
        }
        if (btnPaste.contains(mx, my)) {
            val clip = Minecraft.getInstance().keyboardHandler.getClipboard().trim()
            when (val r = LoadoutCodec.decode(clip)) {
                is LoadoutCodec.DecodeResult.Ok -> {
                    local = r.loadout
                    flash("已导入改枪码")
                }
                is LoadoutCodec.DecodeResult.Err -> flash("剪贴板不是有效改枪码：${r.reason}")
            }
            return true
        }
        if (btnClear.contains(mx, my)) {
            local = Loadout()
            editingGun = null
            flash("已清空")
            return true
        }
        return false
    }
}
