package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.capture.SandboxTerrain;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

/** Makes a preview of loose blocks, as the screens that show changes have them, rather than of a captured structure. */
final class PreviewBlocks {
    private PreviewBlocks() {
    }

    /**
     * A view of these blocks, keyed by {@link BlockPos#asLong}, in the box {@code size} big from {@code origin},
     * with their block entities' data where there's some. It's drawn on land, as a structure is.
     */
    static SnapshotView view(ResourceLocation id, ClientLevel level, BlockPos origin, Vec3i size, Long2ObjectMap<BlockState> states,
                             Long2ObjectMap<CompoundTag> data) {
        return view(id, level, origin, size, states, data, List.of());
    }

    /** The same, with these mobs in it, each with its id and its place from {@code origin} as Pos. */
    static SnapshotView view(ResourceLocation id, ClientLevel level, BlockPos origin, Vec3i size, Long2ObjectMap<BlockState> states,
                             Long2ObjectMap<CompoundTag> data, List<CompoundTag> mobs) {
        List<BlockState> palette = new ArrayList<>();
        Object2IntOpenHashMap<BlockState> paletteIndex = new Object2IntOpenHashMap<>();
        int[] positions = new int[states.size()];
        int[] indices = new int[states.size()];
        List<CompoundTag> blockEntities = new ArrayList<>();
        int i = 0;
        for (Long2ObjectMap.Entry<BlockState> entry : states.long2ObjectEntrySet()) {
            BlockPos at = BlockPos.of(entry.getLongKey());
            BlockState state = entry.getValue();
            int index = paletteIndex.getOrDefault(state, -1);
            if (index < 0) {
                index = palette.size();
                palette.add(state);
                paletteIndex.put(state, index);
            }
            int x = at.getX() - origin.getX(), y = at.getY() - origin.getY(), z = at.getZ() - origin.getZ();
            positions[i] = StructureSnapshot.pack(x, y, z);
            indices[i++] = index;
            CompoundTag tag = data.get(entry.getLongKey());
            if (tag != null && state.hasBlockEntity()) {
                CompoundTag local = tag.copy();
                local.putInt("x", x);
                local.putInt("y", y);
                local.putInt("z", z);
                blockEntities.add(local);
            }
        }
        StructureSnapshot snapshot = new StructureSnapshot(id, 0, SandboxTerrain.LAND, origin, size, palette, positions, indices, blockEntities, mobs, 1);
        SnapshotView view = new SnapshotView(snapshot);
        view.createRenderables(level);
        return view;
    }
}
