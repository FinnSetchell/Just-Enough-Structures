package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.server.EditPlots;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;

/**
 * A stand-in for Create's redstone link, for the test that JES putting a template's data into a block
 * it places doesn't remove a block entity. When Create's block entity is removed (SmartBlockEntity's
 * setRemoved calling remove, in Create 6.0.8 for Fabric 1.20.1, read with javap), the link updates the
 * blocks around itself and around the block it hangs on (updateSelfAndAttached), and the link's own
 * neighborChanged then drops it if that block can be replaced, as air can. A comparator drops itself the
 * same way when the block under it goes, so this gives a comparator's block entity the link's removal:
 * in the edit dimension, while the test watches.
 */
public final class RemovedLinks {
    private static boolean watching;

    private RemovedLinks() {
    }

    public static void watch(boolean on) {
        watching = on;
    }

    /** A block entity was removed: a comparator's updates what's around it and around the block it stands on. */
    public static void removed(BlockEntity blockEntity) {
        if (watching && blockEntity instanceof ComparatorBlockEntity && blockEntity.getLevel() instanceof ServerLevel level
                && level.dimension().equals(EditPlots.LEVEL)) {
            BlockPos pos = blockEntity.getBlockPos();
            level.updateNeighborsAt(pos, blockEntity.getBlockState().getBlock());
            level.updateNeighborsAt(pos.below(), level.getBlockState(pos.below()).getBlock());
        }
    }
}
