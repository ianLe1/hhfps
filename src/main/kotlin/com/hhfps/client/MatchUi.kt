package com.hhfps.client

import com.hhfps.client.screen.MatchMenuScreen
import com.hhfps.net.HhfpsPackets
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.network.PacketDistributor
import org.slf4j.LoggerFactory

/**
 * Client-side match UI state: last queue snapshot from the server, selected map for the
 * match menu, and helpers used by [com.hhfps.client.screen.MatchMenuScreen].
 */
object MatchUi {
    private val LOGGER = LoggerFactory.getLogger("hhfps/client")

    @Volatile
    var lastStatus: HhfpsPackets.QueueStatusPayload? = null

    var selectedMap: String = ""

    fun handleStatus(status: HhfpsPackets.QueueStatusPayload) {
        lastStatus = status
        if (status.maps.isNotBlank()) ClientState.cachedMaps = status.maps
        if (status.open && !Minecraft.getInstance().hasSingleplayerServer()) {
            LOGGER.info("opening match menu (maps={} queue={})", status.maps.count { it == '\n' } + 1, status.queueSize)
            val entries = mapEntries()
            if (selectedMap.isEmpty()) selectedMap = entries.firstOrNull()?.first ?: ""
            Minecraft.getInstance().setScreen(MatchMenuScreen())
        }
    }

    fun handleMatchState(state: Int) {
        ClientState.inMatch = state == 1
        if (state != 1) ClientState.clearMatchState()
        LOGGER.info("match state update: {}", state)
        if (state == 1) {
            val mc = Minecraft.getInstance()
            if (mc.screen is MatchMenuScreen) mc.setScreen(null)
        }
    }

    fun mapEntries(): List<Pair<String, String>> =
        (lastStatus?.maps ?: "").split('\n').mapNotNull { line ->
            val parts = line.split('|', limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank()) parts[0] to parts[1] else null
        }

    fun mapLabel(entries: List<Pair<String, String>>): String {
        if (entries.isEmpty()) return "（暂无地图）"
        val e = entries.firstOrNull { it.first == selectedMap } ?: entries.first()
        selectedMap = e.first
        return e.second.ifBlank { e.first }
    }

    fun cycleMap(entries: List<Pair<String, String>>) {
        if (entries.isEmpty()) return
        val idx = entries.indexOfFirst { it.first == selectedMap }
        selectedMap = entries[(idx + 1).mod(entries.size)].first
    }

    fun sendQueueAction(action: String, map: String) {
        PacketDistributor.sendToServer(HhfpsPackets.QueueActionPayload(action, map))
        LOGGER.info("sent queue action {} map={}", action, map)
    }

    fun statusLine(): String {
        val s = lastStatus ?: return "等待服务器状态…（按 M 重试）"
        val state = when {
            s.inMatch -> "对局中"
            s.inQueue -> "已入队"
            else -> "空闲"
        }
        return "队列：${s.queueSize} 人 | 状态：$state"
    }
}
