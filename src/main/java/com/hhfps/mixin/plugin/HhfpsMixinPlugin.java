package com.hhfps.mixin.plugin;

import net.neoforged.fml.ModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Enables the TaCZ-targeting client mixins only when TaCZ is installed.
 *
 * Mixin plugins run before FML finishes loading, so `ModList.get()` can still be null here — never
 * cache a "false" answer, and fall back to a classpath probe.
 */
public class HhfpsMixinPlugin implements IMixinConfigPlugin {
    private static Boolean taczPresence = null;

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!mixinClassName.contains(".tacz.")) {
            return true;
        }
        return taczPresent();
    }

    private static boolean taczPresent() {
        if (taczPresence != null) {
            return taczPresence;
        }
        try {
            ModList list = ModList.get();
            if (list != null) {
                taczPresence = list.isLoaded("tacz");
                return taczPresence;
            }
        } catch (Throwable ignored) {
            // FML not ready yet
        }
        try {
            Class.forName("com.tacz.guns.api.TimelessAPI", false, HhfpsMixinPlugin.class.getClassLoader());
            taczPresence = Boolean.TRUE;
            return true;
        } catch (Throwable missing) {
            // unknown yet: do not cache, retry on the next class
            return false;
        }
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
