package com.finndog.justenoughstructures.overrides;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/**
 * The part of a jigsaw structure's file, read from 1.21, that has it use other pools in place of those
 * its pieces name. A structure's own copy of a pool is one of these.
 */
public final class PoolAliases {
    private static final String KEY = "pool_aliases";

    private PoolAliases() {
    }

    /** Each pool that always has another in its place, with that one. Those picked by chance aren't listed. */
    public static Map<ResourceLocation, ResourceLocation> direct(JsonObject structure) {
        Map<ResourceLocation, ResourceLocation> out = new LinkedHashMap<>();
        if (structure != null && structure.get(KEY) instanceof JsonArray aliases) {
            for (JsonElement alias : aliases) {
                ResourceLocation from = id(alias, "alias");
                ResourceLocation to = id(alias, "target");
                if (from != null && to != null) {
                    out.put(from, to);
                }
            }
        }
        return out;
    }

    /** Whether any alias has to do with the pool, as what's replaced or what replaces it, those picked by chance too. */
    public static boolean names(JsonObject structure, ResourceLocation pool) {
        return structure.get(KEY) instanceof JsonArray aliases && aliases.toString().contains("\"" + pool + "\"");
    }

    /** Has the structure use {@code target} wherever its pieces name {@code pool}. */
    public static void add(JsonObject structure, ResourceLocation pool, ResourceLocation target) {
        JsonArray aliases = structure.get(KEY) instanceof JsonArray there ? there : new JsonArray();
        JsonObject alias = new JsonObject();
        alias.addProperty("type", "minecraft:direct");
        alias.addProperty("alias", pool.toString());
        alias.addProperty("target", target.toString());
        aliases.add(alias);
        structure.add(KEY, aliases);
    }

    private static ResourceLocation id(JsonElement alias, String key) {
        return alias instanceof JsonObject object && object.get(key) instanceof JsonPrimitive value ? ResourceLocation.tryParse(value.getAsString()) : null;
    }
}
