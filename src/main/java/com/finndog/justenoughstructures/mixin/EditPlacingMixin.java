package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditCopies;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * JES's own writes into the structure edit dimension leave the blocks as written, as world generation
 * does, instead of as a player's placing would (see EditCopies.placesInertly and leavesUnstarted). On
 * the server, from 1.20.1 to 26.4 and on every loader (and on 1.21.11, which takes 26.x's int flags),
 * LevelChunk.setBlockState calls the new block's
 * onPlace whatever the update flags (only Forge's block snapshots skip it, and 26.x's flag 512, which
 * one hook here makes unneeded), and a block entity starts in addAndRegisterBlockEntity: its ticker, which
 * Lootr hooks to swap loot chests, and on Forge onLoad, which NeoForge queues through
 * Level.addFreshBlockEntities. A block that stays but changes state restarts its ticker in setBlockState.
 *
 * <p>Each call is skipped where it is made, so nothing hooked into the method called runs either.
 * require = 0: a mod that rewrites these methods costs the edit plot its inert placing, which then
 * shows as changes in the top bar, instead of crashing. Elsewhere each costs one check of a flag.
 */
@Mixin(LevelChunk.class)
abstract class EditPlacingMixin {
    //? if >=1.21.11 {
    /*@WrapWithCondition(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;",
            require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;onPlace(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V"))
    *///?} else {
    @WrapWithCondition(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
            require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;onPlace(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V"))
    //?}
    private boolean justenoughstructures$placeInertly(BlockState state, Level level, BlockPos pos, BlockState before, boolean moving) {
        return !EditCopies.placesInertly(level);
    }

    //? if >=1.21.11 {
    /*@WrapWithCondition(method = {"addAndRegisterBlockEntity", "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;"},
            require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunk;updateBlockEntityTicker(Lnet/minecraft/world/level/block/entity/BlockEntity;)V"))
    *///?} else {
    @WrapWithCondition(method = {"addAndRegisterBlockEntity", "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"},
            require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunk;updateBlockEntityTicker(Lnet/minecraft/world/level/block/entity/BlockEntity;)V"))
    //?}
    private boolean justenoughstructures$noTicker(LevelChunk chunk, BlockEntity blockEntity) {
        return !EditCopies.leavesUnstarted(chunk.getLevel());
    }

    //? if forge {
    /*@WrapWithCondition(method = "addAndRegisterBlockEntity", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/BlockEntity;onLoad()V"))
    private boolean justenoughstructures$noOnLoad(BlockEntity blockEntity) {
        return !EditCopies.leavesUnstarted(((LevelChunk) (Object) this).getLevel());
    }
    *///?} else if neoforge {
    /*@WrapWithCondition(method = "addAndRegisterBlockEntity", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshBlockEntities(Ljava/util/Collection;)V"))
    private boolean justenoughstructures$noOnLoad(Level level, java.util.Collection<BlockEntity> blockEntities) {
        return !EditCopies.leavesUnstarted(level);
    }
    *///?}
}
