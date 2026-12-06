package com.hhfps.mixin.client;

import com.hhfps.client.refit.VirtualRefit;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Swallows TaCZ's refit packets while the virtual refit screen is open (main menu, no connection):
 * the change is applied to the virtual gun stack instead of being sent to a server.
 */
@Mixin(PacketDistributor.class)
public class PacketDistributorMixin {

    @Inject(method = "sendToServer", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void hhfps$cancelVirtualRefitPackets(CustomPacketPayload payload, CustomPacketPayload[] rest, CallbackInfo ci) {
        if (!VirtualRefit.INSTANCE.isActive()) {
            return;
        }
        String name = payload.type().id().getPath();
        // TaCZ ids: client_refit_gun / client_unload_attachment / client_install_virtual_attachment ...
        if (name.contains("refit") || name.contains("unload") || name.contains("attachment")) {
            org.slf4j.LoggerFactory.getLogger("hhfps/refit")
                    .info("virtual refit: captured client packet {} (not sent)", name);
            com.hhfps.client.refit.VirtualRefit.applyCaptured();
            ci.cancel();
        }
    }
}
