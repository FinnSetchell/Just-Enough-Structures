package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditMobs;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.EditSwitches;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No random or scheduled block ticks in the structure edit dimension, so a placed structure stays as
 * its templates have it: grass under a piece doesn't turn to dirt, leaves don't decay, ice doesn't
 * melt, sand doesn't fall into the voids under it and water doesn't flow into the spots around it,
 * none of which a save should take for the pack maker's change. Only blocks that switch themselves off
 * again get their scheduled ticks, see {@link EditSwitches}. Entities still tick, so dropped items
 * are picked up, but for those a structure brought that aren't mobs ({@link EditMobs#still}): from
 * 1.20.1 to 26.4 and on every loader, tickNonPassenger calls each entity's tick. EditMobs is told while
 * the dimension ticks, to turn away the mobs it spawns itself.
 * Every other level ticks as before. In each version from 1.20.1 to 26.3, tickChunk asks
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

    // While the edit dimension ticks, a mob joining it comes from the level itself, not from a player.
    @Inject(method = "tick", at = @At("HEAD"))
    private void justenoughstructures$startTick(BooleanSupplier running, CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (level.dimension().equals(EditPlots.LEVEL)) {
            EditSessions.beforeTick(level);
            EditMobs.ticking(true);
        }
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void justenoughstructures$endTick(BooleanSupplier running, CallbackInfo ci) {
        EditMobs.ticking(false);
    }

    @WrapWithCondition(method = "tickNonPassenger", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;tick()V"))
    private boolean justenoughstructures$stillInEditDimension(Entity entity) {
        return !((ServerLevel) (Object) this).dimension().equals(EditPlots.LEVEL) || !EditMobs.still(entity);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V"))
    private void justenoughstructures$fewScheduledTicksInEditDimension(LevelTicks<?> ticks, long time, int most, BiConsumer<BlockPos, Object> run, Operation<Void> tick) {
        if (!((ServerLevel) (Object) this).dimension().equals(EditPlots.LEVEL)) {
            tick.call(ticks, time, most, run);
            return;
        }
        BiConsumer<BlockPos, Object> some = (pos, of) -> {
            if (of instanceof Block block && EditSwitches.goesOff(block)) {
                run.accept(pos, of);
            }
        };
        tick.call(ticks, time, most, some);
    }
}
