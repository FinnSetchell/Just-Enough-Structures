package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.loot.PoolLinks;
import com.finndog.justenoughstructures.loot.ScanParts;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Outcome;
import com.finndog.justenoughstructures.overrides.PoolAliases;
import com.finndog.justenoughstructures.overrides.Standing;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

/**
 * The files that make up one structure, for the editor's list, with the structures that share each. Its
 * pools and processor lists are those the loot index's scan reached from it.
 */
public final class StructureFileList {
    private StructureFileList() {
    }

    /**
     * A file: how its edit compares with the mod's file, how it stands with the game, whether the
     * structure can have a copy of its own, and every structure that uses it, itself among them.
     */
    public record Row(Kind kind, ResourceLocation id, LootOverrides.Status status, Standing standing, boolean copyable, List<ResourceLocation> users) {
    }

    /**
     * {@code scanned} is false while the loot index hasn't read the structure's pools yet, so only the first
     * is listed. {@code names} is what the files can name that only the server knows, by the keys below.
     * It's empty when it wasn't asked for, as it's long. {@code links} says which pool leads where, for the map.
     */
    public record Files(List<Row> rows, boolean scanned, Map<String, List<ResourceLocation>> names, List<PoolLinks.Link> links) {
        public Files with(Map<String, List<ResourceLocation>> names, List<PoolLinks.Link> links) {
            return new Files(rows, scanned, names, links);
        }
    }

    /** What's between the structure and the file in the id of its own copy. */
    public static final String OWN_COPY = "/-/";
    public static final String SETS = "sets";
    public static final String POOLS = "pools";
    public static final String PROCESSORS = "processors";
    public static final String FEATURES = "features";
    public static final String PIECES = "pieces";

    /** The empty pool and processor list, which everything names to have none. They aren't a structure's to edit. */
    private static final ResourceLocation EMPTY = Ids.parse("empty");

    /** What the files can name. {@code pieces} is every piece the server's packs hold, which {@link PieceSpots#pieces} lists. */
    static Map<String, List<ResourceLocation>> names(MinecraftServer server, List<ResourceLocation> pieces) {
        return Map.of(SETS, ids(server, Registries.STRUCTURE_SET), POOLS, ids(server, Registries.TEMPLATE_POOL),
                PROCESSORS, ids(server, Registries.PROCESSOR_LIST), FEATURES, ids(server, Registries.PLACED_FEATURE), PIECES, pieces);
    }

    private static <T> List<ResourceLocation> ids(MinecraftServer server, ResourceKey<Registry<T>> key) {
        return new ArrayList<>(new TreeSet<>(server.registryAccess().registryOrThrow(key).keySet()));
    }

    /** The structure's files, without the names or links, which take longer to find. */
    public static Files of(MinecraftServer server, ResourceLocation structure) {
        ResourceManager resources = server.getResourceManager();
        JsonObject json = json(resources, structure);
        List<Row> rows = new ArrayList<>();
        rows.add(row(server, Kind.STRUCTURE, structure, Set.of(structure), false));
        for (Map.Entry<ResourceKey<StructureSet>, StructureSet> entry : server.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).entrySet()) {
            Set<ResourceLocation> members = new TreeSet<>();
            entry.getValue().structures().forEach(member -> member.structure().unwrapKey().ifPresent(key -> members.add(Ids.of(key))));
            if (members.contains(structure)) {
                rows.add(row(server, Kind.SET, Ids.of(entry.getKey()), members, false));
            }
        }
        ResourceLocation biomes = biomesOf(json);
        if (biomes != null) {
            Set<ResourceLocation> users = new TreeSet<>(Set.of(structure));
            for (Map.Entry<ResourceKey<Structure>, Structure> entry : server.registryAccess().registryOrThrow(Registries.STRUCTURE).entrySet()) {
                ResourceLocation other = Ids.of(entry.getKey());
                // As the game has it, unless it's edited: reading every structure's file takes a while with many mods.
                ResourceLocation named = StructureFiles.has(Kind.STRUCTURE, other) ? biomesOf(json(resources, other))
                        : entry.getValue().biomes().unwrapKey().map(TagKey::location).orElse(null);
                if (biomes.equals(named)) {
                    users.add(other);
                }
            }
            rows.add(row(server, Kind.BIOMES, biomes, users, true));
        }
        Map<ResourceLocation, Map<String, String>> parts = LootIndexStore.partsByStructure();
        Map<String, String> own = parts.getOrDefault(structure, Map.of());
        Set<ResourceLocation> pools = named(own, ScanParts.POOL);
        ResourceLocation start = id(json, "start_pool");
        if (start != null) {
            pools.add(start);
        }
        Set<ResourceLocation> lists = named(own, ScanParts.PROCESSORS);
        addEdited(resources, structure, pools, lists);
        pools.remove(EMPTY);
        lists.remove(EMPTY);
        Set<ResourceLocation> fallbacks = fallbacks(server, pools);
        for (ResourceLocation pool : pools) {
            rows.add(row(server, Kind.POOL, pool, users(parts, ScanParts.POOL + pool, structure), copyable(Kind.POOL, pool, json, fallbacks)));
        }
        for (ResourceLocation list : lists) {
            rows.add(row(server, Kind.PROCESSORS, list, users(parts, ScanParts.PROCESSORS + list, structure), false));
        }
        return new Files(rows, !own.isEmpty() || start == null, Map.of(), List.of());
    }

    /**
     * Adds the edited pools and processor lists that the structure's edited files name, like its own copies
     * and ones made in the editor, which the scan only finds once the world has been opened with them.
     */
    private static void addEdited(ResourceManager resources, ResourceLocation structure, Set<ResourceLocation> pools, Set<ResourceLocation> lists) {
        pools.addAll(StructureFiles.editsNamedBy(resources, Kind.STRUCTURE, structure, Kind.POOL));
        Deque<ResourceLocation> left = new ArrayDeque<>(pools);
        while (!left.isEmpty()) {
            ResourceLocation pool = left.remove();
            lists.addAll(StructureFiles.editsNamedBy(resources, Kind.POOL, pool, Kind.PROCESSORS));
            StructureFiles.editsNamedBy(resources, Kind.POOL, pool, Kind.POOL).stream().filter(pools::add).forEach(left::add);
        }
    }

    /** Every edited file, and each whose removed edit is still in use, with the structures that use it. */
    static List<Row> edited(MinecraftServer server) {
        ResourceManager resources = server.getResourceManager();
        List<Row> out = new ArrayList<>();
        Map<ResourceLocation, Map<String, String>> parts = LootIndexStore.partsByStructure();
        Map<ResourceLocation, Set<ResourceLocation>> named = new TreeMap<>();
        for (ResourceLocation structure : StructureFiles.statuses(resources, Kind.STRUCTURE).keySet()) {
            Set<ResourceLocation> pools = new TreeSet<>();
            Set<ResourceLocation> lists = new TreeSet<>();
            addEdited(resources, structure, pools, lists);
            Set<ResourceLocation> files = new TreeSet<>();
            pools.forEach(pool -> files.add(StructureFiles.file(Kind.POOL, pool)));
            lists.forEach(list -> files.add(StructureFiles.file(Kind.PROCESSORS, list)));
            StructureFiles.editsNamedBy(resources, Kind.STRUCTURE, structure, Kind.BIOMES).forEach(tag -> files.add(StructureFiles.file(Kind.BIOMES, tag)));
            named.put(structure, files);
        }
        for (Kind kind : Kind.values()) {
            Set<ResourceLocation> ids = new TreeSet<>(StructureFiles.statuses(resources, kind).keySet());
            ids.addAll(PackToolsServer.changed(kind));
            for (ResourceLocation id : ids) {
                Set<ResourceLocation> users = usersInGame(server, parts, kind, id);
                named.forEach((structure, files) -> {
                    if (files.contains(StructureFiles.file(kind, id))) {
                        users.add(structure);
                    }
                });
                Row row = row(server, kind, id, users, false);
                if (row.standing().use() != Standing.Use.NONE) {
                    out.add(row);
                }
            }
        }
        return out;
    }

    /** The structures that use a file as the game has them now. */
    private static Set<ResourceLocation> usersInGame(MinecraftServer server, Map<ResourceLocation, Map<String, String>> parts, Kind kind, ResourceLocation id) {
        Set<ResourceLocation> users = new TreeSet<>();
        switch (kind) {
            case STRUCTURE -> users.add(id);
            case SET -> {
                StructureSet set = Regs.value(server.registryAccess().registryOrThrow(Registries.STRUCTURE_SET), id);
                if (set != null) {
                    set.structures().forEach(member -> member.structure().unwrapKey().ifPresent(key -> users.add(Ids.of(key))));
                }
            }
            case BIOMES -> server.registryAccess().registryOrThrow(Registries.STRUCTURE).entrySet().forEach(entry -> {
                if (entry.getValue().biomes().unwrapKey().map(TagKey::location).filter(id::equals).isPresent()) {
                    users.add(Ids.of(entry.getKey()));
                }
            });
            case POOL, PROCESSORS -> parts.forEach((structure, uses) -> {
                if (uses.containsKey((kind == Kind.POOL ? ScanParts.POOL : ScanParts.PROCESSORS) + id)) {
                    users.add(structure);
                }
            });
        }
        return users;
    }

    private static Row row(MinecraftServer server, Kind kind, ResourceLocation id, Set<ResourceLocation> users, boolean copyable) {
        LootOverrides.Status status = StructureFiles.has(kind, id) ? StructureFiles.view(server.getResourceManager(), kind, id).status() : LootOverrides.Status.NONE;
        return new Row(kind, id, status, StructureFiles.standing(server.getResourceManager(), kind, id), users.size() > 1 && copyable, List.copyOf(users));
    }

    private static Set<ResourceLocation> named(Map<String, String> parts, String prefix) {
        Set<ResourceLocation> out = new TreeSet<>();
        for (String part : parts.keySet()) {
            ResourceLocation id = part.startsWith(prefix) ? ResourceLocation.tryParse(part.substring(prefix.length())) : null;
            if (id != null) {
                out.add(id);
            }
        }
        return out;
    }

    private static Set<ResourceLocation> users(Map<ResourceLocation, Map<String, String>> parts, String part, ResourceLocation structure) {
        Set<ResourceLocation> out = new TreeSet<>(Set.of(structure));
        parts.forEach((other, uses) -> {
            if (uses.containsKey(part)) {
                out.add(other);
            }
        });
        return out;
    }

    // ------------------------------------------------------------------ a copy for one structure

    /**
     * Whether a structure can be given its own copy of a file it shares: its biomes and its first pool,
     * which it names itself, and from 1.21 any other pool, which it can give another name to. A pool's
     * processors are named by the pool, and its place in a set isn't a file of its own. A pool another
     * falls back on can't be, as the game looks for that one by its own name.
     */
    private static boolean copyable(Kind kind, ResourceLocation id, JsonObject structure, Set<ResourceLocation> fallbacks) {
        if (structure == null) {
            return false;
        }
        if (kind == Kind.BIOMES) {
            return true;
        }
        if (kind != Kind.POOL || fallbacks.contains(id)) {
            return false;
        }
        return id.equals(id(structure, "start_pool")) || canAlias(structure) && !PoolAliases.names(structure, id);
    }

    /** The pools some pools fall back on. */
    private static Set<ResourceLocation> fallbacks(MinecraftServer server, Set<ResourceLocation> pools) {
        Registry<StructureTemplatePool> registry = server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        Set<ResourceLocation> out = new TreeSet<>();
        for (ResourceLocation id : pools) {
            StructureTemplatePool pool = Regs.value(registry, id);
            if (pool != null) {
                pool.getFallback().unwrapKey().ifPresent(key -> out.add(Ids.of(key)));
            }
        }
        return out;
    }

    /** Only the game's own jigsaw structures are known to use aliases; another mod's kind may ignore them. */
    private static boolean canAlias(JsonObject structure) {
        //? if >=1.21 {
        /*return Ids.parse("jigsaw").equals(id(structure, "type"));
        *///?} else {
        return false;
        //?}
    }

    /** Where the structure's own copy of a file goes. */
    public static ResourceLocation copyId(ResourceLocation structure, ResourceLocation file) {
        return Ids.of(file.getNamespace(), "jes/" + structure.getNamespace() + "/" + structure.getPath() + OWN_COPY + file.getPath());
    }

    /** The same, with the copy as the shared file is now. */
    public static Component copy(MinecraftServer server, ResourceLocation structure, Kind kind, ResourceLocation id) {
        return copy(server, structure, kind, id, StructureFiles.view(server.getResourceManager(), kind, id).current());
    }

    /**
     * Gives a structure its own copy of a file it shares, holding {@code contents}, and has the structure use
     * that instead. The shared one isn't changed.
     */
    public static Component copy(MinecraftServer server, ResourceLocation structure, Kind kind, ResourceLocation id, String contents) {
        ResourceManager resources = server.getResourceManager();
        JsonObject json = json(resources, structure);
        Set<ResourceLocation> fallbacks = kind != Kind.POOL ? Set.of()
                : fallbacks(server, named(LootIndexStore.partsByStructure().getOrDefault(structure, Map.of()), ScanParts.POOL));
        if (!copyable(kind, id, json, fallbacks) || contents == null) {
            return Component.translatable("screen.justenoughstructures.files.cant_copy");
        }
        ResourceLocation copy = copyId(structure, id);
        if (kind == Kind.BIOMES) {
            json.addProperty("biomes", "#" + copy);
        } else {
            if (id.equals(id(json, "start_pool"))) {
                json.addProperty("start_pool", copy.toString());
            }
            // The first pool too, as pieces further on can lead back to it.
            if (canAlias(json) && !PoolAliases.names(json, id)) {
                PoolAliases.add(json, id, copy);
            }
        }
        // The copy first, as the structure can't name it before it's there.
        // One left from before that nothing uses any more is moved aside and made afresh, as what's asked for is the file as it is now.
        String old = StructureFiles.has(kind, copy) ? StructureFiles.view(resources, kind, copy).current() : null;
        // One still named stays as it is, unless what's asked for has changes of its own.
        boolean made = old == null || StructureFiles.editNaming(resources, kind, copy) == null
                || !sameJson(contents, StructureFiles.view(resources, kind, id).current());
        if (made) {
            if (StructureFiles.has(kind, copy)) {
                Outcome moved = StructureFiles.undoSave(kind, copy);
                if (!moved.done()) {
                    return moved.message();
                }
            }
            Outcome copied = StructureFiles.save(resources, kind, copy, contents);
            if (!copied.done()) {
                if (old != null) {
                    StructureFiles.save(resources, kind, copy, old);
                }
                return copied.message();
            }
        }
        Outcome pointed = StructureFiles.save(resources, Kind.STRUCTURE, structure, json.toString());
        if (!pointed.done()) {
            if (made && old == null) {
                StructureFiles.undoSave(kind, copy);
            } else if (made) {
                StructureFiles.save(resources, kind, copy, old);
            }
            return pointed.message();
        }
        return Component.translatable("screen.justenoughstructures.files.copied");
    }

    private static boolean sameJson(String one, String other) {
        try {
            return other != null && JsonParser.parseString(one).equals(JsonParser.parseString(other));
        } catch (JsonParseException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ the structure's own file

    /** The structure's file as it's saved, edit and all, or null if it can't be read. */
    private static JsonObject json(ResourceManager resources, ResourceLocation structure) {
        String text = StructureFiles.view(resources, Kind.STRUCTURE, structure).current();
        try {
            return text != null && JsonParser.parseString(text) instanceof JsonObject object ? object : null;
        } catch (JsonParseException e) {
            return null;
        }
    }

    private static ResourceLocation id(JsonObject json, String key) {
        return json != null && json.get(key) instanceof JsonPrimitive value ? ResourceLocation.tryParse(value.getAsString()) : null;
    }

    /** The tag of biomes a structure names, or null if it lists its biomes itself. */
    private static ResourceLocation biomesOf(JsonObject json) {
        return json != null && json.get("biomes") instanceof JsonPrimitive value && value.getAsString().startsWith("#")
                ? ResourceLocation.tryParse(value.getAsString().substring(1)) : null;
    }
}
