package com.hhfps.client.screen

import com.hhfps.HhfpsConstants
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import net.neoforged.fml.loading.FMLPaths
import org.slf4j.LoggerFactory
import java.nio.file.Files

/**
 * Optional animated menu background: numbered PNG frames dropped into
 * `config/hhfps/menu_bg_frames/frame_*.png` are cycled at ~15 fps.
 * Frames are registered lazily as dynamic textures; missing folder -> static texture.
 */
object MenuFrames {
    private val LOGGER = LoggerFactory.getLogger("hhfps/menu_bg")
    private var scanned = false
    private var files: List<java.nio.file.Path> = emptyList()
    private val ids = HashMap<Int, Pair<ResourceLocation, Pair<Int, Int>>>()

    fun currentFrame(): Pair<ResourceLocation, Pair<Int, Int>>? {
        scan()
        if (files.isEmpty()) return null
        val idx = ((Util.getMillis() / 66) % files.size).toInt()
        ids[idx]?.let { return it }
        val reg = register(idx) ?: return null
        ids[idx] = reg
        return reg
    }

    private fun scan() {
        if (scanned) return
        scanned = true
        val dir = FMLPaths.CONFIGDIR.get().resolve("hhfps").resolve("menu_bg_frames")
        if (Files.isDirectory(dir)) {
            files = runCatching {
                Files.list(dir).use { s ->
                    s.filter { it.fileName.toString().endsWith(".png", true) }.sorted().toList()
                }
            }.getOrDefault(emptyList())
        }
        if (files.isNotEmpty()) LOGGER.info("menu background frames loaded: {}", files.size)
    }

    private fun register(idx: Int): Pair<ResourceLocation, Pair<Int, Int>>? {
        val path = files.getOrNull(idx) ?: return null
        return runCatching {
            val img = com.mojang.blaze3d.platform.NativeImage.read(Files.newInputStream(path))
            val w = img.width
            val h = img.height
            val tex = DynamicTexture(img)
            val id = HhfpsConstants.id("menu_bg_frame_$idx")
            Minecraft.getInstance().textureManager.register(id, tex)
            id to (w to h)
        }.getOrNull()
    }
}
