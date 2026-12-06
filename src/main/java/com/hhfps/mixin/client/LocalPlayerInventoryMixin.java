package com.hhfps.mixin.client;

import com.hhfps.client.refit.RefitSession;
import com.hhfps.client.refit.VirtualRefit;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hands TaCZ's refit screen a fake inventory full of attachments while virtual refit is active. */
@Mixin(LocalPlayer.class)
public class LocalPlayerInventoryMixin {

    @Inject(method = "getInventory", at = @At("HEAD"), cancellable = true, require = 0)
    private void hhfps$virtualInventory(CallbackInfoReturnable<Inventory> cir) {
        Inventory inv = RefitSession.INSTANCE.inventoryFor((LocalPlayer) (Object) this);
        if (inv == null) inv = VirtualRefit.INSTANCE.inventory();
        if (inv != null) {
            cir.setReturnValue(inv);
        }
    }
}
