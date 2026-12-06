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
        val slotW = 74
        val gap = 4
        val totalW = slotW * 4 + gap * 3
        val x0 = (w - totalW) / 2
        val y0 = h - 46

        g.fill(x0 - 6, y0 - 4, x0 + totalW + 6, y0 + 34, 0x66070A0E)
        g.fill(x0 - 6, y0 - 4, x0 + totalW + 6, y0 - 3, 0x33FFFFFF)

        for (i in 0 until 4) {
            val x = x0 + i * (slotW + gap)
            val stack = if (i < 3) player.inventory.getItem(i) else ItemStack.EMPTY
            val selected = i == player.inventory.selected
            val specialId = if (i == 3) specialEquipped(player) else null

            g.fill(x, y0, x + slotW, y0 + 30, if (selected) 0x55FF7A1A else 0x33080B10)
            if (selected) {
                g.fill(x, y0, x + slotW, y0 + 2, UiKitColor.ORANGE)
                g.fill(x, y0 + 28, x + slotW, y0 + 30, UiKitColor.ORANGE)
            }
            // slot index badge
            g.drawString(mc.font, "${i + 1}", x + 3, y0 + 3, if (selected) 0xFFFFFFFF.toInt() else 0x889AA3AE.toInt(), false)

            when {
                i < 3 && !stack.isEmpty -> {
                    g.renderItem(stack, x + 4, y0 + 12)
                    val name = stack.hoverName.string
                    g.drawString(mc.font, name.take(9), x + 22, y0 + 15, if (selected) 0xFFFFFFFF.toInt() else 0xFFDDE2EA.toInt(), false)
                }
                i < 3 -> {
                    g.drawString(mc.font, "空", x + 22, y0 + 15, 0x669AA3AE, false)
                }
                else -> {
                    val label = specialId?.let { SpecialEquipment.displayNameOf(it) } ?: "未装备"
                    g.drawString(mc.font, label.take(6), x + 6, y0 + 13, if (specialId != null) 0xFFFFD24C.toInt() else 0x669AA3AE, false)
                }
            }
            // caption under the icon row
            g.drawString(mc.font, SLOT_LABELS[i], x + 3, y0 + 22, 0x669AA3AE.toInt(), false)
        }
    }

    /** Show the HHFPS bar (and hide the vanilla hotbar) inside a match or the practice range. */
    private fun active(): Boolean {
        if (ClientState.inMatch) return true
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return false
        return level.dimension().location().toString() == "hhfps:range"
    }

    private fun specialEquipped(player: net.minecraft.world.entity.player.Player): String? =
        player.persistentData.getString("hhfps_special_equip").orEmpty().ifBlank { null }

    private object UiKitColor {
        const val ORANGE = 0xFFFF7A1A.toInt()
    }
}
