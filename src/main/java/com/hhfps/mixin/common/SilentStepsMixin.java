package com.hhfps.mixin.common;

import com.hhfps.common.equipment.SilentFlag;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 静步鞋：行动无声。
 *
 * 原版所有的脚步声都从 {@code Entity#playStepSound} 派发到 `Level#playSound`，而
 * {@code Entity#isSilent} 并不参与这条链路 —— 这正是"静步鞋没有用"的真正原因。这里在派发点直接取消，
 * 客户端与服务端各自生效：服务端那份决定别的玩家是否能听到，客户端那份决定自己是否能听到。
 *
 * 命中与未命中都会以 5 秒一行的频率打日志（`silent steps: hook ...`），方便确认注入是否真的生效。
 */
@Mixin(value = Entity.class, remap = false)
public abstract class SilentStepsMixin {
    private static final Logger HHFPS_LOG = LoggerFactory.getLogger("hhfps");
    private static volatile long hhfps$lastLogAt = 0L;

    @Inject(
        method = "playStepSound(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 0,
        remap = false
    )
    private void hhfps$silenceSteps(BlockPos pos, BlockState state, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        boolean silent = SilentFlag.INSTANCE.isSilent(self);
        long now = System.currentTimeMillis();
        if (now - hhfps$lastLogAt > 5000L) {
            hhfps$lastLogAt = now;
            HHFPS_LOG.info(
                "silent steps: hook side={} entity={} silent={} clientFlag={}",
                self.level().isClientSide ? "client" : "server",
                self.getClass().getSimpleName(),
                silent,
                SilentFlag.INSTANCE.getClientSilent()
            );
        }
        if (silent) {
            ci.cancel();
        }
    }
}
