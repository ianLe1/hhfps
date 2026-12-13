package com.hhfps.mixin.common;

import com.hhfps.common.equipment.SilentFlag;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 静步鞋：行动无声。
 *
 * 原版所有的脚步声（方块 SoundType 的 step sound、落地声）都从 {@code Entity#playStepSound}
 * 派发到 `Level#playSound`，而 {@code Entity#isSilent} 并不参与这条链路 —— 这正是"静步鞋没有用"
 * 的真正原因。这里在派发点直接取消，客户端与服务端各自生效：
 * 服务端那份决定别的玩家是否能听到，客户端那份决定自己是否能听到。
 */
@Mixin(value = Entity.class, remap = false)
public abstract class SilentStepsMixin {
    private static volatile boolean hhfps$loggedOnce = false;

    @Inject(
        method = "playStepSound(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 0,
        remap = false
    )
    private void hhfps$silenceSteps(BlockPos pos, BlockState state, CallbackInfo ci) {
        if (SilentFlag.INSTANCE.isSilent((Entity) (Object) this)) {
            if (!hhfps$loggedOnce) {
                hhfps$loggedOnce = true;
                org.slf4j.LoggerFactory.getLogger("hhfps").info(
                    "silent boots: footstep cancelled for {}", this.getClass().getSimpleName());
            }
            ci.cancel();
        }
    }
}
