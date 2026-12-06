package com.hhfps.mixin.client;

import com.hhfps.client.refit.RefitSession;
import com.hhfps.client.refit.VirtualRefit;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hands TaCZ's refit screen our candidate inventory (hotbar row + every legal attachment) instead of
 * the player's real backpack.
 *
 * NOTE: `getInventory()` is declared on [Player] (LocalPlayer does not override it), so the mixin
 * must target Player - injecting into LocalPlayer silently never matched.
 */
@Mixin(Player.class)
public class LocalPlayerInventoryMixin {

    private static boolean hhfps$logged = false;

    @Inject(method = "getInventory", at = @At("HEAD"), cancellable = true, require = 0)
    private void hhfps$virtualInventory(CallbackInfoReturnable<Inventory> cir) {
        Player self = (Player) (Object) this;
        if (self != Minecraft.getInstance().player) return;
        Inventory inv = RefitSession.INSTANCE.inventoryFor(null);
        if (inv == null) inv = VirtualRefit.INSTANCE.inventory();
        if (inv != null) {
            if (!hhfps$logged) {
                hhfps$logged = true;
                org.slf4j.LoggerFactory.getLogger("hhfps/refit")
                        .info("refit inventory injected: {} slots", inv.getContainerSize());
            }
            cir.setReturnValue(inv);
        }
    }
}
