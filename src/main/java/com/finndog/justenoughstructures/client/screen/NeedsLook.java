package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.StructureFileList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.resources.ResourceLocation;

/**
 * What Pack tools' Overview lists as needing a look: each structure with saved changes that no longer
 * fit its pieces, each loot table the mod changed under an edit, and each edited file the game leaves out. Kept apart from the screen, with
 * no client classes, so game tests can check it.
 */
public final class NeedsLook {
    /**
     * A structure with changes that don't fit, or, with {@code structure} null, a piece no structure
     * uses now, like one its mod removed. {@code misfits} are its pieces' changes that don't fit, in
     * piece order; {@code fit} how many of its pieces' other changes still do.
     */
    public record Entry(ResourceLocation structure, ResourceLocation piece, List<Misfits.Misfit> misfits, int fit) {
    }

    private NeedsLook() {
    }

    /** The structures and lone pieces with changes that don't fit, structures first, each in id order. */
    public static List<Entry> structures(PackToolsState state) {
        Map<ResourceLocation, List<Misfits.Misfit>> byPiece = new TreeMap<>();
        state.misfits().forEach(misfit -> byPiece.computeIfAbsent(misfit.template(), piece -> new ArrayList<>()).add(misfit));
        if (byPiece.isEmpty()) {
            return List.of();
        }
        // A piece used by several structures, as village houses are, counts under each.
        Map<ResourceLocation, Set<ResourceLocation>> pieces = new TreeMap<>();
        state.pieceStructures().forEach((piece, structures) -> structures.forEach(structure ->
                pieces.computeIfAbsent(structure, id -> new TreeSet<>()).add(piece)));
        Map<ResourceLocation, Integer> saved = saved(state);
        List<Entry> out = new ArrayList<>();
        Set<ResourceLocation> placed = new HashSet<>();
        pieces.forEach((structure, used) -> {
            List<Misfits.Misfit> misfits = new ArrayList<>();
            int changes = 0;
            for (ResourceLocation piece : used) {
                misfits.addAll(byPiece.getOrDefault(piece, List.of()));
                changes += saved.getOrDefault(piece, 0);
            }
            if (!misfits.isEmpty()) {
                misfits.forEach(misfit -> placed.add(misfit.template()));
                out.add(new Entry(structure, null, List.copyOf(misfits), Math.max(0, changes - misfits.size())));
            }
        });
        byPiece.forEach((piece, misfits) -> {
            if (!placed.contains(piece)) {
                out.add(new Entry(null, piece, List.copyOf(misfits), Math.max(0, saved.getOrDefault(piece, 0) - misfits.size())));
            }
        });
        return out;
    }

    /** The loot tables the mod changed under an edit, or that no longer load, in id order. */
    public static List<ResourceLocation> tables(PackToolsState state) {
        List<ResourceLocation> out = new ArrayList<>();
        state.overrides().forEach((table, status) -> {
            if (status == LootOverrides.Status.ORIGINAL_CHANGED || status == LootOverrides.Status.BROKEN) {
                out.add(table);
            }
        });
        out.sort(null);
        return out;
    }

    /** The structure files whose edit the game leaves out. */
    public static List<StructureFileList.Row> files(PackToolsState state) {
        return state.files().stream().filter(file -> file.standing().isLeftOut()).toList();
    }

    /**
     * The other edited structure files, by the structure they're listed under: the first that uses each,
     * so that each is there once. One that none uses is under its own name.
     */
    public static Map<ResourceLocation, List<StructureFileList.Row>> edited(PackToolsState state) {
        Map<ResourceLocation, List<StructureFileList.Row>> out = new TreeMap<>();
        for (StructureFileList.Row file : state.files()) {
            if (!file.standing().isLeftOut()) {
                out.computeIfAbsent(file.users().isEmpty() ? file.id() : file.users().get(0), id -> new ArrayList<>()).add(file);
            }
        }
        return out;
    }

    /** How many things need a look, as the top bar says. */
    public static int count(PackToolsState state) {
        return structures(state).size() + tables(state).size() + files(state).size();
    }

    /** How many changes are saved to each piece, of every kind. */
    private static Map<ResourceLocation, Integer> saved(PackToolsState state) {
        Map<ResourceLocation, Integer> out = new HashMap<>();
        state.blocks().forEach(patch -> out.merge(patch.template(), 1, Integer::sum));
        state.mobs().forEach(patch -> out.merge(patch.template(), 1, Integer::sum));
        state.patches().forEach(patch -> out.merge(patch.template(), 1, Integer::sum));
        state.spawners().forEach(patch -> out.merge(patch.template(), 1, Integer::sum));
        return out;
    }
}
