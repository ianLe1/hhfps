package com.hhfps.mixin.client.tacz;

import com.hhfps.client.refit.VirtualRefit;
import com.tacz.guns.api.item.attachment.AttachmentType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Remember which attachment type TaCZ wanted to uninstall, and apply it to the virtual gun. */
@Mixin(targets = "com.tacz.guns.network.message.ClientMessageUnloadAttachment", remap = false)
public class ClientMessageUnloadMixin {

    @Inject(method = "<init>(ILcom/tacz/guns/api/item/attachment/AttachmentType;)V", at = @At("RETURN"), remap = false, require = 0)
    private void hhfps$recordUnload(int slot, AttachmentType type, CallbackInfo ci) {
        VirtualRefit.INSTANCE.recordUnload(type == null ? null : type.toString().toLowerCase());
        VirtualRefit.INSTANCE.applyCaptured();
    }
}
