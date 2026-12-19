package com.finndog.justenoughstructures.server;

import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.DetectorRailBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.TargetBlock;
import net.minecraft.world.level.block.TripWireBlock;
import net.minecraft.world.level.block.TripWireHookBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SculkSensorPhase;

/**
 * Blocks in an edit plot that switch themselves on for a while, as a pressed button, a sculk sensor that
 * hears something or a vault a player comes near: that they're on isn't the pack maker's change, so it's
 * neither counted nor saved. Those that go off at a scheduled tick still get theirs in the edit
 * dimension, where other blocks don't (see EditTicksMixin), so a pressed button doesn't stay down and
 * the door it opened closes again. A shrieker doesn't: its tick also darkens the player's sight.
 */
public final class EditSwitches {
    private EditSwitches() {
    }

    /** Whether the block goes off again at a scheduled tick, with nothing else done at it. */
    public static boolean goesOff(Block block) {
        return powers(block) || block instanceof SculkSensorBlock || block instanceof RedstoneLampBlock;
    }

    /** Whether the block's power comes and goes by itself. A lever's doesn't, and a lamp is lit by others. */
    private static boolean powers(Block block) {
        return block instanceof ButtonBlock || block instanceof BasePressurePlateBlock || block instanceof TripWireBlock || block instanceof TripWireHookBlock
                || block instanceof DetectorRailBlock || block instanceof LecternBlock || block instanceof TargetBlock;
    }

    /** The block as it is when it's off. One that doesn't switch itself on is given back as it is. */
    static BlockState off(BlockState state) {
        Block block = state.getBlock();
        BlockState off = state;
        if (powers(block) || block instanceof DaylightDetectorBlock || block instanceof SculkSensorBlock) {
            off = with(off, BlockStateProperties.POWERED, false);
            off = with(off, BlockStateProperties.POWER, 0);
            off = with(off, BlockStateProperties.SCULK_SENSOR_PHASE, SculkSensorPhase.INACTIVE);
        }
        off = with(off, BlockStateProperties.SHRIEKING, false);
        //? if >=1.21 {
        /*off = with(off, BlockStateProperties.VAULT_STATE, net.minecraft.world.level.block.entity.vault.VaultState.INACTIVE);
        off = with(off, BlockStateProperties.TRIAL_SPAWNER_STATE, net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState.INACTIVE);
        *///?}
        return off;
    }

    /**
     * Whether two states are the same but for a block having switched itself on. Air and cave air are
     * the same too: a live chunk keeps no air of either kind in a section holding only air and reads
     * plain air back there (LevelChunk.setBlockState and getBlockState, 1.20.1 to 26.4), so neither a
     * template's cave air nor what the last structure in a plot left behind is anyone's change.
     */
    static boolean same(BlockState first, BlockState second) {
        return first.equals(second) || first.isAir() && second.isAir() || first.is(second.getBlock()) && off(first).equals(off(second));
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, T value) {
        return state.hasProperty(property) ? state.setValue(property, value) : state;
    }
}
