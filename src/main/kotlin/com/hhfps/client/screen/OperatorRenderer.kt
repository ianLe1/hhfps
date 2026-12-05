package com.hhfps.client.screen

import com.mojang.authlib.GameProfile
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.model.PlayerModel
import net.minecraft.client.model.geom.ModelLayers
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.resources.ResourceLocation
import org.slf4j.LoggerFactory

/**
 * Renders the local player as a real 3D player model (baked PlayerModel geometry,
 * no client level required), so the operator showcase is 3D on the title screen too.
 */
object OperatorRenderer {
    private val LOGGER = LoggerFactory.getLogger("hhfps/operator")
    private var cachedModel: PlayerModel<AbstractClientPlayer>? = null
    private var cachedSkin: ResourceLocation? = null
    private var cachedProfile: GameProfile? = null
    private var loggedSuccess = false
    private var loggedFailure = false

    private fun model(mc: Minecraft): PlayerModel<AbstractClientPlayer>? {
        cachedModel?.let { return it }
        return runCatching {
            val root = mc.entityModels.bakeLayer(ModelLayers.PLAYER)
            val m = PlayerModel<AbstractClientPlayer>(root, false)
            // EntityModel.young defaults to true, and HumanoidModel.renderToBuffer halves the model
            // (baby scale) when young - a player renderer always clears it, so do the same here.
            m.young = false
            m.head.xRot = 0f
            m.head.yRot = 0f
            m.body.xRot = 0f
            m.rightArm.xRot = 0.22f
            m.rightArm.zRot = -0.10f
            m.leftArm.xRot = 0.02f
            m.rightLeg.xRot = 0f
            m.leftLeg.xRot = 0f
            m.jacket.visible = true
            m.rightSleeve.visible = true
            m.leftSleeve.visible = true
            cachedModel = m
            m
        }.onFailure {
            if (!loggedFailure) {
                loggedFailure = true
                LOGGER.warn("failed to bake player model: {}", it.message)
            }
        }.getOrNull()
    }

    private fun skin(mc: Minecraft): ResourceLocation {
        val prof = GameProfile(mc.user.profileId, mc.user.name)
        if (cachedProfile == prof && cachedSkin != null) return cachedSkin!!
        cachedProfile = prof
        val tex = runCatching { mc.skinManager.getInsecureSkin(prof).texture() }.getOrNull()
            ?: DefaultPlayerSkin.getDefaultTexture()
        cachedSkin = tex
        return tex
    }

    fun render(g: GuiGraphics, cx: Int, feetY: Int, heightPx: Int, tickDelta: Float, yawDeg: Float = 0f) {
        val mc = Minecraft.getInstance()
        val m = model(mc)
        if (m == null) {
            fallback(g, cx, feetY, heightPx)
            return
        }
        // Cube vertices are emitted in BLOCK units (model pixel / 16): the player model spans
        // y = -0.5 (head top) .. +1.5 (feet), i.e. 2.0 units tall. Scale accordingly and anchor
        // the feet on the requested baseline so the figure is upright.
        val s = heightPx / 2f
        val pose = g.pose()
        pose.pushPose()
        pose.translate(cx.toDouble(), (feetY - 1.5f * s).toDouble(), 0.0)
        pose.scale(s, s, s)
        pose.mulPose(Axis.YP.rotationDegrees(180f + yawDeg))
        val tex = skin(mc)
        val buffers = mc.renderBuffers()
        runCatching {
            val vc = buffers.bufferSource().getBuffer(RenderType.entityTranslucent(tex))
            m.renderToBuffer(pose, vc, 0xF000F0, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF.toInt())
        }.onFailure {
            if (!loggedFailure) {
                loggedFailure = true
                LOGGER.warn("3D operator render failed: {}", it.message)
            }
        }
        if (!loggedSuccess) {
            loggedSuccess = true
            val mtx = pose.last().pose()
            var bx0 = Float.MAX_VALUE; var by0 = Float.MAX_VALUE
            var bx1 = -Float.MAX_VALUE; var by1 = -Float.MAX_VALUE
            for (dx in floatArrayOf(-0.5f, 0.5f)) for (dy in floatArrayOf(-0.5f, 1.5f)) for (dz in floatArrayOf(-0.25f, 0.25f)) {
                val v = org.joml.Vector3f(dx, dy, dz).mulPosition(mtx)
                bx0 = minOf(bx0, v.x); bx1 = maxOf(bx1, v.x)
                by0 = minOf(by0, v.y); by1 = maxOf(by1, v.y)
            }
            LOGGER.info("operator model box: x {}..{}, y {}..{} (feetY={}, heightPx={})", bx0, bx1, by0, by1, feetY, heightPx)
        }
        pose.popPose()
        buffers.bufferSource().endBatch()
    }

    private fun fallback(g: GuiGraphics, cx: Int, feetY: Int, heightPx: Int) {
        val scale = heightPx / 32f
        UiKit.character(g, cx, feetY - heightPx, scale)
    }
}
