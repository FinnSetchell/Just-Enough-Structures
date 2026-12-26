package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.loot.PoolLinks;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Outcome;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;

/**
 * The files that make up one structure, for the editor's list, with the structures that share each. Its
 * pools and processor lists are those the loot index's scan reached from it.
 */
public final class StructureFileList {
    private StructureFileList() {
    }

    /**
     * A file: how its edit stands, whether that waits for the world to be opened again, whether the
     * structure can have a copy of its own, and every structure that uses it, itself among them.
     */
    public record Row(Kind kind, ResourceLocation id, LootOverrides.Status status, boolean reopen, boolean copyable, List<ResourceLocation> users) {
    }

    /**
     * {@code scanned} is false while the loot index hasn't read the structure's pools yet, so only the first
     * is listed. {@code names} is what the files can name that only the server knows, by the keys below.
     * {@code links} says which pool leads where, for the map, and is only worked out when it's asked for.
     */
    public record Files(List<Row> rows, boolean scanned, Map<String, List<ResourceLocation>> names, List<PoolLinks.Link> links) {
    }

    public static final String SETS = "sets";
    public static final String POOLS = "pools";
    public static final String PROCESSORS = "processors";
    public static final String FEATURES = "features";
    public static final String PIECES = "pieces";

    /** Every piece the server's packs hold, and the resources they were listed from: looking takes a while with many mods. */
    private static List<ResourceLocation> pieces = List.of();
    private static WeakReference<ResourceManager> piecesFrom = new WeakReference<>(null);

    private static Map<String, List<ResourceLocation>> names(MinecraftServer server) {
        ResourceManager resources = server.getResourceManager();
        if (piecesFrom.get() != resources) {
            pieces = new ArrayList<>(new TreeSet<>(server.getStructureManager().listTemplates().toList()));
            piecesFrom = new WeakReference<>(resources);
        }
        return Map.of(SETS, ids(server, Registries.STRUCTURE_SET), POOLS, ids(server, Registries.TEMPLATE_POOL),
                PROCESSORS, ids(server, Registries.PROCESSOR_LIST), FEATURES, ids(server, Registries.PLACED_FEATURE), PIECES, pieces);
    }

    private static <T> List<ResourceLocation> ids(MinecraftServer server, ResourceKey<Registry<T>> key) {
        return new ArrayList<>(new TreeSet<>(server.registryAccess().registryOrThrow(key).keySet()));
    }

    public static Files of(MinecraftServer server, ResourceLocation structure) {
        return of(server, structure, false);
    }

    public static Files of(MinecraftServer server, ResourceLocation structure, boolean links) {
        ResourceManager resources = server.getResourceManager();
        JsonObject json = json(resources, structure);
        List<Row> rows = new ArrayList<>();
        rows.add(row(server, Kind.STRUCTURE, structure, json, Set.of(structure)));
        for (Map.Entry<ResourceKey<StructureSet>, StructureSet> entry : server.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).entrySet()) {
            Set<ResourceLocation> members = new TreeSet<>();
            entry.getValue().structures().forEach(member -> member.structure().unwrapKey().ifPresent(key -> members.add(Ids.of(key))));
            if (members.contains(structure)) {
                rows.add(row(server, Kind.SET, Ids.of(entry.getKey()), json, members));
            }
        }
        ResourceLocation biomes = biomesOf(json);
        if (biomes != null) {
            Set<ResourceLocation> users = new TreeSet<>(Set.of(structure));
            for (ResourceLocation other : structures(server).keySet()) {
                if (biomes.equals(biomesOf(json(resources, other)))) {
                    users.add(other);
                }
            }
            rows.add(row(server, Kind.BIOMES, biomes, json, users));
        }
        Map<ResourceLocation, Map<String, String>> parts = LootIndexStore.partsByStructure();
        Map<String, String> own = parts.getOrDefault(structure, Map.of());
        Set<ResourceLocation> pools = named(own, "pool:");
        ResourceLocation start = id(json, "start_pool");
        if (start != null) {
            pools.add(start);
        }
        pools.addAll(aliasTargets(json));
        for (ResourceLocation pool : pools) {
            rows.add(row(server, Kind.POOL, pool, json, users(parts, "pool:" + pool, structure)));
        }
        for (ResourceLocation list : named(own, "processors:")) {
            rows.add(row(server, Kind.PROCESSORS, list, json, users(parts, "processors:" + list, structure)));
        }
        return new Files(rows, !own.isEmpty() || start == null, names(server), links ? PoolLinks.of(server, pools) : List.of());
    }

    private static Row row(MinecraftServer server, Kind kind, ResourceLocation id, JsonObject structure, Set<ResourceLocation> users) {
        LootOverrides.Status status = StructureFiles.has(kind, id) ? StructureFiles.view(server.getResourceManager(), kind, id).status() : LootOverrides.Status.NONE;
        return new Row(kind, id, status, PackToolsServer.waitsForReopening(kind, id), users.size() > 1 && copyable(kind, id, structure), List.copyOf(users));
    }

    private static Registry<Structure> structures(MinecraftServer server) {
        return server.registryAccess().registryOrThrow(Registries.STRUCTURE);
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
     * processors are named by the pool, and its place in a set isn't a file of its own.
     */
    private static boolean copyable(Kind kind, ResourceLocation id, JsonObject structure) {
        if (structure == null) {
            return false;
        }
        if (kind == Kind.BIOMES) {
            return true;
        }
        if (kind != Kind.POOL) {
            return false;
        }
        return id.equals(id(structure, "start_pool")) || canAlias(structure) && !aliased(structure, id);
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
        return Ids.of(file.getNamespace(), "jes/" + structure.getNamespace() + "/" + structure.getPath() + "/" + file.getPath());
    }

    /** Gives a structure its own copy of a file it shares, and has the structure use that instead. The shared one isn't changed. */
    public static Component copy(MinecraftServer server, ResourceLocation structure, Kind kind, ResourceLocation id) {
        ResourceManager resources = server.getResourceManager();
        JsonObject json = json(resources, structure);
        LootOverrides.View shared = StructureFiles.view(resources, kind, id);
        if (!copyable(kind, id, json) || shared.current() == null) {
            return Component.translatable("screen.justenoughstructures.files.cant_copy");
        }
        ResourceLocation copy = copyId(structure, id);
        if (kind == Kind.BIOMES) {
            json.addProperty("biomes", "#" + copy);
        } else if (id.equals(id(json, "start_pool"))) {
            json.addProperty("start_pool", copy.toString());
        } else {
            JsonArray aliases = json.get("pool_aliases") instanceof JsonArray there ? there : new JsonArray();
            JsonObject alias = new JsonObject();
            alias.addProperty("type", "minecraft:direct");
            alias.addProperty("alias", id.toString());
            alias.addProperty("target", copy.toString());
            aliases.add(alias);
            json.add("pool_aliases", aliases);
        }
        // The copy first, as the structure can't name it before it's there.
        boolean there = StructureFiles.has(kind, copy);
        if (!there) {
            Outcome copied = StructureFiles.save(resources, kind, copy, shared.current());
            if (!copied.done()) {
                return copied.message();
            }
        }
        Outcome pointed = StructureFiles.save(resources, Kind.STRUCTURE, structure, json.toString());
        if (!pointed.done()) {
            if (!there) {
                StructureFiles.remove(kind, copy);
            }
            return pointed.message();
        }
        return Component.translatable("screen.justenoughstructures.files.copied");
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
        return json != null && json.get(key) instanceof JsonElement value && value.isJsonPrimitive() ? ResourceLocation.tryParse(value.getAsString()) : null;
    }

    /** The tag of biomes a structure names, or null if it lists its biomes itself. */
    private static ResourceLocation biomesOf(JsonObject json) {
        return json != null && json.get("biomes") instanceof JsonElement value && value.isJsonPrimitive() && value.getAsString().startsWith("#")
                ? ResourceLocation.tryParse(value.getAsString().substring(1)) : null;
    }

    private static boolean aliased(JsonObject json, ResourceLocation pool) {
        return json.get("pool_aliases") instanceof JsonArray aliases && aliases.toString().contains("\"" + pool + "\"");
    }

    /** The structure's own copies of pools, which the scan only finds once the world has been opened with them. */
    private static Set<ResourceLocation> aliasTargets(JsonObject json) {
        Set<ResourceLocation> out = new TreeSet<>();
        if (json != null && json.get("pool_aliases") instanceof JsonArray aliases) {
            for (JsonElement alias : aliases) {
                ResourceLocation target = alias instanceof JsonObject object ? id(object, "target") : null;
                if (target != null && StructureFiles.has(Kind.POOL, target)) {
                    out.add(target);
                }
            }
        }
        return out;
    }
}
