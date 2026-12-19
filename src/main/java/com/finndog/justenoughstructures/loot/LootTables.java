package com.finndog.justenoughstructures.loot;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.WorldgenJson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
//? if >=1.21 {
/*import com.mojang.serialization.JsonOps;
import net.minecraft.resources.RegistryOps;
*///?} else {
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.level.storage.loot.LootDataType;
//?}
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;

/**
 * Loot tables as the game has them loaded, read without rolling them: the items and the kinds of potion
 * and book each can give, and a hash that changes when what it gives can. Each is read from the table
 * written out as JSON, whose shape differs between the game's versions.
 */
public final class LootTables {
    /** The game's functions that turn a plain book into an enchanted one. */
    private static final List<String> ENCHANTING = List.of("enchant_randomly", "enchant_with_levels", "set_enchantments");
    /** The hash of a table that can't be written out, or that nests one: it may have changed or not. */
    private static final String UNKNOWN = "?";
    private static volatile Set<ResourceLocation> failingForTests = Set.of();

    private LootTables() {
    }

    /**
     * Every item the server's chest loot tables can give: the tables of the chest type, and any in a
     * chests folder. More than structures place, as it doesn't need the index. Recipe viewers show a
     * waiting row on these items while the index is built. Empty if the tables can't be listed.
     */
    public static Set<ResourceLocation> chestItems(MinecraftServer server) {
        try {
            return JesLog.quietly(() -> {
                Set<ResourceLocation> out = new TreeSet<>();
                for (ResourceLocation id : tableIds(server)) {
                    if (id.getPath().startsWith("chests/") || LootRolls.table(server, id).getParamSet() == LootContextParamSets.CHEST) {
                        out.addAll(itemsIn(server, id, new HashSet<>()));
                    }
                }
                RemovedItems.dropFrom(out);
                return out;
            });
        } catch (RuntimeException | LinkageError e) {
            JesLog.warnOnce("loot-chest-items", "Couldn't list the items chest loot can give, so recipe viewers won't show them: {}", e.toString());
            JesLog.debug("Couldn't list the items chest loot can give", e);
            return Set.of();
        }
    }

    /** Every loot table the server has loaded. */
    public static List<ResourceLocation> tableIds(MinecraftServer server) {
        //? if >=1.21.11 {
        /*return server.reloadableRegistries().lookup().lookupOrThrow(Registries.LOOT_TABLE).listElementIds().map(Ids::of).toList();
        *///?} else if >=1.21 {
        /*return List.copyOf(server.reloadableRegistries().getKeys(Registries.LOOT_TABLE));
        *///?} else {
        return List.copyOf(server.getLootData().getKeys(LootDataType.TABLE));
        //?}
    }

    /**
     * Every item a table can ever give, found by reading the table instead of rolling it. What loot
     * modifiers add only shows when it's rolled.
     */
    public static Set<ResourceLocation> itemsIn(MinecraftServer server, ResourceLocation tableId, Set<ResourceLocation> seen) {
        Set<ResourceLocation> out = new TreeSet<>();
        if (!seen.add(tableId)) {
            return out;
        }
        try {
            JsonElement json = json(server, tableId);
            if (json != null) {
                eachObject(json, object -> addItems(server, object, out, seen));
            }
        } catch (RuntimeException e) {
            JesLog.warnOnce("loot-table-unreadable", "Couldn't read the loot table {}, so its items aren't listed. Any more tables like it go to the debug log: {}",
                    tableId, e.toString());
            JesLog.debug("Couldn't read loot table {}", tableId, e);
        }
        return out;
    }

    /**
     * The potions and named enchanted books a table can give ({@link ItemKinds}), by item, read from the
     * table and the tables it rolls in turn: each potion a set_potion, or its data, gives a potion,
     * splash or lingering potion or tipped arrow, and each enchantment a book is given by name. Read for
     * the recipe viewers, which list each potion and book on its own, so a looked-up one finds its
     * structures. A book with any random enchantment names none, and is left as a plain book: a lookup
     * of one enchantment would list every such structure, each at about 1% (Finn, 20 November 2026).
     * What loot modifiers add only shows when a table is rolled, and isn't here.
     */
    public static Map<ResourceLocation, Set<String>> kindsIn(MinecraftServer server, ResourceLocation tableId) {
        Map<ResourceLocation, Set<String>> out = new TreeMap<>();
        try {
            Set<ResourceLocation> seen = new HashSet<>();
            seen.add(tableId);
            JsonElement json = json(server, tableId);
            if (json instanceof JsonObject table) {
                kinds(server, LootFormat.forEditing(table), List.of(), out, seen);
            }
        } catch (RuntimeException e) {
            JesLog.debug("Couldn't read which potions and books loot table {} gives", tableId, e);
        }
        return out;
    }

    /** Whether an alternatives, group or sequence entry's functions run on what its children give, as from 26.3. */
    //? if >=26.3 {
    /*private static final boolean GROUPS_RUN_FUNCTIONS = true;
    *///?} else {
    private static final boolean GROUPS_RUN_FUNCTIONS = false;
    //?}

    /** A table's kinds, with {@code outer} the functions of what rolled it, which run after its own. */
    private static void kinds(MinecraftServer server, JsonObject table, List<JsonObject> outer, Map<ResourceLocation, Set<String>> out,
                              Set<ResourceLocation> seen) {
        List<JsonObject> tableFunctions = withFunctions(outer, table);
        for (JsonElement pool : list(table.get("pools"))) {
            if (pool instanceof JsonObject p) {
                List<JsonObject> functions = withFunctions(tableFunctions, p);
                for (JsonElement entry : list(p.get("entries"))) {
                    entryKinds(server, entry, functions, out, seen);
                }
            }
        }
    }

    private static void entryKinds(MinecraftServer server, JsonElement json, List<JsonObject> outer, Map<ResourceLocation, Set<String>> out,
                                   Set<ResourceLocation> seen) {
        if (!(json instanceof JsonObject entry)) {
            return;
        }
        ResourceLocation type = idAt(entry, "type");
        String kind = type == null ? "" : type.getPath();
        List<JsonObject> functions = withFunctions(outer, entry);
        switch (kind) {
            case "item" -> {
                ResourceLocation name = idAt(entry, "name");
                if (name != null) {
                    itemKinds(server, name, functions, out);
                }
            }
            case "loot_table" -> {
                // A table within a table is its id, under value from 1.20.5 and name before, or the table itself.
                if (entry.get("value") instanceof JsonObject inline) {
                    kinds(server, inline, functions, out, seen);
                    return;
                }
                ResourceLocation name = entry.has("value") ? idAt(entry, "value") : idAt(entry, "name");
                if (name != null && seen.add(name) && json(server, name) instanceof JsonObject nested) {
                    kinds(server, LootFormat.forEditing(nested), functions, out, seen);
                }
            }
            // From 26.3 their own functions run on what their children give; before, they have none.
            case "alternatives", "group", "sequence" -> list(entry.get("children"))
                    .forEach(child -> entryKinds(server, child, GROUPS_RUN_FUNCTIONS ? functions : outer, out, seen));
            default -> {
            }
        }
    }

    /** The potions or named books an item entry gives, through the functions that run on it. */
    private static void itemKinds(MinecraftServer server, ResourceLocation name, List<JsonObject> functions, Map<ResourceLocation, Set<String>> out) {
        Item item = Regs.value(BuiltInRegistries.ITEM, name);
        boolean potion = ItemKinds.carriesPotion(item);
        boolean book = item == Items.BOOK || item == Items.ENCHANTED_BOOK;
        if (!potion && !book) {
            return;
        }
        Set<String> kinds = new TreeSet<>();
        for (JsonObject function : functions) {
            ResourceLocation kind = idAt(function, "function");
            if (kind == null || !kind.getNamespace().equals("minecraft")) {
                continue;
            }
            switch (kind.getPath()) {
                case "set_potion" -> {
                    ResourceLocation id = idAt(function, "id");
                    if (potion && id != null) {
                        kinds.add(ItemKinds.POTION + id);
                    }
                }
                //? if >=1.21 {
                /*case "set_components" -> {
                    // A potion given as data: its contents are the potion's id, or have it under potion.
                    if (potion && function.get("components") instanceof JsonObject components) {
                        JsonElement contents = components.get("minecraft:potion_contents");
                        ResourceLocation id = contents == null ? null : contents.isJsonPrimitive() ? ResourceLocation.tryParse(contents.getAsString())
                                : contents instanceof JsonObject object ? idAt(object, "potion") : null;
                        if (id != null) {
                            kinds.add(ItemKinds.POTION + id);
                        }
                    }
                }
                *///?} else {
                case "set_nbt" -> {
                    // A potion given as NBT: its Potion tag.
                    if (potion && function.has("tag") && function.get("tag").isJsonPrimitive()) {
                        try {
                            CompoundTag tag = TagParser.parseTag(function.get("tag").getAsString());
                            ResourceLocation id = tag.contains("Potion") ? ResourceLocation.tryParse(tag.getString("Potion")) : null;
                            if (id != null) {
                                kinds.add(ItemKinds.POTION + id);
                            }
                        } catch (CommandSyntaxException e) {
                            JesLog.debug("Couldn't read the NBT a loot table gives a potion", e);
                        }
                    }
                }
                //?}
                case "enchant_randomly", "set_enchantments" -> {
                    if (book) {
                        named(function).forEach(id -> kinds.add(ItemKinds.ENCHANTMENT + id));
                    }
                }
                default -> {
                }
            }
        }
        if (!kinds.isEmpty()) {
            // A book given an enchantment comes out an enchanted book.
            out.computeIfAbsent(book ? BuiltInRegistries.ITEM.getKey(Items.ENCHANTED_BOOK) : name, id -> new TreeSet<>()).addAll(kinds);
        }
    }

    /** The most enchantments a random one is picked from for its book to count as named, like trial chambers' Breach or Density. */
    private static final int MOST_NAMED = 8;

    /**
     * The enchantments set_enchantments or enchant_randomly names: set_enchantments' own, and the ones
     * enchant_randomly picks from when it lists a few by id. None when it picks from a tag or from
     * every enchantment.
     */
    private static Set<ResourceLocation> named(JsonObject function) {
        Set<ResourceLocation> out = new TreeSet<>();
        if (function.get("enchantments") instanceof JsonObject given) {
            // set_enchantments: each enchantment with its level.
            given.keySet().forEach(id -> {
                ResourceLocation parsed = ResourceLocation.tryParse(id);
                if (parsed != null) {
                    out.add(parsed);
                }
            });
            return out;
        }
        // enchant_randomly: its options from 1.21, a list of enchantments before.
        JsonElement options = function.has("options") ? function.get("options") : function.get("enchantments");
        List<JsonElement> listed = list(options);
        if (listed.isEmpty() || listed.size() > MOST_NAMED) {
            return out;
        }
        for (JsonElement option : listed) {
            String id = option.isJsonPrimitive() ? option.getAsString() : "#";
            ResourceLocation parsed = id.startsWith("#") ? null : ResourceLocation.tryParse(id);
            if (parsed == null) {
                return Set.of();
            }
            out.add(parsed);
        }
        return out;
    }

    /** The holder's own functions followed by {@code outer}, as its own run first. */
    private static List<JsonObject> withFunctions(List<JsonObject> outer, JsonObject holder) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement function : list(holder.get("functions"))) {
            if (function instanceof JsonObject f) {
                out.add(f);
            }
        }
        out.addAll(outer);
        return out;
    }

    /** One element as a list of it, a list as itself, nothing as none. */
    private static List<JsonElement> list(JsonElement json) {
        if (json == null) {
            return List.of();
        }
        List<JsonElement> out = new ArrayList<>();
        if (json instanceof JsonArray array) {
            array.forEach(out::add);
        } else {
            out.add(json);
        }
        return out;
    }

    /**
     * Each of these tables with its hash as it's loaded now ({@link #tableHash}). Writing a table out is
     * the slow part of a hash, so a check of the saved index does it once per table here and hands the
     * result to {@link LootIndex#of} and {@link StructureScan#unrolled}.
     */
    public static Map<ResourceLocation, String> hashes(MinecraftServer server, Set<ResourceLocation> tables) {
        return JesLog.quietly(() -> {
            Map<ResourceLocation, String> out = new TreeMap<>();
            // Shared, so a table nested in many is written out once.
            Map<ResourceLocation, String> done = new HashMap<>();
            for (ResourceLocation table : tables) {
                out.put(table, tableHash(server, table, done, new HashSet<>()));
            }
            return out;
        });
    }

    /**
     * A hash of the loaded table, which its rolls are kept under, so they're made again once it
     * changes: whether they still hold is for {@link #sameTable} to say. Empty for a table that's missing.
     *
     * <p>The game writes some of a table's maps out in an order that changes from one start to the
     * next, like set_enchantments' enchantments (keyed by object identity on 1.20.1, and copied with
     * Map.copyOf, whose order is salted at each start, on 1.21), so the hash is of the table with
     * every object's keys in order ({@link #hashOf}). Known limit: copy_state keeps its block
     * properties in a set, written out as an array in the set's order, which can also change between
     * starts. It needs a block state, so chest loot, which the index rolls, doesn't use it.
     *
     * <p>A table names the tables it nests and the item tags it gives without what's in them, so what
     * they hold now goes into the hash as well: each nested table's own hash and each tag's items. A
     * table that pulls in neither hashes as the table alone.
     */
    public static String tableHash(MinecraftServer server, ResourceLocation tableId) {
        return tableHash(server, tableId, new HashMap<>(), new HashSet<>());
    }

    /**
     * Whether a table hashed as {@code now} is the one rolls were kept of under the hash {@code kept}. Never
     * for a table that can't be written out, so that one is rolled again at each start.
     */
    public static boolean sameTable(String kept, String now) {
        return kept.equals(now) && !now.equals(UNKNOWN);
    }

    /** {@link #tableHash}, with the hashes worked out so far in {@code done}, and the tables being hashed, which a loop leads back to, in {@code open}. */
    private static String tableHash(MinecraftServer server, ResourceLocation tableId, Map<ResourceLocation, String> done, Set<ResourceLocation> open) {
        String known = done.get(tableId);
        if (known != null) {
            return known;
        }
        String hash;
        try {
            JsonElement json = json(server, tableId);
            if (json == null) {
                hash = "";
            } else {
                open.add(tableId);
                StringBuilder pulledIn = new StringBuilder();
                eachObject(json, object -> addPulledIn(server, object, pulledIn, done, open));
                open.remove(tableId);
                hash = pulledIn.isEmpty() ? hashOf(json) : WorldgenJson.hash(hashOf(json) + pulledIn);
            }
        } catch (RuntimeException e) {
            hash = UNKNOWN;
        }
        done.put(tableId, hash);
        return hash;
    }

    /**
     * Hands {@code each} every object in a table, at any depth, in the order they're written, each before
     * those within it: those of a table given whole within a table too.
     */
    private static void eachObject(JsonElement json, Consumer<JsonObject> each) {
        if (json instanceof JsonArray array) {
            array.forEach(element -> eachObject(element, each));
        } else if (json instanceof JsonObject object) {
            each.accept(object);
            for (Map.Entry<String, JsonElement> field : object.entrySet()) {
                eachObject(field.getValue(), each);
            }
        }
    }

    /** If this is an entry for a nested table or an item tag, adds what that holds now to {@code out}. */
    private static void addPulledIn(MinecraftServer server, JsonObject object, StringBuilder out, Map<ResourceLocation, String> done,
                                    Set<ResourceLocation> open) {
        String type = typeOf(object);
        ResourceLocation name = named(object, type);
        if (name != null && isNestedTable(type)) {
            // A table within itself is named alone, as the game won't roll it.
            String nested = open.contains(name) ? "" : tableHash(server, name, done, open);
            if (nested.equals(UNKNOWN)) {
                throw new IllegalStateException("The nested loot table " + name + " can't be written out");
            }
            out.append("|table ").append(name).append('=').append(nested);
        } else if (name != null && isTag(type)) {
            out.append("|tag ").append(name).append('=');
            new TreeSet<>(tagItems(name)).forEach(item -> out.append(item).append(','));
        }
    }

    private static String typeOf(JsonObject object) {
        return object.has("type") && object.get("type").isJsonPrimitive() ? object.get("type").getAsString() : "";
    }

    private static boolean isNestedTable(String type) {
        return type.equals("minecraft:loot_table") || type.equals("loot_table");
    }

    private static boolean isTag(String type) {
        return type.equals("minecraft:tag") || type.equals("tag");
    }

    /**
     * What an entry names, in any build's shape: an item entry's item, a nested table's id, or a tag
     * entry's tag. From 1.20.5 a nested table is under value, as its id or the table itself, and from
     * 26.3 a tag entry's tag is under items, with a "#". Null for none, or for a table given whole.
     */
    private static ResourceLocation named(JsonObject object, String type) {
        ResourceLocation name = idAt(object, "name");
        if (name == null && isNestedTable(type)) {
            name = idAt(object, "value");
        }
        if (name == null && isTag(type) && object.has("items")) {
            JsonElement items = object.get("items");
            for (JsonElement item : items instanceof JsonArray list ? list : List.of(items)) {
                String id = item.isJsonPrimitive() ? item.getAsString() : "";
                if (id.startsWith("#")) {
                    return ResourceLocation.tryParse(id.substring(1));
                }
            }
        }
        return name;
    }

    /** The items in an item tag as it's loaded now. */
    private static List<ResourceLocation> tagItems(ResourceLocation tag) {
        List<ResourceLocation> out = new ArrayList<>();
        for (Holder<Item> item : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, tag))) {
            item.unwrapKey().ifPresent(key -> out.add(Ids.of(key)));
        }
        return out;
    }

    /**
     * A hash of a loot table written out as JSON, the same whatever order its objects' keys are in.
     * Arrays keep their order, which means something in a loot table: alternatives and sequences
     * pick in order, and functions run in order.
     */
    public static String hashOf(JsonElement json) {
        return WorldgenJson.hash(WorldgenJson.canonical(json));
    }

    /** The loaded table written out as JSON, or null if there's no such table. */
    static JsonElement json(MinecraftServer server, ResourceLocation tableId) {
        LootTable table = LootRolls.table(server, tableId);
        if (table == LootTable.EMPTY) {
            return null;
        }
        if (failingForTests.contains(tableId)) {
            throw new IllegalStateException("broken for the test");
        }
        //? if >=1.21 {
        /*return LootTable.DIRECT_CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, server.registryAccess()), table).getOrThrow();
        *///?} else {
        return LootDataType.TABLE.parser().toJsonTree(table);
        //?}
    }

    /** Makes these tables fail as they're written out, as some mods' do, or none if empty. Test hook. */
    public static void failWritingOut(Set<ResourceLocation> tables) {
        failingForTests = Set.copyOf(tables);
    }

    /** If this is an entry, adds what it gives to {@code out}: its item, its tag's items, or what the table it names gives. */
    private static void addItems(MinecraftServer server, JsonObject object, Set<ResourceLocation> out, Set<ResourceLocation> seen) {
        String type = typeOf(object);
        // A table given whole within a table has no name here, and its own entries come after it.
        ResourceLocation name = named(object, type);
        // From 26.3 a tag entry's items without a "#" are items, and there can be a list of those.
        if (idAt(object, "name") == null && isTag(type) && object.has("items")) {
            JsonElement items = object.get("items");
            for (JsonElement item : items instanceof JsonArray list ? list : List.of(items)) {
                String id = item.isJsonPrimitive() ? item.getAsString() : "";
                ResourceLocation parsed = id.startsWith("#") ? null : ResourceLocation.tryParse(id);
                if (parsed != null) {
                    out.add(parsed);
                }
            }
        }
        if (name != null) {
            switch (type) {
                case "minecraft:item", "item" -> {
                    // From 26.3 an entry's functions are its modifier.
                    JsonElement functions = object.has("functions") ? object.get("functions") : object.get("modifier");
                    String text = functions == null ? "" : functions.toString();
                    // Whether every item the entry gives is turned into the other one listed here.
                    boolean turned = false;
                    if (name.equals(Ids.parse("book")) && text.contains("enchant")) {
                        out.add(Ids.parse("enchanted_book"));
                        turned = alwaysRuns(functions, ENCHANTING);
                    }
                    //? if <26.3 {
                    // An exploration map turns a plain map into a filled one. From 26.3 it draws on the entry's own item.
                    if (name.equals(Ids.parse("map")) && text.contains("exploration_map")) {
                        out.add(Ids.parse("filled_map"));
                        turned = alwaysRuns(functions, List.of("exploration_map"));
                    }
                    //?}
                    if (!turned) {
                        out.add(name);
                    }
                }
                case "minecraft:tag", "tag" -> out.addAll(tagItems(name));
                case "minecraft:loot_table", "loot_table" -> out.addAll(itemsIn(server, name, seen));
                default -> {
                }
            }
        }
    }

    /**
     * Whether one of an entry's functions is one of the game's own of these kinds and has no
     * condition, so every item the entry gives goes through it.
     */
    private static boolean alwaysRuns(JsonElement functions, List<String> kinds) {
        if (functions == null) {
            return false;
        }
        for (JsonElement function : functions instanceof JsonArray list ? list : List.of(functions)) {
            if (!(function instanceof JsonObject f)) {
                continue;
            }
            // From 26.3 a function's kind is its type, and it has one condition rather than a list.
            JsonElement conditions = f.has("conditions") ? f.get("conditions") : f.get("condition");
            ResourceLocation kind = idAt(f, f.has("function") ? "function" : "type");
            if ((conditions == null || conditions instanceof JsonArray none && none.isEmpty())
                    && kind != null && kind.getNamespace().equals("minecraft") && kinds.contains(kind.getPath())) {
                return true;
            }
        }
        return false;
    }

    private static ResourceLocation idAt(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? ResourceLocation.tryParse(object.get(key).getAsString()) : null;
    }
}
