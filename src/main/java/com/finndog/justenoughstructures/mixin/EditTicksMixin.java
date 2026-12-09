package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditPlots;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import java.util.function.BiConsumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * No random or scheduled block ticks in the structure edit dimension, so a placed structure stays as
 * its templates have it: grass under a piece doesn't turn to dirt, leaves don't decay, ice doesn't
 * melt, sand doesn't fall into the voids under it and water doesn't flow into the spots around it,
 * none of which a save should take for the pack maker's change. Entities still tick, so dropped items
 * are picked up. Every other level ticks as before. In each version from 1.20.1 to 26.3, tickChunk asks
 * each chunk section whether it ticks randomly before running its random ticks, and tick runs the
 * level's scheduled block and fluid ticks through LevelTicks.tick.
 */
@Mixin(ServerLevel.class)
abstract class EditTicksMixin {
    @ModifyExpressionValue(method = "tickChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;isRandomlyTicking()Z"))
    private boolean justenoughstructures$noRandomTicksInEditDimension(boolean ticking) {
        return !((ServerLevel) (Object) this).dimension().equals(EditPlots.LEVEL) && ticking;
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V"))
    private boolean justenoughstructures$noScheduledTicksInEditDimension(LevelTicks<?> ticks, long time, int most, BiConsumer<?, ?> run) {
        return !((ServerLevel) (Object) this).dimension().equals(EditPlots.LEVEL);
    }
}
