package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Nbt;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** The data of block entities in an edit plot, as templates keep it: with the block entity's id, without its place. */
public final class BlockData {
    /** Where {@link #place} is setting a block now, and the data the block entity made there is to have, until it's made. Server thread only. */
    private static BlockPos placingAt;
    private static CompoundTag placing;

    private BlockData() {
    }

    /** The data of the block at {@code pos}, or null if it holds none. */
    static CompoundTag read(ServerLevel level, BlockPos pos) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        return blockEntity == null ? null : of(level, blockEntity);
    }

    /**
     * Sets {@code state} at {@code at} with {@code flags}, holding {@code tag}'s data. Where the block gets a
     * new block entity, the chunk makes it from the data ({@link #made}), as a chunk read from disk does:
     * no block entity is made and then removed for another, which mods hear as the block going (Create's
     * redstone link then drops off a block not yet placed beside it). Where the block keeps the one it
     * has, as the same block set again does, the data goes in as {@link #put} puts it. A null tag sets the block only.
     */
    static void place(ServerLevel level, BlockPos at, BlockState state, CompoundTag tag, int flags) {
        if (tag == null) {
            level.setBlock(at, state, flags);
            return;
        }
        placingAt = at.immutable();
        placing = tag;
        boolean taken;
        try {
            level.setBlock(at, state, flags);
        } finally {
            taken = placing == null;
            placingAt = null;
            placing = null;
        }
        if (!taken) {
            put(level, at, tag);
        }
    }

    /**
     * The block entity the chunk in {@code level} makes for {@code state} at {@code pos}: made from the data
     * {@link #place} is putting there, or {@code fresh}, the one the block makes, for every other block.
     * Called from EditPlacingMixin, as LevelChunk.setBlockState makes a block entity.
     */
    public static BlockEntity made(Level level, BlockPos pos, BlockState state, BlockEntity fresh) {
        if (placing == null || fresh == null || !pos.equals(placingAt) || !(level instanceof ServerLevel server)) {
            return fresh;
        }
        CompoundTag tag = placing;
        placing = null;
        if (tag.isEmpty()) {
            return fresh;
        }
        try {
            BlockEntity made = create(server, pos, state, tag);
            return made == null ? fresh : made;
        } catch (RuntimeException e) {
            JesLog.debug("Couldn't make the block entity at {} in a structure edit plot from its data", pos, e);
            return fresh;
        }
    }

    /** Puts {@code tag} in the block at {@code at}, in place of what it holds, and shows players there. An empty one leaves it as newly placed. */
    static void put(ServerLevel level, BlockPos at, CompoundTag tag) {
        try {
            BlockEntity blockEntity = create(level, at, level.getBlockState(at), tag);
            if (blockEntity != null) {
                level.setBlockEntity(blockEntity);
                level.getChunkSource().blockChanged(at);
            }
        } catch (RuntimeException e) {
            JesLog.debug("Couldn't put the block entity at {} in a structure edit plot", at, e);
        }
    }

    /**
     * What {@link #read} gives for a {@code state} a template placed with {@code tag}, which can leave out
     * what the game fills in, name it as an older game did, or be null. Null if the block holds no data.
     */
    static CompoundTag asPlaced(ServerLevel level, BlockPos at, BlockState state, CompoundTag tag) {
        try {
            BlockEntity blockEntity = create(level, at, state, tag);
            return blockEntity == null ? null : of(level, blockEntity);
        } catch (RuntimeException e) {
            JesLog.debug("Couldn't read the data a template has for {} in a structure edit plot", state, e);
            return null;
        }
    }

    /**
     * Whether two blocks hold the same, leaving out what the game sets by itself: the seed each placed
     * loot container gets, and the id and skin it looks up for a player head that has no skin.
     */
    public static boolean same(CompoundTag first, CompoundTag second) {
        if (first == null || second == null) {
            return first == second;
        }
        if (first.equals(second)) {
            return true;
        }
        CompoundTag one = first.copy();
        CompoundTag other = second.copy();
        one.remove("LootTableSeed");
        other.remove("LootTableSeed");
        //? if <1.21.11 {
        if (sameOwner(one, other)) {
            one.remove(OWNER);
            other.remove(OWNER);
        }
        //?}
        return one.equals(other);
    }

    //? if <1.21.11 {
    private static final String HEAD = "minecraft:skull";
    //? if >=1.21 {
    /*private static final String OWNER = "profile";
    private static final String OWNER_NAME = "name";
    private static final String OWNER_ID = "id";
    private static final String OWNER_SKIN = "properties";
    *///?} else {
    private static final String OWNER = "SkullOwner";
    private static final String OWNER_NAME = "Name";
    private static final String OWNER_ID = "Id";
    private static final String OWNER_SKIN = "Properties";
    //?}

    /**
     * Whether two player heads are of one player: by name, as a looked up name can differ in its capitals,
     * or by id where one has no name. Two with different skins aren't, whatever they're called.
     */
    private static boolean sameOwner(CompoundTag first, CompoundTag second) {
        // Another mod's block can keep something else under the same key.
        if (!HEAD.equals(Nbt.string(first, "id")) || !Nbt.hasCompound(first, OWNER) || !Nbt.hasCompound(second, OWNER)) {
            return false;
        }
        CompoundTag one = Nbt.compound(first, OWNER);
        CompoundTag other = Nbt.compound(second, OWNER);
        if (one.contains(OWNER_SKIN) && other.contains(OWNER_SKIN) && !one.get(OWNER_SKIN).equals(other.get(OWNER_SKIN))) {
            return false;
        }
        if (Nbt.hasString(one, OWNER_NAME) && Nbt.hasString(other, OWNER_NAME)) {
            return Nbt.string(one, OWNER_NAME).equalsIgnoreCase(Nbt.string(other, OWNER_NAME));
        }
        return one.contains(OWNER_ID) && Objects.equals(one.get(OWNER_ID), other.get(OWNER_ID));
    }
    //?}

    private static CompoundTag of(ServerLevel level, BlockEntity blockEntity) {
        //? if >=1.21 {
        /*CompoundTag tag = blockEntity.saveWithFullMetadata(level.registryAccess());
        *///?} else {
        CompoundTag tag = blockEntity.saveWithFullMetadata();
        //?}
        tag.remove("x");
        tag.remove("y");
        tag.remove("z");
        return tag;
    }

    /** The block entity of a {@code state} with {@code tag}'s data, a new one if that's null or empty, or null if the block has none. */
    private static BlockEntity create(ServerLevel level, BlockPos at, BlockState state, CompoundTag tag) {
        BlockEntity fresh = state.getBlock() instanceof EntityBlock block ? block.newBlockEntity(at, state) : null;
        if (fresh == null || tag == null || tag.isEmpty()) {
            return fresh;
        }
        CompoundTag data = tag.copy();
        data.putInt("x", at.getX());
        data.putInt("y", at.getY());
        data.putInt("z", at.getZ());
        if (!Nbt.hasString(data, "id")) {
            data.putString("id", String.valueOf(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(fresh.getType())));
        }
        //? if >=1.21 {
        /*return BlockEntity.loadStatic(at, state, data, level.registryAccess());
        *///?} else {
        return BlockEntity.loadStatic(at, state, data);
        //?}
    }
}
