package com.hhfps.mixin.client;

import com.hhfps.client.lobby.LobbyWorld;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * In the lobby the camera stays behind the local player (so it looks at the arena), and the player
 * *model* is turned 180 degrees so the operator faces the camera instead of showing its back.
 */
@Mixin(LivingEntityRenderer.class)
public class LobbyPlayerFacingMixin {

    @Inject(method = "setupRotations", at = @At("TAIL"), require = 0)
    private void hhfps$faceCamera(LivingEntity entity, PoseStack poseStack, float ageInTicks, float bodyRot, float partialTick, float scale, CallbackInfo ci) {
        if (!LobbyWorld.INSTANCE.getInLobby()) return;
        if (!LobbyWorld.INSTANCE.getFaceCamera()) return;
        if (!(entity instanceof AbstractClientPlayer)) return;
        if (entity != Minecraft.getInstance().player) return;
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0f));
    }
}
