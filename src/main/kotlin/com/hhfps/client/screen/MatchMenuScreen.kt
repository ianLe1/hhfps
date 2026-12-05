package com.hhfps.client.screen

import com.hhfps.client.MatchUi
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** Client matchmaking menu (P1b). Opened with M or `/hhfps menu`. */
class MatchMenuScreen : Screen(Component.literal("HHFPS 匹配")) {

    override fun init() {
        val maps = MatchUi.mapEntries()

        addRenderableWidget(
            Button.builder(Component.literal("地图：${MatchUi.mapLabel(maps)}")) {
                MatchUi.cycleMap(maps)
                Minecraft.getInstance().setScreen(MatchMenuScreen())
            }.bounds(width / 2 - 110, height / 2 - 30, 220, 20).build(),
        )

        addRenderableWidget(
            Button.builder(Component.literal("加入队列")) {
                MatchUi.sendQueueAction("join", MatchUi.selectedMap)
            }.bounds(width / 2 - 110, height / 2 - 4, 105, 20).build(),
        )

        addRenderableWidget(
            Button.builder(Component.literal("离开队列")) {
                MatchUi.sendQueueAction("leave", "")
            }.bounds(width / 2 + 5, height / 2 - 4, 105, 20).build(),
        )

        addRenderableWidget(
            Button.builder(Component.literal("关闭")) { onClose() }
                .bounds(width / 2 - 110, height / 2 + 22, 220, 20).build(),
        )
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick)
        guiGraphics.drawCenteredString(font, title, width / 2, height / 2 - 70, 0xFFFFFF)
        guiGraphics.drawCenteredString(font, MatchUi.statusLine(), width / 2, height / 2 - 56, 0xCCCCCC)
        super.render(guiGraphics, mouseX, mouseY, partialTick)
    }
}
