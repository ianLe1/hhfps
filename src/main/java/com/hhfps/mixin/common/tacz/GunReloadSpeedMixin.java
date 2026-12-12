package com.hhfps.mixin.common.tacz;

import com.hhfps.common.equipment.SpecialEquipmentService;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.entity.shooter.ShooterDataHolder;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.gun.GunReloadData;
import com.tacz.guns.resource.pojo.data.gun.GunReloadTime;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 狂暴针剂：换弹速度 +50%。
 *
 * TaCZ 的换弹计时不是"每秒推进"而是"起表时间 + 数据里的时长"，所以把起表时间往前挪
 * {@code reloadMillis * (1 - 1/1.5)} 就等价于整段换弹快 50%，枪械数据本身不动。
 */
@Mixin(AbstractGunItem.class)
public class GunReloadSpeedMixin {

    @Inject(method = "startReload", at = @At("RETURN"), require = 0, remap = false)
    private void hhfps$rageReloadSpeed(ShooterDataHolder data, ItemStack stack, LivingEntity shooter,
                                       CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue() == null || !cir.getReturnValue()) {
            return;
        }
        if (!(shooter instanceof ServerPlayer player)) {
            return;
        }
        if (!SpecialEquipmentService.INSTANCE.isEquipped(player, "hhfps:rage_serum")) {
            return;
        }
        long reloadMillis = hhfps$reloadMillis(stack, player);
        long saving = com.hhfps.core.EquipmentRules.INSTANCE.rageReloadSavingMillis(reloadMillis);
        if (saving <= 0L) {
            return;
        }
        data.reloadTimestamp -= saving;
    }

    /** Full reload time in millis taken from the gun index (feed + cooldown), 0 when unknown. */
    private static long hhfps$reloadMillis(ItemStack stack, ServerPlayer player) {
        try {
            ResourceLocation gunId = ((AbstractGunItem) (Object) stack.getItem()).getGunId(stack);
            CommonGunIndex index = TimelessAPI.getCommonGunIndex(gunId).orElse(null);
            if (index == null) {
                return 0L;
            }
            GunReloadData reload = index.getGunData().getReloadData();
            if (reload == null) {
                return 0L;
            }
            double seconds = hhfps$seconds(reload.getFeed()) + hhfps$seconds(reload.getCooldown());
            // a reload always has at least the empty-reload camera time; guards against bogus data
            return (long) Math.max(0.0, seconds * 1000.0);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static double hhfps$seconds(GunReloadTime time) {
        if (time == null) {
            return 0.0;
        }
        return Math.max(time.getEmptyTime(), time.getTacticalTime());
    }
}
