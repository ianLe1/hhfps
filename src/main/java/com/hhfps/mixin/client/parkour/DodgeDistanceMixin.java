package com.hhfps.mixin.client.parkour;

import com.hhfps.core.EquipmentRules;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 把 ParCool 的翻滚（Dodge）距离改成「默认 2 格、外骨骼 4 格」。
 *
 * ParCool 原本用 `EntityUtil.getHorizontalMaximumSpeed(player)` 当作翻滚速度，所以距离跟着移速走、
 * 但没有任何地方能指定「几格」。`Dodge.onStartInLocalClient` 里位移 ≈ 速度 × 12 tick
 * （`canContinue` 是 `getDoingTick() < 12`，期间速度被 BehaviorEnforcer 钉住），
 * 这里把那次取速度改成「目标距离 / 12」，并按玩家当前移速相对基础移速的倍率放大：
 * 基础移速 → 2 格，外骨骼（+100% 移速）→ 4 格。
 */
@Mixin(targets = "com.alrex.parcool.common.action.impl.Dodge", remap = false)
public class DodgeDistanceMixin {
    /** One-shot proof in the log that the redirect really replaced ParCool's speed pickup. */
    private static boolean hhfps$reported = false;

    @Redirect(
        method = "onStartInLocalClient",
        at = @At(
            value = "INVOKE",
            target = "Lcom/alrex/parcool/util/EntityUtil;getHorizontalMaximumSpeed(Lnet/minecraft/world/entity/LivingEntity;)F"
        ),
        require = 0,
        remap = false
    )
    private static float hhfps$dodgeSpeed(LivingEntity entity) {
        double ratio = 1.0;
        if (entity instanceof Player player) {
            double base = player.getAttributeBaseValue(Attributes.MOVEMENT_SPEED);
            if (base > 1.0e-4) {
                ratio = player.getAttributeValue(Attributes.MOVEMENT_SPEED) / base;
            }
        }
        double base = 2.0;
        try {
            base = com.hhfps.config.HhfpsClientConfig.INSTANCE.getDodgeBlocks().get();
        } catch (Throwable ignored) {
            // config not loaded yet (very early tick): fall back to the built-in default
        }
        double perTick = EquipmentRules.INSTANCE.dodgeSpeedPerTick(ratio, base);
        if (!hhfps$reported) {
            hhfps$reported = true;
            org.slf4j.LoggerFactory.getLogger("hhfps").info(
                "dodge distance rule active: speedRatio={} distance={} blocks speed={}/tick",
                String.format("%.3f", ratio),
                String.format("%.2f", EquipmentRules.INSTANCE.dodgeDistanceBlocks(ratio, base)),
                String.format("%.4f", perTick)
            );
        }
        return (float) perTick;
    }
}
