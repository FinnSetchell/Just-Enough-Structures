package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditCopies;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Notes each block changed in the structure edit dimension, for live copy. Every block set in a level
 * goes through this setBlock (the three-argument one calls it), from 1.20.1 to 26.4; ServerLevel
 * doesn't override it. Elsewhere it costs one dimension check.
 */
@Mixin(Level.class)
abstract class EditCopyMixin {
    @ModifyReturnValue(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z", at = @At("RETURN"))
    private boolean justenoughstructures$noteEditChange(boolean changed, @Local(argsOnly = true) BlockPos pos) {
        if (changed) {
            EditCopies.changed((Level) (Object) this, pos);
        }
        return changed;
    }
}
