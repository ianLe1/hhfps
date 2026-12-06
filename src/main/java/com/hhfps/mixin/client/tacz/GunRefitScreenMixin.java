package com.hhfps.mixin.client.tacz;

import com.hhfps.client.refit.RefitSession;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Feeds TaCZ's own refit screen our candidate inventory (all legal attachments for that gun) instead
 * of the player's backpack — the codPattern approach. Guarded so it silently does nothing when the
 * session is inactive or the target method changes.
 */
@Mixin(targets = "com.tacz.guns.client.gui.GunRefitScreen", remap = false, priority = 900)
public class GunRefitScreenMixin {

    @Redirect(
        method = "addInventoryAttachmentButtons",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getInventory()Lnet/minecraft/world/entity/player/Inventory;"),
        require = 0,
        remap = false
    )
    private Inventory hhfps$candidateInventory(LocalPlayer player) {
        Inventory inv = RefitSession.INSTANCE.inventoryFor(player);
        return inv == null ? player.getInventory() : inv;
    }

    @Redirect(
        method = "addAttachmentTypeButtons",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getInventory()Lnet/minecraft/world/entity/player/Inventory;"),
        require = 0,
        remap = false
    )
    private Inventory hhfps$candidateInventoryForSlots(LocalPlayer player) {
        Inventory inv = RefitSession.INSTANCE.inventoryFor(player);
        return inv == null ? player.getInventory() : inv;
    }
}
