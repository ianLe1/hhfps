package com.hhfps.mixin.plugin;

import net.neoforged.fml.ModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Enables the TaCZ/Parcool-targeting mixins only when that mod is installed.
 *
 * Mixin plugins run before FML finishes loading, so `ModList.get()` can still be null here — never
 * cache a "false" answer, and fall back to a classpath probe.
 */
public class HhfpsMixinPlugin implements IMixinConfigPlugin {
    private static Boolean taczPresence = null;
    private static Boolean parcoolPresence = null;

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.contains(".tacz.")) {
            return taczPresent();
        }
        if (mixinClassName.contains(".parkour.")) {
            return parcoolPresent();
        }
        return true;
    }

    /** Same careful probe as TaCZ: Mixin plugins run before ModList is guaranteed to be readable. */
    private static boolean parcoolPresent() {
        if (parcoolPresence != null) {
            return parcoolPresence;
        }
        try {
            ModList list = ModList.get();
            if (list != null) {
                parcoolPresence = list.isLoaded("parcool");
                return parcoolPresence;
            }
        } catch (Throwable ignored) {
            // FML not ready yet
        }
        try {
            Class.forName("com.alrex.parcool.common.Parkourability", false, HhfpsMixinPlugin.class.getClassLoader());
            parcoolPresence = Boolean.TRUE;
            return true;
        } catch (Throwable missing) {
            return false;
        }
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
