package com.finndog.justenoughstructures.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.List;

/**
 * What the file editor's form puts in a file when something is added or its kind is changed: a piece, a
 * processor, a mob and so on, as this version of the game writes them.
 */
final class StructureDefaults {
    static final List<String> ANCHORS = List.of("absolute", "above_bottom", "below_top");

    private StructureDefaults() {
    }

    /** An id with its namespace, as the game reads one without. */
    static String full(String id) {
        return id.isEmpty() || id.contains(":") ? id : "minecraft:" + id;
    }

    static JsonObject piece() {
        JsonObject element = JsonForm.object("element_type", "minecraft:single_pool_element", "location", "", "processors", "minecraft:empty", "projection", "rigid");
        JsonObject out = JsonForm.object("weight", 1);
        out.add("element", element);
        return out;
    }

    /** A piece of another kind, keeping what the two kinds share. {@code from} is null if what's there isn't a piece. */
    static JsonObject element(JsonObject from, String type) {
        List<String> singles = List.of("minecraft:single_pool_element", "minecraft:legacy_single_pool_element");
        if (singles.contains(type) && singles.contains(full(JsonPaths.string(from, "element_type", "")))) {
            // The same settings, so all of them stay.
            JsonObject same = from.deepCopy();
            same.addProperty("element_type", type);
            return same;
        }
        JsonObject out = JsonForm.object("element_type", type);
        if (from == null) {
            // What was there wasn't a piece at all.
            from = new JsonObject();
        }
        String projection = JsonPaths.string(from, "projection", "rigid");
        switch (type) {
            case "minecraft:empty_pool_element" -> {
                return out;
            }
            case "minecraft:feature_pool_element" -> out.addProperty("feature", JsonPaths.string(from, "feature", ""));
            case "minecraft:list_pool_element" -> {
                JsonArray elements = new JsonArray();
                if (from.has("location")) {
                    elements.add(from.deepCopy());
                }
                out.add("elements", elements);
            }
            case "minecraft:single_pool_element", "minecraft:legacy_single_pool_element" -> {
                out.addProperty("location", JsonPaths.string(from, "location", ""));
                out.add("processors", from.has("processors") ? from.get("processors") : new JsonPrimitive("minecraft:empty"));
            }
            default -> {
                // A mod's kind: everything stays, for the mod to say what it wants.
                from.entrySet().forEach(e -> {
                    if (!e.getKey().equals("element_type")) {
                        out.add(e.getKey(), e.getValue().deepCopy());
                    }
                });
                return out;
            }
        }
        out.addProperty("projection", projection);
        return out;
    }

    static JsonObject processor(String type) {
        JsonObject out = JsonForm.object("processor_type", type);
        switch (type) {
            case "minecraft:rule" -> {
                JsonArray rules = new JsonArray();
                rules.add(rule());
                out.add("rules", rules);
            }
            case "minecraft:block_rot" -> out.addProperty("integrity", 0.9);
            case "minecraft:block_age" -> out.addProperty("mossiness", 0.1);
            case "minecraft:block_ignore" -> out.add("blocks", new JsonArray());
            case "minecraft:gravity" -> {
                out.addProperty("heightmap", "WORLD_SURFACE_WG");
                out.addProperty("offset", 0);
            }
            case "minecraft:protected_blocks" -> out.addProperty("value", "#minecraft:features_cannot_replace");
            case "minecraft:capped" -> {
                out.addProperty("limit", 1);
                out.add("delegate", processor("minecraft:rule"));
            }
            default -> {
            }
        }
        return out;
    }

    static JsonObject rule() {
        JsonObject rule = new JsonObject();
        rule.add("input_predicate", JsonForm.object("predicate_type", "minecraft:block_match", "block", "minecraft:stone"));
        rule.add("location_predicate", JsonForm.object("predicate_type", "minecraft:always_true"));
        rule.add("output_state", blockState("minecraft:cobblestone", null));
        return rule;
    }

    /** A check on a block of another kind, keeping the block and the chance where that kind has them. */
    static JsonObject test(JsonObject from, String type) {
        JsonObject out = JsonForm.object("predicate_type", type);
        String state = blockOf(from.get("block_state"));
        String block = JsonPaths.string(from, "block", state.isEmpty() ? "minecraft:stone" : state);
        String kind = type.substring(type.indexOf(':') + 1);
        switch (type.startsWith("minecraft:") ? kind : "") {
            case "block_match", "random_block_match" -> out.addProperty("block", block);
            case "blockstate_match", "random_blockstate_match" -> out.add("block_state", blockState(block, null));
            case "tag_match" -> out.addProperty("tag", JsonPaths.string(from, "tag", "minecraft:logs"));
            default -> {
            }
        }
        if (kind.startsWith("random_") && type.startsWith("minecraft:")) {
            out.add("probability", from.has("probability") ? from.get("probability") : new JsonPrimitive(0.5));
        }
        return out;
    }

    // A block as this version of the game writes it: from 26.3 just its id when it has no properties set.
    //? if >=26.3 {
    /*static final String STATE_ID = "id";
    private static final String STATE_PROPERTIES = "properties";
    private static final boolean SHORT_STATES = true;
    *///?} else {
    static final String STATE_ID = "Name";
    private static final String STATE_PROPERTIES = "Properties";
    private static final boolean SHORT_STATES = false;
    //?}

    /** The block a written block state is of, in either way of writing one, or nothing. */
    static String blockOf(JsonElement state) {
        return state instanceof JsonPrimitive p && p.isString() ? p.getAsString()
                : JsonPaths.string(state, STATE_ID, "");
    }

    /** The properties a written block state sets, or null. */
    static JsonObject properties(JsonElement state) {
        return JsonPaths.object(state, STATE_PROPERTIES);
    }

    static JsonElement blockState(String block, JsonObject properties) {
        boolean plain = properties == null || properties.size() == 0;
        if (plain && SHORT_STATES) {
            return new JsonPrimitive(block);
        }
        JsonObject out = JsonForm.object(STATE_ID, block);
        if (!plain) {
            out.add(STATE_PROPERTIES, properties);
        }
        return out;
    }

    static JsonObject spawn() {
        //? if >=26.3 {
        /*return JsonForm.object("type", "minecraft:zombie", "weight", 1, "count", 1);
        *///?} else {
        return JsonForm.object("type", "minecraft:zombie", "weight", 1, "minCount", 1, "maxCount", 1);
        //?}
    }

    /** What a height is measured from when it's one number, or null when it's a random one. */
    static String anchor(JsonObject height) {
        return height == null || height.size() != 1 ? null : ANCHORS.stream().filter(height::has).findFirst().orElse(null);
    }

    /** A height of another kind, starting from the one there was. */
    static JsonObject height(JsonObject from, String picked) {
        String anchor = anchor(from);
        if (ANCHORS.contains(picked)) {
            return JsonForm.object(picked, anchor != null && from.get(anchor) instanceof JsonPrimitive number && number.isNumber() ? number.getAsInt() : 0);
        }
        JsonObject out = JsonForm.object("type", picked);
        boolean range = from.has("min_inclusive") && from.has("max_inclusive");
        out.add("min_inclusive", range ? from.get("min_inclusive") : from.deepCopy());
        out.add("max_inclusive", range ? from.get("max_inclusive") : from.deepCopy());
        return out;
    }
}
