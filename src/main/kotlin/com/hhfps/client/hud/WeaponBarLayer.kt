package com.hhfps.client.hud

import com.hhfps.HhfpsConstants
import com.hhfps.client.ClientState
import com.hhfps.core.Loadout
import com.hhfps.core.SpecialEquipment
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.LayeredDraw
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent

/**
 * FPS-style weapon bar replacing the vanilla hotbar: 主武器 / 副武器 / 战术装备 / 特殊装备 with the
 * equipped item's icon, its name and the selected marker. Only drawn while the player is in a match
 * or the practice range; the vanilla hotbar is cancelled by [hideVanillaHotbar].
 */
object WeaponBarLayer {
    private val SLOT_LABELS = listOf("主武器", "副武器", "战术装备", "特殊装备")

    fun register(event: RegisterGuiLayersEvent) {
        event.registerAboveAll(HhfpsConstants.id("weapon_bar"), LayeredDraw.Layer { g, _ -> render(g) })
    }

    /** Cancel the vanilla hotbar layer so only the HHFPS bar shows. */
    fun hideVanillaHotbar(event: net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Pre) {
        if (event.name.toString() != "minecraft:hotbar") return
        if (!active()) return
        event.isCanceled = true
    }

    private fun render(g: GuiGraphics) {
        val mc = Minecraft.getInstance()
        if (mc.options.hideGui) return
        val player = mc.player ?: return
        if (!active()) return

        val w = g.guiWidth()
        val h = g.guiHeight()
        val rowW = 138
        val rowH = 26
        val gap = 3
        val totalH = rowH * 4 + gap * 3
        val x = w - rowW - 8
        val y0 = h - totalH - 10

        g.fill(x - 5, y0 - 5, x + rowW + 5, y0 + totalH + 5, 0x55070A0E)

        // 外骨骼电量：条 + 百分比，挂在武器栏正下方（没装备时不占位）
        val battery = ClientState.specialBattery
        if (battery >= 0) {
            // 画在武器栏**上方**：y0 + totalH 已经是屏幕底部，放下面会被裁掉
            val bx = x - 5
            val by = y0 - 22
            val bw = rowW + 10
            val ratio = (battery.toFloat() / ClientState.specialBatteryCap).coerceIn(0f, 1f)
            g.fill(bx, by, bx + bw, by + 13, 0x88101419.toInt())
            g.fill(bx, by, bx + (bw * ratio).toInt(), by + 13,
                if (ClientState.specialBatteryActive) 0xFFFF7A1A.toInt() else 0xFF5A6470.toInt())
            g.drawString(mc.font, String.format("外骨骼 %d%%", (ratio * 100).toInt()), bx + 4, by + 3, 0xFFE8EAED.toInt(), false)
        }

        for (i in 0 until 4) {
            val y = y0 + i * (rowH + gap)
            val stack = player.inventory.getItem(i)
            val selected = i == player.inventory.selected
            val specialId = if (i == 3) specialEquipped(player) else null

            g.fill(x, y, x + rowW, y + rowH, if (selected) 0x66FF7A1A else 0x44101419)
            if (selected) {
                g.fill(x, y, x + 3, y + rowH, 0xFFFF7A1A.toInt())
                g.fill(x + rowW - 2, y, x + rowW, y + rowH, 0xFFFF7A1A.toInt())
            }

            // slot number badge
            g.drawString(mc.font, "${i + 1}", x + 6, y + 9, if (selected) 0xFFFFFFFF.toInt() else 0x889AA3AE.toInt(), false)

            when {
                !stack.isEmpty -> {
                    g.renderItem(stack, x + 16, y + 5)
                    g.drawString(mc.font, stack.hoverName.string.take(10), x + 38, y + 4, 0xFFFFFFFF.toInt(), true)
                    g.drawString(mc.font, SLOT_LABELS[i], x + 38, y + 15, 0x889AA3AE.toInt(), false)
                }
                i < 3 -> {
                    g.drawString(mc.font, "空", x + 38, y + 9, 0x669AA3AE, false)
                    g.drawString(mc.font, SLOT_LABELS[i], x + 38, y + 17, 0x559AA3AE, false)
                }
                else -> {
                    val label = specialId?.let { SpecialEquipment.displayNameOf(it) } ?: "未装备"
                    g.drawString(mc.font, label.take(8), x + 38, y + 4,
                        if (specialId != null) 0xFFFFD24C.toInt() else 0x669AA3AE, false)
                    g.drawString(mc.font, SLOT_LABELS[i], x + 38, y + 15, 0x889AA3AE.toInt(), false)
                }
            }
        }
    }

    /** Show the HHFPS bar (and hide the vanilla hotbar) inside a match or the practice range. */
    private fun active(): Boolean {
        if (ClientState.inMatch) return true
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return false
        val dim = level.dimension().location().toString()
        if (dim == "hhfps:range") return true
        // the lobby world also hosts the range: it sits at a fixed X offset from the menu deck
        if (mc.hasSingleplayerServer() && dim == com.hhfps.common.lobby.LobbyArena.DIMENSION) {
            val player = mc.player ?: return false
            return kotlin.math.abs(player.x - com.hhfps.common.range.RangeArena.LOBBY_ORIGIN_X) < 160
        }
        return false
    }

    private fun specialEquipped(player: net.minecraft.world.entity.player.Player): String? =
        player.persistentData.getString("hhfps_special_equip").orEmpty().ifBlank { null }

    private object UiKitColor {
        const val ORANGE = 0xFFFF7A1A.toInt()
    }
}
