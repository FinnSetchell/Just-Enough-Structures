package com.finndog.justenoughstructures;

import com.google.common.hash.Hashing;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/** What the game has loaded (structures, pools, processor lists, loot), written out as JSON, and hashes of it and of data files. */
public final class WorldgenJson {
    private WorldgenJson() {
    }

    /**
     * What {@code codec} writes for {@code value}, or null if it says it can't. Some mods' codecs throw
     * instead, which is left to the caller, as what a failure means differs between them.
     */
    public static <T> JsonElement encode(Codec<T> codec, DynamicOps<JsonElement> ops, T value) {
        return codec.encodeStart(ops, value).result().orElse(null);
    }

    /**
     * {@code json} with every object's keys in order, at every depth, so it's written the same whatever
     * order they came in. Arrays keep their order, which means something in worldgen and loot files.
     */
    public static JsonElement canonical(JsonElement json) {
        if (json instanceof JsonObject object) {
            TreeMap<String, JsonElement> keys = new TreeMap<>();
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                keys.put(entry.getKey(), entry.getValue());
            }
            JsonObject out = new JsonObject();
            keys.forEach((key, value) -> out.add(key, canonical(value)));
            return out;
        }
        if (json instanceof JsonArray array) {
            JsonArray out = new JsonArray();
            array.forEach(element -> out.add(canonical(element)));
            return out;
        }
        return json;
    }

    /** A hash of the JSON as it's written, so with its keys in another order it's another hash ({@link #canonical}). Saved files hold these. */
    public static String hash(JsonElement json) {
        return hash(json.toString());
    }

    /** A hash of some text. Saved files hold these. */
    public static String hash(String text) {
        return Hashing.murmur3_128().hashString(text, StandardCharsets.UTF_8).toString();
    }

    /** A hash of a data file's bytes. Saved files hold these. */
    public static String hash(byte[] file) {
        return Hashing.murmur3_128().hashBytes(file).toString();
    }
}
