package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.overrides.Standing;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * Everything Pack tools shows about a server: its rules, each loot table edited, each container,
 * spawner, block and mob changed, each change that no longer fits its piece, what's written about
 * each structure, and what's waiting for a /reload.
 *
 * @param settings   the server's rules, as server.json5 has them
 * @param pending    edits saved since the last /reload, as {@link #tableKey}, {@link #chestKey}, {@link #spawnerKey}, {@link #blockKey} and {@link #mobKey}
 * @param overrides  each loot table with an override, and how it stands
 * @param patches    each container pointed at another loot table, used or not
 * @param spawners   each spawner given another mob, used or not
 * @param blocks     each block changed in a piece, used or not
 * @param mobs       each mob added to a piece or taken out of it, used or not
 * @param misfits    each change in use that doesn't fit its piece as the piece is now
 * @param pieceStructures for each changed piece, the structures that use it, as the last scan found them
 * @param structures what's written about each structure that has anything, and whether Pack tools wrote it
 * @param hidden     the structures players can't see, which the browser's list leaves out
 * @param tables     every loot table the server has
 * @param names      other ids only the server has, for the loot table editor to list: {@link #STRUCTURES},
 *                   {@link #STRUCTURE_TAGS}, {@link #PREDICATES}, {@link #ITEM_MODIFIERS} and, from 26.1, {@link #CLOCKS}
 * @param files      each structure file edited, or whose removed edit is still in use, how it stands, and the structures that use it
 * @param scanned    whether every structure's pools have been read, so a pool or processor list with no structure is used by none
 */
public record PackToolsState(ServerConfig.Settings settings, Set<String> pending, Map<ResourceLocation, LootOverrides.Status> overrides,
                             List<ContainerPatches.Patch> patches, List<SpawnerPatches.Patch> spawners, List<BlockPatches.Patch> blocks,
                             List<MobPatches.Patch> mobs, List<Misfits.Misfit> misfits, Map<ResourceLocation, List<ResourceLocation>> pieceStructures,
                             Map<ResourceLocation, Written> structures,
                             List<StructureCatalog.Entry> hidden, List<ResourceLocation> tables, Map<String, List<ResourceLocation>> names, List<StructureFileList.Row> files,
                             boolean scanned) {
    public static final String STRUCTURES = "structures";
    public static final String STRUCTURE_TAGS = "structure_tags";
    public static final String PREDICATES = "predicates";
    public static final String ITEM_MODIFIERS = "item_modifiers";
    public static final String CLOCKS = "clocks";

    /** What's written about a structure, and whether it's in the JES pack rather than from its mod. */
    public record Written(StructureInfo info, boolean fromPack) {
    }

    public static String tableKey(ResourceLocation table) {
        return "table:" + table;
    }

    public static String fileKey(StructureFiles.Kind kind, ResourceLocation id) {
        return kind.key() + ":" + id;
    }

    public static String chestKey(ResourceLocation template, BlockPos pos) {
        return "chest:" + template + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    public static String spawnerKey(ResourceLocation template, BlockPos pos) {
        return "spawner:" + template + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    public static String blockKey(ResourceLocation template, int palette, BlockPos pos) {
        return "block:" + template + "#" + palette + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    public static String mobKey(ResourceLocation template, ResourceLocation type, double x, double y, double z) {
        return "mob:" + template + "@" + type + "@" + String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f", x, y, z);
    }

    /** How many changes are waiting for a /reload. */
    public int waiting() {
        return pending.size();
    }

    /** How many structure files wait for the world to be opened again. One that waits for a /reload first counts as that. */
    public int waitingToReopen() {
        return (int) files.stream().filter(file -> file.standing().use() == Standing.Use.AFTER_REOPEN).count();
    }

    /** Whether a structure may use this file though none is known to yet, as only reading every structure's pools tells. */
    public boolean mayBeUsed(StructureFileList.Row file) {
        return !scanned && file.users().isEmpty() && (file.kind() == StructureFiles.Kind.POOL || file.kind() == StructureFiles.Kind.PROCESSORS);
    }

    public StructureInfo info(ResourceLocation structure) {
        Written written = structures.get(structure);
        return written == null ? StructureInfo.NONE : written.info();
    }
}
