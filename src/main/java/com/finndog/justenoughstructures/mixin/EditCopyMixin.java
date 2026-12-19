package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditCopies;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Notes each block changed in the structure edit dimension, for live copy. Every block set in a loaded
 * chunk goes through LevelChunk.setBlockState: the level's setBlock calls it, and so do building mods
 * such as WorldEdit, which write to the chunk without the level's setBlock. It gives back the block
 * that was there, or null when nothing changed. Elsewhere it costs one dimension check.
 */
@Mixin(LevelChunk.class)
abstract class EditCopyMixin {
    //? if >=1.21.11 {
    /*@ModifyReturnValue(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"))
    *///?} else {
    @ModifyReturnValue(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"))
    //?}
    private BlockState justenoughstructures$noteEditChange(BlockState before, @Local(argsOnly = true) BlockPos pos) {
        if (before != null) {
            EditCopies.blockChanged(((LevelChunk) (Object) this).getLevel(), pos, before);
        }
        return before;
    }
}
