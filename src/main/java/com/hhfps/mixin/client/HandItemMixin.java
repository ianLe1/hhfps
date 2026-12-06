package com.hhfps.mixin.client;

import com.hhfps.client.refit.VirtualRefit;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Returns the virtual gun stack from `getMainHandItem` (declared on LivingEntity, not LocalPlayer!)
 * so TaCZ's refit screen has something to show in the main menu.
 */
@Mixin(LivingEntity.class)
public class HandItemMixin {

    @Inject(method = "getMainHandItem", at = @At("HEAD"), cancellable = true, require = 0)
    private void hhfps$virtualMainHand(CallbackInfoReturnable<ItemStack> cir) {
        ItemStack stack = VirtualRefit.INSTANCE.currentStack();
        if (stack != null) {
            cir.setReturnValue(stack);
        }
    }
}
