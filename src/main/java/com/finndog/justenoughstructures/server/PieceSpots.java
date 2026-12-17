package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.capture.LoadedPieces;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * The containers with a loot table and the spawners in every structure's pieces, for Pack tools to
 * list the ones nobody has changed when a search finds them. Read from the pieces when a Pack tools
 * user first asks, rather than kept with the loot index's scan, as only Pack tools needs them. A
 * piece is read as it's loaded now, so a spot that has been changed shows its change; Pack tools
 * lists those among the changed ones instead.
 */
public final class PieceSpots {
    /**
     * A container or spawner in a piece.
     *
     * @param pos     where it is in the piece
     * @param block   its block
     * @param spawner whether it's a spawner, else a container
     * @param what    a container's loot table, or a spawner's mob ("" for none)
     * @param others  how many other mobs a spawner makes as well
     */
    public record Spot(BlockPos pos, ResourceLocation block, boolean spawner, String what, int others) {
    }

    /**
     * The spots, by structure.
     *
     * @param ready      false when the loot index hasn't found which pieces each structure has yet
     * @param structures each structure's pieces that have a spot, of those that have any
     * @param pieces     the spots in each of those pieces
     */
    public record Spots(boolean ready, Map<ResourceLocation, List<ResourceLocation>> structures, Map<ResourceLocation, List<Spot>> pieces) {
        public static final Spots NOT_YET = new Spots(false, Map.of(), Map.of());
        public static final Spots NONE = new Spots(true, Map.of(), Map.of());
    }

    private PieceSpots() {
    }

    /** Reads the spots in each structure's pieces, each piece once. Off the server thread: it loads pieces, as the scan does. */
    public static Spots read(MinecraftServer server, Map<ResourceLocation, Set<ResourceLocation>> piecesByStructure) {
        ResourceManager resources = server.getResourceManager();
        Map<ResourceLocation, List<Spot>> pieces = new HashMap<>();
        Map<ResourceLocation, List<ResourceLocation>> structures = new TreeMap<>();
        for (Map.Entry<ResourceLocation, Set<ResourceLocation>> structure : piecesByStructure.entrySet()) {
            List<ResourceLocation> withSpots = new ArrayList<>();
            for (ResourceLocation piece : new TreeSet<>(structure.getValue())) {
                if (!pieces.computeIfAbsent(piece, id -> LoadedPieces.during(server, () -> spotsIn(server, resources, id))).isEmpty()) {
                    withSpots.add(piece);
                }
            }
            if (!withSpots.isEmpty()) {
                structures.put(structure.getKey(), withSpots);
            }
        }
        pieces.values().removeIf(List::isEmpty);
        return new Spots(true, structures, new TreeMap<>(pieces));
    }

    /** The spots in one piece's first palette, which is the one changes are made to; none if it can't be read. */
    private static List<Spot> spotsIn(MinecraftServer server, ResourceManager resources, ResourceLocation id) {
        List<Spot> out = new ArrayList<>();
        try {
            StructureTemplate template = server.getStructureManager().get(id).orElse(null);
            List<StructureTemplate.Palette> palettes = template == null ? List.of() : ((StructureTemplateAccessor) template).justenoughstructures$palettes();
            if (palettes.isEmpty()) {
                return out;
            }
            for (StructureTemplate.StructureBlockInfo info : palettes.get(0).blocks()) {
                if (SpawnerPatches.isSpawner(info)) {
                    String mob = SpawnerPatches.mobOf(info, resources);
                    out.add(new Spot(info.pos(), SpawnerPatches.blockOf(info), true, mob == null ? "" : mob, SpawnerPatches.othersOf(info, resources)));
                } else if (ContainerPatches.hasTable(info)) {
                    out.add(new Spot(info.pos(), SpawnerPatches.blockOf(info), false, ContainerPatches.tableOf(info), 0));
                }
            }
        } catch (RuntimeException e) {
            JesLog.debug("Couldn't read the containers and spawners in structure piece {}", id, e);
        }
        return out;
    }
}
