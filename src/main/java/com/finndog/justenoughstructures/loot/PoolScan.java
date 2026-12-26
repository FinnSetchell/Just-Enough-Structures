package com.finndog.justenoughstructures.loot;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.WorldgenJson;
import com.finndog.justenoughstructures.capture.LoadedPieces;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Finds the loot tables a jigsaw structure can place by reading its template pools instead of
 * generating it: every piece in every pool it can reach, the chests and minecarts saved in those
 * pieces, and loot added by their processors. That covers rare pieces a few test generations
 * would miss. Structures build their pools in different ways, so it reads each structure's and
 * pool's codec output instead of their classes, which covers modded jigsaw types too. It also finds
 * the items those pieces place themselves (see {@link PlacedItems}).
 * Loot that structure code sets as it generates still needs a real generation to find.
 */
final class PoolScan {
    private record Pool(Set<ResourceLocation> tables, Set<ResourceLocation> pools, Set<ResourceLocation> templates, Set<ResourceLocation> items,
                        Set<ResourceLocation> processorLists) {
    }

    /**
     * The loot tables a structure's pieces can hold, the templates those pieces are, and the items they
     * place, and the pools and processor lists that took it there.
     */
    record Reach(Set<ResourceLocation> tables, Set<ResourceLocation> templates, Set<ResourceLocation> items,
                 Set<ResourceLocation> pools, Set<ResourceLocation> processorLists) {
    }

    private final MinecraftServer server;
    private final DynamicOps<JsonElement> ops;
    // Pieces are read on several threads at once (readPieces); pools and processor lists on one.
    private final Map<ResourceLocation, Pool> pools = new HashMap<>();
    private final Map<ResourceLocation, Pool> templates = new ConcurrentHashMap<>();
    private final Map<ResourceLocation, Set<ResourceLocation>> processorLists = new HashMap<>();

    PoolScan(MinecraftServer server) {
        this.server = server;
        this.ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
    }

    /**
     * Reads every piece the game's template pools name, on {@code readers} at once, so the scans after
     * find them read. Loading pieces is nearly all of the time reading the pools takes, half a minute
     * on one thread in a big modpack. Only the pieces go to the readers, as the game's own worldgen
     * threads load pieces side by side; the pools are read here. Pieces only other pieces' jigsaw
     * blocks lead to are read later, by the scans.
     */
    void readPieces(Executor readers, BooleanSupplier cancelled) {
        Set<ResourceLocation> locations = new LinkedHashSet<>();
        for (StructureTemplatePool pool : server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL)) {
            try {
                JsonElement json = WorldgenJson.encode(StructureTemplatePool.DIRECT_CODEC, ops, pool);
                if (json != null) {
                    strings(json, "location", locations::add);
                }
            } catch (RuntimeException | LinkageError e) {
                // Left to the scans, which read the pool again and leave out a structure it fails for.
            }
        }
        List<CompletableFuture<Void>> reading = new ArrayList<>();
        for (ResourceLocation location : locations) {
            // Each on its own, so the pieces it loads can be let go as soon as it's read (LoadedPieces).
            reading.add(CompletableFuture.runAsync(() -> {
                if (!cancelled.getAsBoolean()) {
                    JesLog.quietly(() -> LoadedPieces.during(server, () -> template(location)));
                }
            }, readers));
        }
        reading.forEach(CompletableFuture::join);
    }

    /** The loot tables the structure's pieces can hold and its templates, or null if it isn't built from template pools. */
    Reach scan(Structure structure) {
        JsonElement json = WorldgenJson.encode(Structure.DIRECT_CODEC, ops, structure);
        if (json == null) {
            return null;
        }
        Set<ResourceLocation> starts = new HashSet<>();
        strings(json, "start_pool", starts::add);
        if (starts.isEmpty()) {
            return null;
        }
        // Jigsaw blocks can name a pool alias instead of a pool, which the structure binds to one of
        // the pools it lists each time it's generated, as the trial chambers pick their spawner rooms.
        // Every pool an alias can stand for is followed.
        aliasTargets(json, starts::add);
        Set<ResourceLocation> tables = new HashSet<>();
        Set<ResourceLocation> templates = new HashSet<>();
        Set<ResourceLocation> items = new HashSet<>();
        Set<ResourceLocation> lists = new HashSet<>();
        Set<ResourceLocation> seen = new HashSet<>();
        Deque<ResourceLocation> queue = new ArrayDeque<>(starts);
        while (!queue.isEmpty()) {
            ResourceLocation id = queue.pop();
            if (!seen.add(id)) {
                continue;
            }
            Pool pool = pool(id);
            tables.addAll(pool.tables());
            templates.addAll(pool.templates());
            items.addAll(pool.items());
            lists.addAll(pool.processorLists());
            queue.addAll(pool.pools());
        }
        return new Reach(tables, templates, items, seen, lists);
    }

    /** The pools one pool leads to: its fallback, and those its pieces' jigsaw blocks name. */
    Set<ResourceLocation> poolsFrom(ResourceLocation id) {
        return pool(id).pools();
    }

    /** The processor lists one pool's pieces use. */
    Set<ResourceLocation> processorsOf(ResourceLocation id) {
        return pool(id).processorLists();
    }

    private Pool pool(ResourceLocation id) {
        Pool cached = pools.get(id);
        if (cached != null) {
            return cached;
        }
        Set<ResourceLocation> tables = new HashSet<>();
        Set<ResourceLocation> next = new HashSet<>();
        Set<ResourceLocation> locations = new HashSet<>();
        Set<ResourceLocation> items = new HashSet<>();
        Set<ResourceLocation> lists = new HashSet<>();
        Registry<StructureTemplatePool> registry = server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        StructureTemplatePool pool = Regs.value(registry, id);
        JsonElement json = pool == null ? null : WorldgenJson.encode(StructureTemplatePool.DIRECT_CODEC, ops, pool);
        if (json != null) {
            strings(json, "fallback", next::add);
            strings(json, "loot_table", tables::add);
            strings(json, "processors", list -> {
                lists.add(list);
                tables.addAll(processorList(list));
            });
            strings(json, "location", locations::add);
            for (ResourceLocation location : locations) {
                Pool template = template(location);
                tables.addAll(template.tables());
                next.addAll(template.pools());
                items.addAll(template.items());
            }
        }
        next.remove(Ids.parse("empty"));
        Pool result = new Pool(tables, next, locations, items, lists);
        pools.put(id, result);
        return result;
    }

    /** Loot tables in a saved piece's blocks and entities, the pools its jigsaw blocks lead to, and the items it places. */
    private Pool template(ResourceLocation id) {
        Pool cached = templates.get(id);
        if (cached != null) {
            return cached;
        }
        Set<ResourceLocation> tables = new HashSet<>();
        Set<ResourceLocation> next = new HashSet<>();
        Set<ResourceLocation> items = new HashSet<>();
        try {
            // Recorded as loaded by JES (see LoadedPieces), as the scan reads every piece any pool names.
            StructureTemplate template = LoadedPieces.during(server, () -> server.getStructureManager().get(id).orElse(null));
            if (template != null) {
                // Only block and entity NBT can name a table or pool, so scan just those instead of
                // saving the whole piece, which would make several tags per block.
                StructureTemplateAccessor parts = (StructureTemplateAccessor) template;
                List<StructureTemplate.Palette> sets = parts.justenoughstructures$palettes();
                if (!sets.isEmpty()) {
                    for (StructureTemplate.StructureBlockInfo block : sets.get(0).blocks()) {
                        if (block.nbt() != null) {
                            nbt(block.nbt(), "nbt", tables, next);
                            PlacedItems.fromBlockEntity(block.nbt(), items);
                        }
                    }
                }
                for (StructureTemplate.StructureEntityInfo entity : parts.justenoughstructures$entities()) {
                    if (entity.nbt != null) {
                        nbt(entity.nbt, "nbt", tables, next);
                        PlacedItems.fromEntity(entity.nbt, items);
                    }
                }
            }
        } catch (RuntimeException e) {
            JesLog.debug("Couldn't read structure piece {}", id, e);
        }
        Pool result = new Pool(tables, next, Set.of(), items, Set.of());
        templates.put(id, result);
        return result;
    }

    /** Tables added by a processor list's rules, such as the archaeology loot in trail ruins. */
    private Set<ResourceLocation> processorList(ResourceLocation id) {
        return processorLists.computeIfAbsent(id, key -> {
            Set<ResourceLocation> tables = new HashSet<>();
            StructureProcessorList list = Regs.value(server.registryAccess().registryOrThrow(Registries.PROCESSOR_LIST), key);
            JsonElement json = list == null ? null : WorldgenJson.encode(StructureProcessorType.DIRECT_CODEC, ops, list);
            if (json != null) {
                strings(json, "loot_table", tables::add);
            }
            return tables;
        });
    }

    /** Tables and pools named anywhere in a piece's blocks and entities. {@code parent} is the key {@code tag} sits under. */
    private void nbt(Tag tag, String parent, Set<ResourceLocation> tables, Set<ResourceLocation> pools) {
        if (tag instanceof CompoundTag compound) {
            Set<String> keys = Nbt.keys(compound);
            if (keys.contains("normal_config") || keys.contains("ominous_config")) {
                // A trial spawner: its loot tables are in its inline configs, in named config files,
                // or absent (the game's defaults).
                TrialSpawners.lootOf(compound, server.getResourceManager()).forEach(table -> add(table, tables::add));
            }
            for (String key : keys) {
                Tag value = compound.get(key);
                if (value instanceof StringTag string) {
                    // A container's table, a vault's (in its config), and what a trial spawner drops
                    // when beaten. Mobs' equipment tables aren't loot.
                    if (key.equals("LootTable") || key.equals("loot_table") && parent.equals("config")
                            || key.equals("data") && parent.equals("loot_tables_to_eject")) {
                        add(Nbt.value(string), tables::add);
                    } else if (key.equals("pool")) {
                        add(Nbt.value(string), pools::add);
                    }
                } else {
                    nbt(value, key, tables, pools);
                }
            }
        } else if (tag instanceof ListTag list) {
            for (Tag element : list) {
                nbt(element, parent, tables, pools);
            }
        }
    }

    /** The pools a structure's pool aliases can stand for, wherever its JSON lists them. */
    private void aliasTargets(JsonElement json, Consumer<ResourceLocation> out) {
        if (json instanceof JsonArray array) {
            array.forEach(e -> aliasTargets(e, out));
        } else if (json instanceof JsonObject object) {
            for (Map.Entry<String, JsonElement> e : object.entrySet()) {
                if (e.getKey().equals("pool_aliases")) {
                    poolsNamed(e.getValue(), out);
                } else {
                    aliasTargets(e.getValue(), out);
                }
            }
        }
    }

    /**
     * Every pool, or tag of pools, named anywhere in some aliases. The game's own alias types name their
     * pools as "target" or "data", but other mods' types have keys of their own: Lithostitched replaces the
     * trial chambers' aliases with ones that name tags of pools, and whose own list of the pools they can
     * stand for is empty. The aliases' own names and types aren't pools, so they're left out.
     */
    private void poolsNamed(JsonElement json, Consumer<ResourceLocation> out) {
        if (json instanceof JsonArray array) {
            array.forEach(e -> poolsNamed(e, out));
        } else if (json instanceof JsonObject object) {
            object.entrySet().forEach(e -> poolsNamed(e.getValue(), out));
        } else if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()) {
            Registry<StructureTemplatePool> registry = server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
            String value = json.getAsString();
            ResourceLocation id = ResourceLocation.tryParse(value.startsWith("#") ? value.substring(1) : value);
            if (id == null) {
                return;
            }
            if (value.startsWith("#")) {
                Regs.tag(registry, TagKey.create(Registries.TEMPLATE_POOL, id))
                        .ifPresent(pools -> pools.forEach(pool -> pool.unwrapKey().ifPresent(key -> out.accept(Ids.of(key)))));
            } else if (Regs.value(registry, id) != null) {
                out.accept(id);
            }
        }
    }

    /** Every string value under the given key anywhere in the JSON, read as an id. */
    private static void strings(JsonElement json, String key, Consumer<ResourceLocation> out) {
        if (json instanceof JsonArray array) {
            array.forEach(e -> strings(e, key, out));
        } else if (json instanceof JsonObject object) {
            for (Map.Entry<String, JsonElement> e : object.entrySet()) {
                if (e.getKey().equals(key) && e.getValue().isJsonPrimitive()) {
                    add(e.getValue().getAsString(), out);
                } else {
                    strings(e.getValue(), key, out);
                }
            }
        }
    }

    private static void add(String value, Consumer<ResourceLocation> out) {
        ResourceLocation id = ResourceLocation.tryParse(value);
        if (id != null && !value.isEmpty()) {
            out.accept(id);
        }
    }
}
