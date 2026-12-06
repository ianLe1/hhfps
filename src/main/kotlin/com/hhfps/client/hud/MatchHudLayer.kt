package com.hhfps.client.hud

import com.hhfps.HhfpsConstants
import com.hhfps.client.ClientState
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.LayeredDraw
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent

/**
 * In-match HUD: team scoreboard + timer (top centre), kill feed (top right) and the local
 * player's own K/D line (bottom left). Everything rendered here comes from the authoritative
 * [com.hhfps.net.HhfpsPackets.MatchHudPayload] snapshots; the client never computes scores.
 */
object MatchHudLayer {
    private val TEAM_COLORS = intArrayOf(
        0xFF4C9EFF.toInt(),
        0xFFFF6B4C.toInt(),
        0xFF4CD964.toInt(),
        0xFFFFD24C.toInt(),
        0xFFB44CFF.toInt(),
    )

    private fun color(team: Int): Int = TEAM_COLORS[((team % TEAM_COLORS.size) + TEAM_COLORS.size) % TEAM_COLORS.size]

    fun register(event: RegisterGuiLayersEvent) {
        event.registerAboveAll(HhfpsConstants.id("match_hud"), LayeredDraw.Layer { g, _ -> render(g) })
    }

    /** Match-start banner: fades out over its last second. */
    private fun renderBanner(g: GuiGraphics, mc: Minecraft) {
        val banner = ClientState.matchBanner ?: return
        val now = System.currentTimeMillis()
        val left = banner.untilMillis - now
        if (left <= 0) {
            ClientState.matchBanner = null
            return
        }
        val alpha = (left.coerceAtMost(1000L) / 1000f * 255).toInt().coerceIn(0, 255)
        val font = mc.font
        val w = g.guiWidth()
        val y = g.guiHeight() / 3
        g.fill(0, y - 14, w, y + 36, (alpha * 0x8C / 255) shl 24)
        g.fill(0, y - 14, w, y - 12, (alpha shl 24) or 0xFF7A1A)
        val tw = font.width(banner.title)
        g.drawString(font, banner.title, (w - tw) / 2, y - 4, (alpha shl 24) or 0xFFFFFF, true)
        val sw = font.width(banner.subtitle)
        g.drawString(font, banner.subtitle, (w - sw) / 2, y + 14, (alpha shl 24) or 0x9AA3AE, true)
    }

    /**
     * Small square radar: only the markers the server decided we are allowed to see
     * (own FOV + LOS, teammate-shared, or recent gunshot noise). Rotated so "up" is our facing.
     */
    private fun renderRadar(g: GuiGraphics, mc: Minecraft) {
        val markers = ClientState.radarMarkers()
        if (markers.isEmpty()) return
        val player = mc.player ?: return
        val size = 74
        val cx = 14 + size / 2
        val cy = g.guiHeight() - 40 - size / 2 - 6
        val x0 = cx - size / 2
        val y0 = cy - size / 2
        g.fill(x0 - 1, y0 - 1, x0 + size + 1, y0 + size + 1, 0xC00A0D12.toInt())
        g.fill(x0, y0, x0 + size, y0 + 1, 0x55FFFFFF)
        g.fill(x0, cy, x0 + size, cy + 1, 0x22FFFFFF)
        g.fill(cx, y0, cx + 1, y0 + size, 0x22FFFFFF)

        val yaw = Math.toRadians(player.yRot.toDouble())
        val scale = (size / 2.0) / com.hhfps.core.RadarRules.MAX_REVEAL_DISTANCE
        for (m in markers) {
            val dx = m.x - player.x
            val dz = m.z - player.z
            // rotate world offsets into "forward = up" screen space
            val cos = kotlin.math.cos(yaw)
            val sin = kotlin.math.sin(yaw)
            val forward = dx * sin + dz * cos          // + = in front
            val rightward = dx * cos - dz * sin        // + = to the right
            val px = cx + (rightward * scale).toInt()
            val py = cy - (forward * scale).toInt()
            if (px < x0 + 1 || px > x0 + size - 2 || py < y0 + 1 || py > y0 + size - 2) continue
            val color = if (m.kind == "heard") 0xFFFFD24C.toInt() else 0xFFFF4C4C.toInt()
            g.fill(px - 1, py - 1, px + 2, py + 2, color)
        }
        g.drawString(mc.font, "RADAR", x0 + 3, y0 + 2, 0x889AA3AE.toInt(), false)
    }

    private fun render(g: GuiGraphics) {
        val mc = Minecraft.getInstance()
        if (mc.options.hideGui) return
        renderBanner(g, mc)
        val hud = ClientState.matchHud ?: return
        if (!hud.running) return
        val font = mc.font
        val w = g.guiWidth()

        // ---- scoreboard ----
        val teams = hud.scores.size
        val cellW = 62
        val timerW = 74
        val totalW = teams * cellW + timerW
        val x0 = (w - totalW) / 2
        val y0 = 6
        g.fill(x0 - 2, y0 - 2, x0 + totalW + 2, y0 + 34, 0xC00A0D12.toInt())
        g.fill(x0 - 2, y0 - 2, x0 + totalW + 2, y0, 0x55FFFFFF)
        for (i in 0 until teams) {
            val cx = x0 + i * cellW
            val mine = i == hud.myTeam
            if (mine) g.fill(cx, y0, cx + cellW - 4, y0 + 34, 0x33FF7A1A)
            g.fill(cx, y0, cx + cellW - 4, y0 + 2, color(i))
            g.drawCenteredString(font, "队 ${i + 1}", cx + (cellW - 4) / 2, y0 + 5, color(i))
            g.drawCenteredString(font, hud.scores[i].toString(), cx + (cellW - 4) / 2, y0 + 17, if (mine) 0xFFFFFFFF.toInt() else 0xFFE0E4EA.toInt())
        }
        // timer cell
        val tx = x0 + teams * cellW
        g.fill(tx, y0, tx + timerW, y0 + 34, 0xCC11151B.toInt())
        val secs = hud.timeLeftSeconds.coerceAtLeast(0)
        val timeText = "%d:%02d".format(secs / 60, secs % 60)
        g.drawCenteredString(font, timeText, tx + timerW / 2, y0 + 6, if (secs <= 60) 0xFFFF4C4C.toInt() else 0xFFFFFFFF.toInt())
        g.drawCenteredString(font, "目标 ${hud.scoreLimit}", tx + timerW / 2, y0 + 19, 0xFF9AA3AE.toInt())

        // ---- kill feed (top right, newest first) ----
        val now = System.currentTimeMillis()
        var fy = y0 + 42
        for (line in ClientState.killLines(now).asReversed()) {
            val age = (now - line.atMillis).coerceAtLeast(0L)
            val alpha = ((1f - (age / 6000f)) * 255).toInt().coerceIn(40, 255)
            val text = "${line.killer}  击杀  ${line.victim}"
            val tw = font.width(text)
            val fx = w - tw - 12
            g.fill(fx - 6, fy - 2, w - 4, fy + 10, (alpha / 4 shl 24))
            g.drawString(font, line.killer, fx, fy, (alpha shl 24) or 0xFF7A1A, false)
            g.drawString(font, "  击杀  ", fx + font.width(line.killer), fy, (alpha shl 24) or 0x9AA3AE, false)
            g.drawString(font, line.victim, fx + font.width("${line.killer}  击杀  "), fy, (alpha shl 24) or 0xFFFFFF, false)
            fy += 13
        }

        // ---- radar (server-authoritative visible enemies) ----
        renderRadar(g, mc)

        // ---- own stats (bottom left) ----
        val stats = "击杀 ${hud.myKills}   阵亡 ${hud.myDeaths}   在场 ${hud.alivePlayers} 人"
        g.drawString(font, stats, 8, g.guiHeight() - 40, 0xFFE0E4EA.toInt(), true)
    }
}
