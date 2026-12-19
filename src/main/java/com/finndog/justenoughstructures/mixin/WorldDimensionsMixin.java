package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditPlots;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.serialization.Lifecycle;
import java.util.Map;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game counts a world as using experimental settings, and asks for a backup each time it's
 * opened, when it has a dimension it doesn't know. JES's structure edit dimension (a flat overworld
 * of air, entered only through /jes edit) is counted as stable, so worlds with JES open as before.
 * Only that one dimension is touched: any other added dimension, or a changed vanilla one, still
 * makes the world experimental. No loader has a hook for this.
 */
@Mixin(WorldDimensions.class)
abstract class WorldDimensionsMixin {
    //? if <1.21 {
    @Shadow
    @Final
    private Registry<LevelStem> dimensions;
    //?}
    //? if >=1.21 && <1.21.11 {
    /*@Shadow
    @Final
    private Map<ResourceKey<LevelStem>, LevelStem> dimensions;
    *///?}

    @ModifyReturnValue(method = "checkStability", at = @At("RETURN"))
    private static Lifecycle justenoughstructures$editDimensionIsStable(Lifecycle judged, @Local(argsOnly = true) ResourceKey<LevelStem> key) {
        return EditPlots.STEM.equals(key) ? Lifecycle.stable() : judged;
    }

    //? if <1.21.11 {
    // Before 26.1 a world is also experimental unless it has exactly as many dimensions as vanilla,
    // so the edit dimension is left out of that count. From 26.1 the count is gone: the world is
    // stable when vanilla's three dimensions are all there and each dimension is stable.
    @ModifyExpressionValue(method = "bake", at = @At(value = "INVOKE", target = "Ljava/util/List;size()I"))
    private int justenoughstructures$leaveOutEditDimension(int count, @Local(argsOnly = true) Registry<LevelStem> base) {
        return base.containsKey(EditPlots.STEM) || dimensions.containsKey(EditPlots.STEM) ? count - 1 : count;
    }
    //?}
}
