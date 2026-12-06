package com.hhfps.mixin.client.tacz;

import com.hhfps.client.refit.RefitOverlay;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the HHFPS button strip (保存方案 / 载入方案 / 改枪码 / 卸下全部) inside TaCZ's refit screen.
 * Clicks are routed through `ScreenEvent.MouseButtonPressed.Pre`; the screen is simply reopened
 * after a change so TaCZ rebuilds its attachment widgets.
 */
@Mixin(targets = "com.tacz.guns.client.gui.GunRefitScreen", remap = false, priority = 1000)
public class GunRefitScreenOverlayMixin {

    /** Solid backdrop first: TaCZ paints no background of its own, which looks see-through over a world. */
    @Inject(method = "render", at = @At("HEAD"), remap = false, require = 0)
    private void hhfps$renderBackdrop(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        net.minecraft.client.gui.screens.Screen self = (net.minecraft.client.gui.screens.Screen) (Object) this;
        graphics.fillGradient(0, 0, self.width, self.height, 0xFA161C24, 0xFA0A0D12);
    }

    @Inject(method = "render", at = @At("TAIL"), remap = false, require = 0)
    private void hhfps$renderOverlay(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        RefitOverlay.INSTANCE.render((net.minecraft.client.gui.screens.Screen) (Object) this, graphics, mouseX, mouseY);
    }
}
