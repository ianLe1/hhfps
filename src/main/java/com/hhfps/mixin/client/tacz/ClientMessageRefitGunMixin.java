package com.hhfps.mixin.client.tacz;

import com.hhfps.client.refit.VirtualRefit;
import com.tacz.guns.api.item.attachment.AttachmentType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Remember which inventory slot TaCZ wanted to install from, and apply it to the virtual gun. */
@Mixin(targets = "com.tacz.guns.network.message.ClientMessageRefitGun", remap = false)
public class ClientMessageRefitGunMixin {

    @Inject(method = "<init>(IILcom/tacz/guns/api/item/attachment/AttachmentType;)V", at = @At("RETURN"), remap = false, require = 0)
    private void hhfps$recordRefit(int slot, int invSlot, AttachmentType type, CallbackInfo ci) {
        VirtualRefit.INSTANCE.recordRefit(invSlot);
        VirtualRefit.INSTANCE.applyCaptured();
    }
}
