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
    private void hhfps$recordRefit(int attachmentSlotIndex, int gunSlotIndex, AttachmentType type, CallbackInfo ci) {
        // arg 0 is the inventory slot the clicked attachment came from (arg 1 is the held gun slot)
        VirtualRefit.INSTANCE.recordRefit(attachmentSlotIndex);
        VirtualRefit.INSTANCE.applyCaptured();
    }
}
