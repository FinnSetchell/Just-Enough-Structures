package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Threads;
import com.finndog.justenoughstructures.capture.LoadedPieces;
import com.finndog.justenoughstructures.loot.PoolLinks;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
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

    private static final ExecutorService READERS = Threads.fixed("Just Enough Structures piece spots",
            Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 2)), Thread.MIN_PRIORITY);

    private PieceSpots() {
    }

    /**
     * Reads the spots in each structure's pieces, each piece once, on a few threads at the lowest
     * priority, as the loot index reads pieces. In a pack with a few thousand pieces, one at a time
     * took over half a minute in a big modpack.
     */
    public static CompletableFuture<Spots> read(MinecraftServer server, Map<ResourceLocation, Set<ResourceLocation>> piecesByStructure) {
        ResourceManager resources = server.getResourceManager();
        Map<ResourceLocation, CompletableFuture<List<Spot>>> reading = new HashMap<>();
        for (Set<ResourceLocation> its : piecesByStructure.values()) {
            for (ResourceLocation piece : its) {
                reading.computeIfAbsent(piece, id -> CompletableFuture.supplyAsync(() -> LoadedPieces.during(server, () -> spotsIn(server, resources, id)), READERS));
            }
        }
        return CompletableFuture.allOf(reading.values().toArray(CompletableFuture[]::new)).thenApply(done -> {
            Map<ResourceLocation, List<Spot>> pieces = new TreeMap<>();
            reading.forEach((id, spots) -> {
                if (!spots.join().isEmpty()) {
                    pieces.put(id, spots.join());
                }
            });
            Map<ResourceLocation, List<ResourceLocation>> structures = new TreeMap<>();
            piecesByStructure.forEach((structure, its) -> {
                List<ResourceLocation> withSpots = new TreeSet<>(its).stream().filter(pieces::containsKey).toList();
                if (!withSpots.isEmpty()) {
                    structures.put(structure, withSpots);
                }
            });
            return new Spots(true, structures, pieces);
        });
    }

    /** Which of some pools lead where, read as the spots are. */
    static CompletableFuture<List<PoolLinks.Link>> links(MinecraftServer server, Set<ResourceLocation> pools) {
        return CompletableFuture.supplyAsync(() -> PoolLinks.of(server, pools), READERS);
    }

    /** Every piece the server's packs hold, by id. Looking takes a while with many mods. */
    static CompletableFuture<List<ResourceLocation>> pieces(MinecraftServer server) {
        return CompletableFuture.supplyAsync(() -> new ArrayList<>(new TreeSet<>(server.getStructureManager().listTemplates().toList())), READERS);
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
