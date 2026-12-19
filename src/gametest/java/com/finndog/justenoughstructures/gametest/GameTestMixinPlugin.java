package com.finndog.justenoughstructures.gametest;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Adds the test mod's mixins that only some loaders and versions have, so the one mixin config
 * serves them all.
 */
public class GameTestMixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        //? if forge && >=26.1 {
        /*// Forge from 1.21.11 leaves registering the tests to the mod.
        return List.of("ForgeRegistryLoadTaskMixin", "ForgeLoadWarningsMixin");
        *///?} else if forge && >=1.21.11 {
        /*return List.of("ForgeRegistryLoaderMixin", "ForgeLoadWarningsMixin");
        *///?} else if forge {
        /*return List.of("ForgeLoadWarningsMixin");
        *///?} else if >=26.4 {
        /*// From 26.4 the game keeps no command tree to look at, so the tests keep the one JES registers in.
        return List.of("KeptCommandsMixin");
        *///?} else {
        return null;
        //?}
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (mixinClassName.endsWith(".ThrowingShapesMixin")) {
            ThrowingShapes.hooked = true;
        }
        if (mixinClassName.endsWith(".FaultyFluidsMixin")) {
            FaultyFluids.hooked = true;
        }
        if (mixinClassName.endsWith(".ThrowingNamesMixin")) {
            ThrowingNames.hooked = true;
        }
        if (mixinClassName.endsWith(".FaultyDrawsMixin")) {
            FaultyDraws.hooked = true;
        }
        if (mixinClassName.endsWith(".UiClicksMixin")) {
            UiClicks.hooked = true;
        }
    }
}
