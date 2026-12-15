package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.server.PlacedStructure;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The rows of the Your changes list: the changes grouped by the piece they're in, then by the block
 * that was there, the block there now, and whether a save keeps them. Kept on its own, without client classes, so game tests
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

    /**
     * The changes in one piece, by template and palette, or in none ({@code template} null): those
     * outside every piece or in a piece the structure's code built.
     */
    public record Group(ResourceLocation template, int palette, List<Row> rows) {
        /** Whether these are in a piece, whose template the preview can show. */
        public boolean inPiece() {
            return template != null;
        }
    }

    /** The rows grouped by the piece they're in, the pieces in id and palette order, then the changes in no piece. */
    public static List<Group> groups(List<PlacedStructure.Listed> listed) {
        record Piece(ResourceLocation template, int palette) {
        }
        Map<Piece, List<PlacedStructure.Listed>> byPiece = new TreeMap<>(Comparator.comparing((Piece piece) -> piece.template().toString())
                .thenComparingInt(Piece::palette));
        List<PlacedStructure.Listed> loose = new ArrayList<>();
        for (PlacedStructure.Listed change : listed) {
            if (change.spot() == null) {
                loose.add(change);
            } else {
                byPiece.computeIfAbsent(new Piece(change.spot().template(), change.spot().palette()), piece -> new ArrayList<>()).add(change);
            }
        }
        List<Group> groups = new ArrayList<>();
        byPiece.forEach((piece, changes) -> groups.add(new Group(piece.template(), piece.palette(), of(changes))));
        if (!loose.isEmpty()) {
            groups.add(new Group(null, -1, of(loose)));
        }
        return groups;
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

    /** How many changes a save keeps, of all the groups'. */
    public static int keptInGroups(List<Group> groups) {
        return groups.stream().mapToInt(group -> kept(group.rows())).sum();
    }
}
