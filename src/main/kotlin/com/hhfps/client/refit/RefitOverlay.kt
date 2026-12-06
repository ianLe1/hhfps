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
        val header = "${GunPresetStore.shortGunName(gunId)} · ${attachments.size} 个配件"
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
    }

    /** Handles a click on the strip. Returns true when the click was consumed. */
    fun click(screen: Screen, mouseX: Double, mouseY: Double): Boolean {
        if (!RefitSession.isActive()) return false
        val mx = mouseX.toInt()
        val my = mouseY.toInt()
        val rs = rects(screen)
        val index = rs.indexOfFirst { it.contains(mx, my) }
        if (index < 0) return false
        val gunId = RefitSession.currentGunId() ?: return true
        val mc = Minecraft.getInstance()

        when (index) {
            0 -> {   // 保存方案
                val code = GunCodec.encode(gunId, RefitSession.currentAttachments())
                val prefix = GunPresetStore.shortGunName(gunId)
                val name = "$prefix·方案${GunPresetStore.gunCodeNames().count { it.startsWith(prefix) } + 1}"
                GunPresetStore.saveGunCode(name, code)
                note("已保存方案：$name")
            }
            1 -> {   // 载入方案
                val presets = savedPresetsFor(gunId)
                if (presets.isEmpty()) {
                    note("还没有这把枪的方案，先点保存方案")
                } else {
                    presetCursor = (presetCursor + 1).mod(presets.size)
                    val (name, code) = presets[presetCursor]
                    applyCode(code, name)
                }
            }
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

    private fun savedPresetsFor(gunId: String): List<Pair<String, String>> =
        GunPresetStore.gunCodeNames().mapNotNull { name ->
            val code = GunPresetStore.gunCode(name) ?: return@mapNotNull null
            val decoded = GunCodec.decode(code)
            if (decoded is GunCodec.Result && decoded.gunId == gunId) name to code else null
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
        val before = LoadoutController.loadout.gunOf(slotKey)?.attachments ?: emptyMap()
        attachments.forEach { (type, id) -> if (before[type] != id) LoadoutController.setAttachment(slotKey, type, id) }
        before.keys.filter { it !in attachments.keys }.forEach { LoadoutController.setAttachment(slotKey, it, null) }
    }
}
