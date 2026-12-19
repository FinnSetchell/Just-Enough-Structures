package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.server.EditPlots;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * A stand-in for a mod that swaps loot chests for its own, as Lootr does, for the test that JES's own
 * placing in an edit plot gives it nothing to react to. Lootr notes a container when its chunk starts
 * the container's ticker (LevelChunk.updateBlockEntityTicker, in its Fabric 1.20 and Forge 1.20 jars and
 * its NeoForge 1.21.1 and 26.1.2 ones) and, on NeoForge, when a container already in the world reads a
 * loot table; a tick later it swaps each one that has a loot table. This notes containers the same two
 * ways, in the edit dimension while the test watches, and the test then swaps them.
 */
public final class SwappedLoot {
    private static final Set<BlockPos> NOTED = new LinkedHashSet<>();
    private static boolean watching;

    private SwappedLoot() {
    }

    public static void watch(boolean on) {
        watching = on;
        NOTED.clear();
    }

    /** A container's ticker is started, or it read its data while in {@code level}. */
    public static void noted(BlockEntity blockEntity, Level level) {
        if (watching && level instanceof ServerLevel && level.dimension().equals(EditPlots.LEVEL) && blockEntity instanceof Container) {
            NOTED.add(blockEntity.getBlockPos().immutable());
        }
    }

    /** Swaps each noted container that still has a loot table, as Lootr does a tick later, and gives back where. */
    static List<BlockPos> swap(EditDataTests.Plot plot) {
        List<BlockPos> swapped = new ArrayList<>();
        for (BlockPos pos : List.copyOf(NOTED)) {
            if (plot.level().getBlockEntity(pos) != null && EditDataTests.data(plot, pos).contains("LootTable")) {
                plot.level().removeBlock(pos, false);
                plot.level().setBlock(pos, Blocks.BARREL.defaultBlockState(), Block.UPDATE_ALL);
                swapped.add(pos);
            }
        }
        NOTED.clear();
        return swapped;
    }
}
