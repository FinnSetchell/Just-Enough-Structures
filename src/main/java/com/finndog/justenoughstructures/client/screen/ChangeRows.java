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

    /** Mobs of one type added to a piece, or taken out of it. A save keeps them all. */
    public record MobRow(ResourceLocation type, boolean added, List<PlacedStructure.ListedMob> mobs) {
    }

    /**
     * The changes in one piece, by template and palette, or in none ({@code template} null): those
     * outside every piece or in a piece the structure's code built. Mobs are only ever in a piece.
     */
    public record Group(ResourceLocation template, int palette, List<Row> rows, List<MobRow> mobs) {
        /** Whether these are in a piece, whose template the preview can show. */
        public boolean inPiece() {
            return template != null;
        }
    }

    /** The rows grouped by the piece they're in, the pieces in id and palette order, then the changes in no piece. */
    public static List<Group> groups(List<PlacedStructure.Listed> listed) {
        return groups(listed, List.of());
    }

    /** The same, with the mobs added or taken out under the piece they're in, after its blocks. */
    public static List<Group> groups(List<PlacedStructure.Listed> listed, List<PlacedStructure.ListedMob> mobs) {
        record Piece(ResourceLocation template, int palette) {
        }
        record InPiece(List<PlacedStructure.Listed> blocks, List<PlacedStructure.ListedMob> mobs) {
        }
        Map<Piece, InPiece> byPiece = new TreeMap<>(Comparator.comparing((Piece piece) -> piece.template().toString())
                .thenComparingInt(Piece::palette));
        List<PlacedStructure.Listed> loose = new ArrayList<>();
        for (PlacedStructure.Listed change : listed) {
            if (change.spot() == null) {
                loose.add(change);
            } else {
                byPiece.computeIfAbsent(new Piece(change.spot().template(), change.spot().palette()), piece -> new InPiece(new ArrayList<>(), new ArrayList<>()))
                        .blocks().add(change);
            }
        }
        for (PlacedStructure.ListedMob mob : mobs) {
            byPiece.computeIfAbsent(new Piece(mob.template(), mob.palette()), piece -> new InPiece(new ArrayList<>(), new ArrayList<>())).mobs().add(mob);
        }
        List<Group> groups = new ArrayList<>();
        byPiece.forEach((piece, changes) -> groups.add(new Group(piece.template(), piece.palette(), of(changes.blocks()), mobRows(changes.mobs()))));
        if (!loose.isEmpty()) {
            groups.add(new Group(null, -1, of(loose), List.of()));
        }
        return groups;
    }

    /** Mobs by type, those added first, then the most first. */
    public static List<MobRow> mobRows(List<PlacedStructure.ListedMob> mobs) {
        record Key(ResourceLocation type, boolean added) {
        }
        Map<Key, List<PlacedStructure.ListedMob>> grouped = new LinkedHashMap<>();
        for (PlacedStructure.ListedMob mob : mobs) {
            grouped.computeIfAbsent(new Key(mob.type(), mob.added()), k -> new ArrayList<>()).add(mob);
        }
        List<MobRow> rows = new ArrayList<>();
        grouped.forEach((key, kept) -> rows.add(new MobRow(key.type(), key.added(), List.copyOf(kept))));
        rows.sort(Comparator.comparing((MobRow row) -> !row.added()).thenComparing(row -> -row.mobs().size()));
        return rows;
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

    /** How many changes a save keeps, of all the groups', mobs too. */
    public static int keptInGroups(List<Group> groups) {
        return groups.stream().mapToInt(group -> kept(group.rows()) + group.mobs().stream().mapToInt(row -> row.mobs().size()).sum()).sum();
    }
}
