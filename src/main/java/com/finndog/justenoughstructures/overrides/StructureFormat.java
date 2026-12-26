package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/**
 * 26.3 rewrote how structure files name a block and count the mobs that spawn. A library can load its
 * mods' older files by turning them into the new shape as the game reads them, but it doesn't do so for
 * the JES pack, so the editor starts from the new shape and the game can load what's saved.
 */
final class StructureFormat {
    //? if >=26.3 {
    /*private static final boolean REWRITTEN = true;
    *///?} else {
    private static final boolean REWRITTEN = false;
    //?}
    private static final Set<String> OLD_STATE = Set.of("Name", "Properties");

    private StructureFormat() {
    }

    /** A mod's file in the shape this version reads, or as it is if it's in that already or that isn't what's wrong with it. */
    static String current(Kind kind, String text) {
        if (!REWRITTEN || kind == Kind.BIOMES || List.of("\"Name\"", "\"minCount\"", "\"maxCount\"").stream().noneMatch(text::contains)) {
            return text;
        }
        try {
            JsonElement json = JsonParser.parseString(text);
            if (StructureFileCheck.reads(kind, json)) {
                return text;
            }
            rewrite(json);
            return StructureFileCheck.reads(kind, json) ? json.toString() : text;
        } catch (JsonParseException e) {
            return text;
        }
    }

    /** Changed in place. */
    private static void rewrite(JsonElement json) {
        if (json instanceof JsonArray array) {
            array.forEach(StructureFormat::rewrite);
        } else if (json instanceof JsonObject object) {
            if (isOldState(object)) {
                object.add("id", object.remove("Name"));
                JsonElement properties = object.remove("Properties");
                if (properties != null) {
                    object.add("properties", properties);
                }
            } else if (isNumber(object.get("minCount")) && isNumber(object.get("maxCount"))) {
                object.add("count", count(object.remove("minCount"), object.remove("maxCount")));
            }
            object.entrySet().forEach(entry -> rewrite(entry.getValue()));
        }
    }

    /** A block with a {@code Name}, and not something else with one, like a block entity's data. */
    private static boolean isOldState(JsonObject object) {
        if (!OLD_STATE.containsAll(object.keySet()) || !(object.get("Name") instanceof JsonPrimitive name)) {
            return false;
        }
        ResourceLocation block = ResourceLocation.tryParse(name.getAsString());
        return block != null && BuiltInRegistries.BLOCK.containsKey(block);
    }

    private static boolean isNumber(JsonElement json) {
        return json instanceof JsonPrimitive number && number.isNumber();
    }

    private static JsonElement count(JsonElement least, JsonElement most) {
        if (least.getAsInt() == most.getAsInt()) {
            return least;
        }
        JsonObject range = new JsonObject();
        range.addProperty("type", "minecraft:uniform");
        range.add("min_inclusive", least);
        range.add("max_inclusive", most);
        return range;
    }
}
