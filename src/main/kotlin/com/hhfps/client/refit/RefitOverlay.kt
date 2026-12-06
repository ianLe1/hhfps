package com.hhfps.client.refit

import com.hhfps.client.loadout.GunPresetStore
import com.hhfps.client.loadout.LoadoutController
import com.hhfps.core.GunCodec
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * HHFPS button strip drawn *inside* TaCZ's own gun refit screen.
 *
 * All gun modding happens in TaCZ's UI (better handling: real 3D preview, slot adapter buttons,
 * variant pages); we only add the HHFPS extras that TaCZ does not have:
 * 保存方案 / 载入方案 / 复制改枪码 / 粘贴改枪码 / 卸下全部.
 */
object RefitOverlay {
    private class R(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Int, my: Int) = mx in x until (x + w) && my in y until (y + h)
    }

    private val LABELS = listOf("保存方案", "载入方案", "复制改枪码", "粘贴改枪码", "卸下全部")
    private const val BTN_W = 88
    private const val BTN_H = 18
    private const val GAP = 4

    private var status: String = ""
    private var statusAt = 0L
    private var presetCursor = 0

    /** Floating dialog: save (name input) or load (list with rename/delete). */
    private enum class Mode { NONE, SAVE, LOAD }

    private var mode = Mode.NONE
    private var buffer = StringBuilder()
    private var renameTarget: String? = null
    private var listScroll = 0
    private val rowRects = mutableListOf<Pair<String, R>>()   // "action|name" -> rect
    private val dialogRects = mutableListOf<Pair<String, R>>()

    fun isDialogOpen(): Boolean = mode != Mode.NONE

    private fun openSave() {
        renaming = false
        renameTarget = null
        val gun = RefitSession.currentGunId() ?: return
        val prefix = GunPresetStore.shortGunName(gun)
        buffer = StringBuilder("$prefix 方案${GunPresetStore.gunCodeNames(gun).size + 1}")
        mode = Mode.SAVE
    }

    private fun openLoad() {
        listScroll = 0
        mode = Mode.LOAD
    }

    private var renaming = false

    private fun note(text: String) {
        status = text
        statusAt = System.currentTimeMillis()
    }

    private fun rects(screen: Screen): List<R> {
        val total = LABELS.size * BTN_W + (LABELS.size - 1) * GAP
        val x0 = (screen.width - total) / 2
        val y = screen.height - BTN_H - 8
        return LABELS.indices.map { R(x0 + it * (BTN_W + GAP), y, BTN_W, BTN_H) }
    }

    /** Draws the strip at the bottom of TaCZ's refit screen (its layout leaves that area empty). */
    fun render(screen: Screen, g: GuiGraphics, mouseX: Int, mouseY: Int) {
        if (!RefitSession.isActive()) return
        val font = Minecraft.getInstance().font
        val gunId = RefitSession.currentGunId() ?: return
        val attachments = RefitSession.currentAttachments()

        val rs = rects(screen)
        // header in the otherwise empty top-left corner: identifies the screen and the gun
        g.fill(8, 8, 8 + 12 + font.width("HHFPS 改枪台"), 8 + 12, 0xCCFF7A1A.toInt())
        g.drawString(font, "HHFPS 改枪台", 12, 10, 0xFF0A0D12.toInt(), false)
        g.drawString(
            font,
            "${GunPresetStore.shortGunName(gunId)} · ${attachments.size} 个配件 · 点上方槽位换件",
            12, 24, 0xCCFFFFFF.toInt(), false,
        )
        val inStack = runCatching { com.hhfps.common.loadout.TaczBridge.specOf(RefitSession.currentStack())?.attachments }
            .getOrNull().orEmpty()
        val header = if (inStack.size == attachments.size) {
            "${GunPresetStore.shortGunName(gunId)} · ${attachments.size} 个配件"
        } else {
            // visible mismatch: our map has N but the gun item itself only carries M
            "${GunPresetStore.shortGunName(gunId)} · ${attachments.size} 个配件（枪械 NBT ${inStack.size}，预览会不一致）"
        }
        val now = System.currentTimeMillis()
        val line = if (status.isNotBlank() && now - statusAt < 4000) status else header
        val color = if (status.isNotBlank() && now - statusAt < 4000) 0xFFFFB066.toInt() else 0x99FFFFFF.toInt()
        val bandTop = rs.first().y - 14
        g.fill(rs.first().x, bandTop, rs.last().x + BTN_W, rs.first().y + BTN_H + 4, 0xCC0A0D12.toInt())
        g.drawString(font, line, rs.first().x + 4, bandTop + 3, color, false)

        rs.forEachIndexed { i, r ->
            val hovered = r.contains(mouseX, mouseY)
            val base = when (i) {
                0 -> 0xFF2E7BE0.toInt()      // 保存方案
                1 -> 0xFF3A4048.toInt()
                2 -> 0xFF3A4048.toInt()
                3 -> 0xFF3A4048.toInt()
                else -> 0xFF5A3040.toInt()   // 卸下全部
            }
            g.fill(r.x, r.y, r.x + r.w, r.y + r.h, if (hovered) base or 0x33FFFFFF else base)
            g.fill(r.x, r.y, r.x + r.w, r.y + 1, 0x44FFFFFF)
            g.drawCenteredString(font, Component.literal(LABELS[i]), r.x + r.w / 2, r.y + 5, 0xFFE8EAED.toInt())
        }
        renderDialog(screen, g, mouseX, mouseY)
    }

    /** Draws the floating save/load dialog (called from [render] on top of the button strip). */
    private fun renderDialog(screen: Screen, g: GuiGraphics, mouseX: Int, mouseY: Int) {
        if (mode == Mode.NONE) return
        val font = Minecraft.getInstance().font
        dialogRects.clear()
        rowRects.clear()
        g.fill(0, 0, screen.width, screen.height, 0xB0000000.toInt())

        val w = 340.coerceAtMost(screen.width - 40)
        val h = if (mode == Mode.SAVE) 108 else 224
        val x = (screen.width - w) / 2
        val y = (screen.height - h) / 2
        g.fill(x, y, x + w, y + h, 0xF20C1016.toInt())
        g.fill(x, y, x + w, y + 2, 0xFFFF7A1A.toInt())
        g.drawString(font, if (mode == Mode.SAVE) (if (renaming) "重命名方案" else "保存改枪方案") else "方案列表", x + 12, y + 10, 0xFFFFFFFF.toInt(), false)
        g.drawString(font, "ESC 取消", x + w - 12 - font.width("ESC 取消"), y + 10, 0x889AA3AE.toInt(), false)

        if (mode == Mode.SAVE) {
            val field = R(x + 12, y + 30, w - 24, 18)
            g.fill(field.x, field.y, field.x + field.w, field.y + field.h, 0xFF1B2129.toInt())
            g.fill(field.x, field.y, field.x + field.w, field.y + 1, 0x44FFFFFF)
            val text = buffer.toString()
            g.drawString(font, text, field.x + 4, field.y + 5, 0xFFFFFFFF.toInt(), false)
            // blinking caret at the end of the text
            if ((System.currentTimeMillis() / 500) % 2 == 0L) {
                val cx = field.x + 4 + font.width(text)
                g.fill(cx, field.y + 3, cx + 1, field.y + field.h - 3, 0xFFFF7A1A.toInt())
            }
            val ok = R(x + w - 96, y + h - 28, 84, 18)
            val cancel = R(x + w - 186, y + h - 28, 84, 18)
            dialogRects += "confirm" to ok
            dialogRects += "cancel" to cancel
            drawBtn(g, font, ok, if (renaming) "重命名" else "保存", mouseX, mouseY, 0xFF2E7BE0.toInt())
            drawBtn(g, font, cancel, "取消", mouseX, mouseY, 0xFF3A4048.toInt())
            return
        }

        // LOAD: every saved scheme, per-gun ones first
        val gunId = RefitSession.currentGunId() ?: ""
        // strictly per weapon: only this gun's own schemes are listed
        val all = GunPresetStore.gunCodesOf(gunId).map { (name, code) -> Triple(name, code, gunId) }
        g.drawString(
            font, "${GunPresetStore.shortGunName(gunId)} 的方案（共 ${all.size} 个）",
            x + 12, y + 22, 0x88FFFFFF.toInt(), false,
        )
        if (all.isEmpty()) {
            g.drawString(font, "这把枪还没有方案，先点「保存方案」", x + 12, y + 44, 0x889AA3AE.toInt(), false)
        } else {
            val rowH = 26
            val visible = 6
            val top = y + 38
            val maxScroll = (all.size - visible).coerceAtLeast(0)
            listScroll = listScroll.coerceIn(0, maxScroll)
            all.drop(listScroll).take(visible).forEachIndexed { i, (name, code, gid) ->
                val ry = top + i * rowH
                val rowBg = if (gid == gunId) 0x33FF7A1A else 0x22000000
                g.fill(x + 8, ry, x + w - 8, ry + rowH - 2, rowBg)
                g.drawString(font, name.take(18), x + 12, ry + 3, 0xFFFFFFFF.toInt(), false)
                g.drawString(font, GunPresetStore.shortGunName(gid).take(14), x + 12, ry + 13, 0x889AA3AE.toInt(), false)
                val load = R(x + w - 168, ry + 4, 46, 16)
                val rename = R(x + w - 118, ry + 4, 46, 16)
                val del = R(x + w - 68, ry + 4, 46, 16)
                rowRects += "load|$name" to load
                rowRects += "rename|$name" to rename
                rowRects += "delete|$name" to del
                drawBtn(g, font, load, "载入", mouseX, mouseY, 0xFF2E7BE0.toInt())
                drawBtn(g, font, rename, "改名", mouseX, mouseY, 0xFF3A4048.toInt())
                drawBtn(g, font, del, "删除", mouseX, mouseY, 0xFF5A3040.toInt())
            }
            if (maxScroll > 0) {
                val hint = "$listScroll-${(listScroll + visible).coerceAtMost(all.size)} / ${all.size}"
                g.drawString(font, hint, x + 12, y + h - 40, 0x669AA3AE.toInt(), false)
            }
        }
        val up = R(x + 12, y + h - 28, 60, 18)
        val down = R(x + 78, y + h - 28, 60, 18)
        val close = R(x + w - 96, y + h - 28, 84, 18)
        dialogRects += "up" to up
        dialogRects += "down" to down
        dialogRects += "close" to close
        drawBtn(g, font, up, "▲ 上", mouseX, mouseY, 0xFF3A4048.toInt())
        drawBtn(g, font, down, "▼ 下", mouseX, mouseY, 0xFF3A4048.toInt())
        drawBtn(g, font, close, "关闭", mouseX, mouseY, 0xFF3A4048.toInt())
    }

    private fun drawBtn(g: GuiGraphics, font: net.minecraft.client.gui.Font, r: R, label: String, mx: Int, my: Int, color: Int) {
        val hovered = r.contains(mx, my)
        g.fill(r.x, r.y, r.x + r.w, r.y + r.h, if (hovered) color or 0x33FFFFFF else color)
        g.fill(r.x, r.y, r.x + r.w, r.y + 1, 0x44FFFFFF)
        g.drawCenteredString(font, Component.literal(label), r.x + r.w / 2, r.y + 5, 0xFFE8EAED.toInt())
    }

    /** Keyboard input for the dialog. Returns true when the key was consumed. */
    fun keyPressed(keyCode: Int): Boolean {
        if (mode == Mode.NONE) return false
        when (keyCode) {
            256 -> { closeDialog(); return true }        // ESC
            257, 335 -> { confirmDialog(); return true } // ENTER / KP_ENTER
            259 -> {                                     // BACKSPACE
                if (mode == Mode.SAVE && buffer.isNotEmpty()) buffer.deleteCharAt(buffer.length - 1)
                return true
            }
            else -> return mode == Mode.SAVE
        }
    }

    /** Text input for the name field. Returns true when the character was consumed. */
    fun charTyped(c: Char): Boolean {
        if (mode != Mode.SAVE) return false
        if (c.code < 32) return true
        if (buffer.length < 24) buffer.append(c)
        return true
    }

    private fun closeDialog() {
        mode = Mode.NONE
        renameTarget = null
        renaming = false
    }

    private fun confirmDialog() {
        val gunId = RefitSession.currentGunId() ?: return closeDialog()
        val name = buffer.toString().trim()
        when {
            renaming -> {
                val target = renameTarget
                val renamed = if (target != null) GunPresetStore.renameGunCode(gunId, target, name) else null
                if (renamed != null) note("已重命名为 $renamed") else note("重命名失败")
            }
            else -> {
                GunPresetStore.saveGunCode(gunId, name, GunCodec.encode(gunId, RefitSession.currentAttachments()))
                note("已保存方案：${name.ifBlank { "未命名" }}")
            }
        }
        closeDialog()
    }

    /** Handles a click on the strip. Returns true when the click was consumed. */
    fun click(screen: Screen, mouseX: Double, mouseY: Double): Boolean {
        if (!RefitSession.isActive()) return false
        val mx = mouseX.toInt()
        val my = mouseY.toInt()
        if (mode != Mode.NONE) {
            dialogRects.firstOrNull { it.second.contains(mx, my) }?.let { (action, _) ->
                when (action) {
                    "confirm" -> confirmDialog()
                    "cancel", "close" -> closeDialog()
                    "up" -> listScroll = (listScroll - 1).coerceAtLeast(0)
                    "down" -> listScroll += 1
                }
                return true
            }
            rowRects.firstOrNull { it.second.contains(mx, my) }?.let { (key, _) ->
                val action = key.substringBefore('|')
                val name = key.substringAfter('|')
                when (action) {
                    "load" -> GunPresetStore.gunCode(RefitSession.currentGunId() ?: "", name)?.let { applyCode(it, name) }
                    "rename" -> {
                        renameTarget = name
                        renaming = true
                        buffer = StringBuilder(name)
                        mode = Mode.SAVE
                    }
                    "delete" -> {
                        GunPresetStore.removeGunCode(RefitSession.currentGunId() ?: "", name)
                        note("已删除方案 $name")
                    }
                }
                return true
            }
            // click inside the dialog but not on a control: swallow it
            return true
        }
        val rs = rects(screen)
        val index = rs.indexOfFirst { it.contains(mx, my) }
        if (index < 0) return false
        val gunId = RefitSession.currentGunId() ?: return true
        val mc = Minecraft.getInstance()

        when (index) {
            0 -> openSave()
            1 -> openLoad()
            2 -> {   // 复制改枪码
                mc.keyboardHandler.setClipboard(GunCodec.encode(gunId, RefitSession.currentAttachments()))
                note("改枪码已复制到剪贴板")
            }
            3 -> {   // 粘贴改枪码
                val clip = mc.keyboardHandler.getClipboard().trim()
                if (clip.isEmpty()) note("剪贴板是空的")
                else applyCode(clip, "剪贴板")
            }
            else -> {   // 卸下全部
                RefitSession.applyAttachments(emptyMap())
                note("已卸下全部配件")
                refresh(screen)
            }
        }
        return true
    }

    private fun applyCode(code: String, label: String) {
        when (val decoded = GunCodec.decode(code)) {
            is GunCodec.Result -> {
                RefitSession.applyAttachments(decoded.attachments)
                note("已载入$label：${decoded.attachments.size} 个配件")
                refresh(Minecraft.getInstance().screen)
            }
            is GunCodec.Failure -> note("改枪码无效：${decoded.reason}")
        }
    }

    /** Public entry: refresh whatever refit screen is open (called after a captured click). */
    fun refreshScreen() = refresh(Minecraft.getInstance().screen)

    /** Reopen TaCZ's screen so the newly installed attachments show up immediately. */
    private fun refresh(@Suppress("UNUSED_PARAMETER") screen: Screen?) {
        VirtualRefit.reopen()
    }

    /** Called when the refit screen closes so the loadout ends up with what was built there. */
    fun flushToLoadout(slotKey: String, attachments: Map<String, String>) {
        if (slotKey.isBlank()) return
        // drop ids TaCZ does not know: the server would strip them anyway and the gun would look reset
        val safe = attachments.filter { (_, id) ->
            runCatching { com.hhfps.common.loadout.TaczBridge.isAttachment(id) }.getOrDefault(false)
        }
        // remember the configuration for this gun itself, so re-selecting it restores it
        com.hhfps.client.refit.RefitSession.currentGunId()?.let { GunPresetStore.saveAttachments(it, safe) }
        val before = LoadoutController.loadout.gunOf(slotKey)?.attachments ?: emptyMap()
        safe.forEach { (type, id) -> if (before[type] != id) LoadoutController.setAttachment(slotKey, type, id) }
        before.keys.filter { it !in safe.keys }.forEach { LoadoutController.setAttachment(slotKey, it, null) }
    }
}
