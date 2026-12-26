package com.finndog.justenoughstructures.overrides;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;

/**
 * One line of a tag's file: something in the tag, or with a "#" another tag that's all in it. One that
 * isn't {@code required} is skipped where it isn't in the game, instead of the whole tag being left out.
 */
public record TagEntry(ResourceLocation id, boolean tag, boolean required) {
    /** Reads an entry in either way of writing one, or gives null for something else. */
    public static TagEntry read(JsonElement value) {
        JsonElement named = value instanceof JsonObject object ? object.get("id") : value;
        if (!(named instanceof JsonPrimitive text) || !text.isString()) {
            return null;
        }
        String id = text.getAsString();
        boolean tag = id.startsWith("#");
        ResourceLocation parsed = ResourceLocation.tryParse(tag ? id.substring(1) : id);
        boolean required = !(value instanceof JsonObject object && object.get("required") instanceof JsonPrimitive set && !set.getAsBoolean());
        return parsed == null ? null : new TagEntry(parsed, tag, required);
    }

    /** What it names as a tag's file writes it, with "minecraft:" where it had no namespace. */
    public String name() {
        return (tag ? "#" : "") + id;
    }
}
