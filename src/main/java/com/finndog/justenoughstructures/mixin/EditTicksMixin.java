package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditPlots;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * No random ticks in the structure edit dimension, so a placed structure stays as its templates have
 * it: grass under a piece doesn't turn to dirt, leaves don't decay, ice doesn't melt and crops don't
 * grow, none of which a save should take for the pack maker's change. Scheduled ticks (falling blocks,
 * redstone) still run. Every other level ticks as before. In each version from 1.20.1 to 26.3,
 * tickChunk asks each chunk section whether it ticks randomly before running its random ticks.
 */
@Mixin(ServerLevel.class)
abstract class EditTicksMixin {
    @ModifyExpressionValue(method = "tickChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;isRandomlyTicking()Z"))
    private boolean justenoughstructures$noRandomTicksInEditDimension(boolean ticking) {
        return !((ServerLevel) (Object) this).dimension().equals(EditPlots.LEVEL) && ticking;
    }
}
