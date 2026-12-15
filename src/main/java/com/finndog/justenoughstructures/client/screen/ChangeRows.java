package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.server.PlacedStructure;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The rows of the Your changes list: the changes grouped by the block that was there, the block
 * there now, and whether a save keeps them. Kept on its own, without client classes, so game tests
 * can check it.
 */
public final class ChangeRows {
    private ChangeRows() {
    }

    /** Changes that read the same in the list: from one block to another, for the same reason. */
    public record Row(Block before, Block after, PlacedStructure.Kind kind, List<PlacedStructure.Listed> changes) {
        /** Whether a save keeps these. Those it leaves out are shown in orange. */
        public boolean kept() {
            return kind == PlacedStructure.Kind.IN_PIECE;
        }
    }

    /** Kept rows first, then those a save leaves out, each with the most changes first. */
    public static List<Row> of(List<PlacedStructure.Listed> listed) {
        record Key(Block before, Block after, PlacedStructure.Kind kind) {
        }
        Map<Key, List<PlacedStructure.Listed>> grouped = new LinkedHashMap<>();
        for (PlacedStructure.Listed change : listed) {
            grouped.computeIfAbsent(new Key(block(change.before()), block(change.after()), change.kind()), k -> new ArrayList<>()).add(change);
        }
        List<Row> rows = new ArrayList<>();
        grouped.forEach((key, changes) -> rows.add(new Row(key.before(), key.after(), key.kind(), List.copyOf(changes))));
        rows.sort(Comparator.comparing((Row row) -> !row.kept()).thenComparing(row -> -row.changes().size()));
        return rows;
    }

    private static Block block(BlockState state) {
        return state == null ? Blocks.AIR : state.getBlock();
    }

    /** How many changes a save keeps. */
    public static int kept(List<Row> rows) {
        return rows.stream().filter(Row::kept).mapToInt(row -> row.changes().size()).sum();
    }
}
