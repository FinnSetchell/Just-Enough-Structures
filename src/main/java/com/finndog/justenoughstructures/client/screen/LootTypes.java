package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Ids;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Every entry, function and condition type a loot table can use, read from the game's registries
 * so mods' types are included, and the starting JSON for a new one of each. Public for the game
 * tests, which check every new one loads.
 */
public final class LootTypes {
    /**
     * Loot table types for this game version, which decide what a table can read when rolled. Written
     * out per version: 1.20.1's first, as chests and mobs are most common, then later additions.
     */
    public static final List<String> TABLE_TYPES = tableTypes();

    private static List<String> tableTypes() {
        List<String> out = new ArrayList<>(List.of("minecraft:chest", "minecraft:archaeology", "minecraft:generic", "minecraft:entity",
                "minecraft:block", "minecraft:fishing", "minecraft:gift", "minecraft:barter", "minecraft:command", "minecraft:selector",
                "minecraft:advancement_reward", "minecraft:advancement_entity", "minecraft:advancement_location"));
        //? if >=1.21 {
        /*// Added by 1.21: vaults, shearing, mob equipment, and the contexts enchantment effects read.
        out.addAll(List.of("minecraft:vault", "minecraft:shearing", "minecraft:equipment", "minecraft:block_use", "minecraft:hit_block",
                "minecraft:enchanted_damage", "minecraft:enchanted_entity", "minecraft:enchanted_item", "minecraft:enchanted_location"));
        *///?}
        //? if >=1.21.11 {
        /*out.addAll(List.of("minecraft:block_interact", "minecraft:entity_interact"));
        *///?}
        //? if >=26.3 {
        /*// 26.3 removed the villager trade type and added these.
        out.addAll(List.of("minecraft:container_process", "minecraft:command_slot_source", "minecraft:command_compute_default",
                "minecraft:command_compute_entity", "minecraft:command_compute_position"));
        *///?} else if >=26.1 {
        /*out.add("minecraft:villager_trade");
        *///?}
        //? if >=26.4 {
        /*// 26.4 split the command type in two.
        out.remove("minecraft:command");
        out.addAll(List.of("minecraft:command_predicate", "minecraft:command_modifier"));
        *///?}
        out.add("minecraft:empty");
        return List.copyOf(out);
    }

    /**
     * Where a loot table entry names its table. From 1.20.5 that's "value", which can also hold a
     * whole table written out in place; before, it was "name", as an item entry's item still is.
     */
    //? if >=1.21 {
    /*public static final String TABLE_KEY = "value";
    *///?} else {
    public static final String TABLE_KEY = "name";
    //?}

    /**
     * Where a tag entry names its tag, and what a tag has in front of it there. 26.3 made it a set
     * of items under "items", so a tag takes a "#" as it does anywhere an item could go instead.
     */
    //? if >=26.3 {
    /*public static final String TAG_KEY = "items";
    public static final String TAG_MARK = "#";
    *///?} else {
    public static final String TAG_KEY = "name";
    public static final String TAG_MARK = "";
    //?}

    /** Where an entity predicate says which kind of entity. 26.2 put the game's namespace on it. */
    //? if >=26.2 {
    /*public static final String ENTITY_TYPE_KEY = "minecraft:entity_type";
    *///?} else {
    public static final String ENTITY_TYPE_KEY = "type";
    //?}

    /** Where a "set loot table" function names the table. 26.3 renamed it, and no longer asks what kind of container. */
    //? if >=26.3 {
    /*public static final String CONTAINER_TABLE_KEY = "loot_table_id";
    *///?} else {
    public static final String CONTAINER_TABLE_KEY = "name";
    //?}

    // The fixed values some settings take for which entity or block entity they read, renamed
    // twice by the game. Kept here, not in LootOptions, so the game tests can check the game
    // accepts each one.
    //? if >=1.21.11 {
    /*// By 26.1 there are two more, for the entity a player hit or used something on, and one list
    // serves everything that reads from an entity or a block entity.
    public static final List<String> ENTITY_TARGETS = List.of("this", "attacker", "direct_attacker", "attacking_player", "target_entity", "interacting_entity");
    public static final List<String> COPY_SOURCES = List.of("block_entity", "this", "attacker", "direct_attacker", "attacking_player", "target_entity",
            "interacting_entity");
    public static final List<String> NBT_SOURCES = COPY_SOURCES;
    *///?} else if >=1.21 {
    /*// 1.21 renamed killer to attacker, and gave copy_name a separate set of source names.
    public static final List<String> ENTITY_TARGETS = List.of("this", "attacker", "direct_attacker", "attacking_player");
    public static final List<String> COPY_SOURCES = List.of("block_entity", "this", "attacking_entity", "last_damage_player");
    public static final List<String> NBT_SOURCES = List.of("block_entity", "this", "attacker", "direct_attacker", "attacking_player");
    *///?} else {
    public static final List<String> ENTITY_TARGETS = List.of("this", "killer", "direct_killer", "killer_player");
    public static final List<String> COPY_SOURCES = List.of("block_entity", "this", "killer", "killer_player");
    public static final List<String> NBT_SOURCES = List.of("block_entity", "this", "killer", "killer_player", "direct_killer");
    //?}

    /** Entry types listed first, most used first. The rest follow, sorted by id. */
    private static final List<String> ENTRIES_FIRST = List.of("item", "tag", "loot_table", "empty", "dynamic", "alternatives", "group", "sequence");
    // Each version's names for the same thing sit side by side; only the ones the game has are listed.
    private static final List<String> FUNCTIONS_FIRST = List.of("set_count", "enchant_randomly", "enchant_with_levels", "set_enchantments", "set_damage",
            "set_potion", "set_stew_effect", "set_name", "set_lore", "set_nbt", "set_custom_data", "set_components", "set_instrument", "exploration_map",
            "limit_count", "looting_enchant", "enchanted_count_increase", "apply_bonus", "explosion_decay", "furnace_smelt");
    private static final List<String> CONDITIONS_FIRST = List.of("random_chance", "random_chance_with_looting", "random_chance_with_enchanted_bonus",
            "killed_by_player", "survives_explosion", "inverted", "any_of", "all_of", "table_bonus");

    /** What a new function or condition of each kind starts with, so it loads as it is. */
    private static final Map<String, String> DEFAULTS = Map.ofEntries(
            Map.entry("function:set_count", "{\"count\": 1}"),
            //? if >=1.21 {
            /*// 1.20.5 moved items' NBT into components, and 1.21 made enchantments data, which renamed or
            // reshaped these.
            Map.entry("function:enchant_with_levels", "{\"levels\": 30}"),
            Map.entry("function:set_lore", "{\"lore\": [], \"mode\": \"append\"}"),
            Map.entry("function:set_custom_data", "{\"tag\": \"{}\"}"),
            Map.entry("function:set_components", "{\"components\": {}}"),
            Map.entry("function:copy_custom_data", "{\"source\": \"block_entity\", \"ops\": []}"),
            Map.entry("function:copy_components", "{\"source\": \"block_entity\"}"),
            Map.entry("function:enchanted_count_increase", "{\"enchantment\": \"minecraft:looting\", \"count\": 1}"),
            Map.entry("function:set_contents", "{\"component\": \"minecraft:container\", \"entries\": []}"),
            Map.entry("function:modify_contents", "{\"component\": \"minecraft:container\", \"modifier\": []}"),
            Map.entry("function:sequence", "{\"functions\": []}"),
            Map.entry("function:set_item", "{\"item\": \"minecraft:stick\"}"),
            Map.entry("function:set_writable_book_pages", "{\"pages\": [], \"mode\": \"append\"}"),
            Map.entry("function:set_written_book_pages", "{\"pages\": [], \"mode\": \"append\"}"),
            Map.entry("function:set_ominous_bottle_amplifier", "{\"amplifier\": 0}"),
            Map.entry("function:toggle_tooltips", "{\"toggles\": {}}"),
            Map.entry("condition:random_chance_with_enchanted_bonus", "{\"enchantment\": \"minecraft:looting\", \"unenchanted_chance\": 0.1, "
                    + "\"enchanted_chance\": {\"type\": \"minecraft:linear\", \"base\": 0.11, \"per_level_above_first\": 0.01}}"),
            Map.entry("condition:enchantment_active_check", "{\"active\": true}"),
            *///?} else {
            Map.entry("function:enchant_with_levels", "{\"levels\": 30, \"treasure\": false}"),
            Map.entry("function:set_lore", "{\"lore\": []}"),
            Map.entry("function:set_nbt", "{\"tag\": \"{}\"}"),
            Map.entry("function:copy_nbt", "{\"source\": \"block_entity\", \"ops\": []}"),
            Map.entry("function:looting_enchant", "{\"count\": 1}"),
            Map.entry("function:set_contents", "{\"type\": \"minecraft:chest\", \"entries\": []}"),
            Map.entry("condition:random_chance_with_looting", "{\"chance\": 0.1, \"looting_multiplier\": 0.01}"),
            //?}
            // 1.20.1 won't load it with no modifiers, so it starts with one on every version.
            //? if >=1.21.2 {
            /*// 1.21.2 dropped "generic." from the attributes' names.
            Map.entry("function:set_attributes", "{\"modifiers\": [{\"id\": \"minecraft:modifier\", \"attribute\": \"minecraft:max_health\", "
                    + "\"amount\": 1, \"operation\": \"add_value\", \"slot\": \"any\"}]}"),
            *///?} else if >=1.21 {
            /*Map.entry("function:set_attributes", "{\"modifiers\": [{\"id\": \"minecraft:modifier\", \"attribute\": \"minecraft:generic.max_health\", "
                    + "\"amount\": 1, \"operation\": \"add_value\", \"slot\": \"any\"}]}"),
            *///?} else {
            Map.entry("function:set_attributes", "{\"modifiers\": [{\"attribute\": \"minecraft:generic.max_health\", \"name\": \"Modifier\", "
                    + "\"amount\": 1, \"operation\": \"addition\", \"slot\": \"mainhand\"}]}"),
            //?}
            //? if >=26.1 {
            /*// 26.1 keeps time by clocks, a world can have more than one, and added these.
            Map.entry("condition:time_check", "{\"clock\": \"minecraft:overworld\", \"value\": {\"min\": 0, \"max\": 12000}}"),
            Map.entry("condition:environment_attribute_check", "{\"attribute\": \"minecraft:gameplay/monsters_burn\", \"value\": true}"),
            Map.entry("function:set_random_dyes", "{\"number_of_dyes\": 1}"),
            *///?} else {
            Map.entry("condition:time_check", "{\"value\": {\"min\": 0, \"max\": 12000}}"),
            //?}
            //? if >=1.21.11 {
            /*// By 1.21.11 custom model data is lists of numbers, flags, text and colours for a model to read.
            Map.entry("function:set_custom_model_data", "{\"floats\": {\"values\": [1], \"mode\": \"replace_all\"}}"),
            *///?} else {
            Map.entry("function:set_custom_model_data", "{\"value\": 0}"),
            //?}
            //? if >=26.3 {
            /*// 26.3 writes a tag with its "#" where a map's destination was a bare id, names a container's
            // table by "loot_table_id" and no longer asks what kind of container, and split the value check
            // in two, each with a "test" for its range. A function inside another says its kind as "type".
            Map.entry("function:exploration_map", "{\"destination\": \"#minecraft:on_treasure_maps\", \"decoration\": \"red_x\", \"zoom\": 1, \"skip_existing_chunks\": false}"),
            Map.entry("function:set_loot_table", "{\"loot_table_id\": \"minecraft:chests/simple_dungeon\"}"),
            Map.entry("function:filtered", "{\"item_filter\": {}, \"on_fail\": {\"type\": \"minecraft:discard\"}}"),
            Map.entry("condition:float_value_check", "{\"value\": 1, \"test\": {\"min\": 0, \"max\": 1}}"),
            Map.entry("condition:int_value_check", "{\"value\": 1, \"test\": {\"min\": 0, \"max\": 1}}"),
            *///?} else if >=1.21.11 {
            /*// By 26.1 "filtered" says what to do with what passes and with what doesn't, where it had one modifier.
            Map.entry("function:exploration_map", "{\"destination\": \"minecraft:on_treasure_maps\", \"decoration\": \"red_x\", \"zoom\": 1, \"skip_existing_chunks\": false}"),
            Map.entry("function:set_loot_table", "{\"name\": \"minecraft:chests/simple_dungeon\", \"type\": \"minecraft:chest\"}"),
            Map.entry("function:filtered", "{\"item_filter\": {}, \"on_fail\": {\"function\": \"minecraft:discard\"}}"),
            *///?} else {
            Map.entry("function:exploration_map", "{\"destination\": \"minecraft:on_treasure_maps\", \"decoration\": \"red_x\", \"zoom\": 1, \"skip_existing_chunks\": false}"),
            Map.entry("function:set_loot_table", "{\"name\": \"minecraft:chests/simple_dungeon\", \"type\": \"minecraft:chest\"}"),
            Map.entry("function:filtered", "{\"item_filter\": {}, \"modifier\": []}"),
            //?}
            Map.entry("function:set_damage", "{\"damage\": {\"type\": \"minecraft:uniform\", \"min\": 0.5, \"max\": 1}}"),
            Map.entry("function:set_potion", "{\"id\": \"minecraft:healing\"}"),
            Map.entry("function:set_name", "{\"name\": \"Name\"}"),
            Map.entry("function:limit_count", "{\"limit\": {\"min\": 1, \"max\": 64}}"),
            Map.entry("function:set_instrument", "{\"options\": \"#minecraft:goat_horns\"}"),
            Map.entry("function:apply_bonus", "{\"enchantment\": \"minecraft:fortune\", \"formula\": \"minecraft:ore_drops\"}"),
            Map.entry("function:set_stew_effect", "{\"effects\": []}"),
            Map.entry("function:copy_name", "{\"source\": \"block_entity\"}"),
            Map.entry("function:copy_state", "{\"block\": \"minecraft:stone\", \"properties\": []}"),
            Map.entry("function:fill_player_head", "{\"entity\": \"this\"}"),
            Map.entry("function:set_banner_pattern", "{\"patterns\": [], \"append\": false}"),
            Map.entry("function:set_enchantments", "{\"enchantments\": {}}"),
            Map.entry("condition:block_state_property", "{\"block\": \"minecraft:stone\"}"),
            Map.entry("condition:entity_properties", "{\"entity\": \"this\", \"predicate\": {}}"),
            Map.entry("condition:entity_scores", "{\"entity\": \"this\", \"scores\": {}}"),
            Map.entry("condition:location_check", "{\"predicate\": {}}"),
            Map.entry("condition:match_tool", "{\"predicate\": {}}"),
            Map.entry("condition:damage_source_properties", "{\"predicate\": {}}"),
            Map.entry("condition:value_check", "{\"value\": 1, \"range\": {\"min\": 0, \"max\": 1}}"),
            Map.entry("condition:random_chance", "{\"chance\": 0.5}"),
            Map.entry("condition:inverted", "{\"term\": {\"condition\": \"minecraft:random_chance\", \"chance\": 0.5}}"),
            Map.entry("condition:any_of", "{\"terms\": []}"),
            Map.entry("condition:all_of", "{\"terms\": []}"),
            Map.entry("condition:table_bonus", "{\"enchantment\": \"minecraft:fortune\", \"chances\": [0.1, 0.2]}"),
            Map.entry("condition:weather_check", "{\"raining\": true}"));

    private LootTypes() {
    }

    public static List<String> entryTypes() {
        return ordered(BuiltInRegistries.LOOT_POOL_ENTRY_TYPE, ENTRIES_FIRST);
    }

    public static List<String> functionTypes() {
        return ordered(BuiltInRegistries.LOOT_FUNCTION_TYPE, FUNCTIONS_FIRST);
    }

    public static List<String> conditionTypes() {
        return ordered(BuiltInRegistries.LOOT_CONDITION_TYPE, CONDITIONS_FIRST);
    }

    private static List<String> ordered(Registry<?> registry, List<String> first) {
        List<String> out = new ArrayList<>();
        for (String path : first) {
            if (registry.containsKey(Ids.parse(path))) {
                out.add("minecraft:" + path);
            }
        }
        List<String> rest = new ArrayList<>();
        for (ResourceLocation id : registry.keySet()) {
            if (!out.contains(id.toString())) {
                rest.add(id.toString());
            }
        }
        rest.sort(null);
        out.addAll(rest);
        return out;
    }

    /** A new function of this kind, with what it needs filled in. */
    public static JsonObject function(String type) {
        JsonObject out = defaults("function:" + shortId(type));
        out.addProperty("function", type);
        return reorder(out, "function");
    }

    public static JsonObject condition(String type) {
        JsonObject out = defaults("condition:" + shortId(type));
        out.addProperty("condition", type);
        return reorder(out, "condition");
    }

    /** A new attribute modifier, as adding one to a "set attributes" function starts it. */
    public static JsonObject modifier() {
        //? if >=1.21.2 {
        /*// 1.21.2 dropped "generic." from the attributes' names.
        return JsonParser.parseString("{\"id\": \"minecraft:modifier\", \"attribute\": \"minecraft:max_health\", \"amount\": 1, "
                + "\"operation\": \"add_value\", \"slot\": \"any\"}").getAsJsonObject();
        *///?} else if >=1.21 {
        /*// Since 1.21 a modifier has an id instead of a name and UUID.
        return JsonParser.parseString("{\"id\": \"minecraft:modifier\", \"attribute\": \"minecraft:generic.max_health\", \"amount\": 1, "
                + "\"operation\": \"add_value\", \"slot\": \"any\"}").getAsJsonObject();
        *///?} else {
        return JsonParser.parseString("{\"attribute\": \"minecraft:generic.max_health\", \"name\": \"Modifier\", \"amount\": 1, "
                + "\"operation\": \"addition\", \"slot\": \"mainhand\"}").getAsJsonObject();
        //?}
    }

    /**
     * A new entry of this kind. Given {@code was}, a new item entry keeps its item if it was an item
     * entry, and the new entry keeps whatever of its settings its kind has in the game: conditions for
     * every kind, and weight, quality and functions for single entries. A composite one (alternatives,
     * group, sequence) has no weight or quality, and keeps the functions only where the game runs them
     * ({@link #takesFunctions}).
     */
    public static JsonObject entry(String type, JsonObject was) {
        JsonObject out = new JsonObject();
        out.addProperty("type", type);
        String kind = shortId(type);
        switch (kind) {
            case "item" -> out.addProperty("name", was != null && was.has("name") && isItemType(was) ? was.get("name").getAsString() : "minecraft:stick");
            case "tag" -> {
                out.addProperty(TAG_KEY, TAG_MARK + "minecraft:arrows");
                out.addProperty("expand", false);
            }
            case "loot_table" -> out.addProperty(TABLE_KEY, "minecraft:chests/simple_dungeon");
            case "dynamic" -> out.addProperty("name", "minecraft:contents");
            // 26.1's slots entry, which takes items from slots of the loot's source. It starts with
            // every slot of the block entity's container.
            case "slots" -> out.add("slot_source", JsonParser.parseString(
                    "{\"type\": \"minecraft:slot_range\", \"source\": \"block_entity\", \"slots\": \"container.*\"}"));
            case "alternatives", "group", "sequence" -> out.add("children", new JsonArray());
            default -> {
            }
        }
        if (was != null) {
            boolean composite = List.of("alternatives", "group", "sequence").contains(kind);
            List<String> kept = !composite ? List.of("weight", "quality", "functions", "conditions")
                    : takesFunctions(kind) ? List.of("functions", "conditions") : List.of("conditions");
            for (String key : kept) {
                if (was.has(key)) {
                    out.add(key, was.get(key).deepCopy());
                }
            }
        }
        return out;
    }

    /**
     * Whether the game runs functions on an entry of this kind, and so whether the editor offers them.
     * Single entries always take them. Before 26.3 alternatives, group and sequence read only their
     * children and conditions, so the game ignores functions on them. From 26.3 every entry has a
     * modifier, and theirs runs on each item their children give.
     */
    public static boolean takesFunctions(String type) {
        //? if >=26.3 {
        /*return true;
        *///?} else {
        return !List.of("alternatives", "group", "sequence").contains(shortId(type));
        //?}
    }

    private static boolean isItemType(JsonObject entry) {
        return entry.has("type") && shortId(entry.get("type").getAsString()).equals("item");
    }

    private static JsonObject defaults(String key) {
        String json = DEFAULTS.get(key);
        return json == null ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject();
    }

    /** Puts the type key first, as the game's files do. */
    private static JsonObject reorder(JsonObject object, String first) {
        JsonObject out = new JsonObject();
        out.add(first, object.get(first));
        object.entrySet().forEach(e -> {
            if (!e.getKey().equals(first)) {
                out.add(e.getKey(), e.getValue());
            }
        });
        return out;
    }

    /** Drops the minecraft namespace: "minecraft:set_count" becomes "set_count". Other namespaces are kept. */
    static String shortId(String id) {
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }

    /** A readable name: a translation if there's one, otherwise the id tidied up, with a mod's namespace after it. */
    static String name(String kind, String id) {
        ResourceLocation parsed = ResourceLocation.tryParse(id);
        if (parsed == null) {
            return id;
        }
        String fallback = StructureNames.pretty(parsed.getPath());
        if (!parsed.getNamespace().equals("minecraft")) {
            fallback += " (" + StructureNames.mod(parsed.getNamespace()) + ")";
        }
        return Component.translatableWithFallback("screen.justenoughstructures.editor." + kind + "." + parsed.getPath(), fallback).getString();
    }
}
