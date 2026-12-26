package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The loaded mods an edited structure file can't do without: the one it's from, those whose content it
 * names, and those a file it names is only loaded with. Without one of them the edit names something
 * that isn't there, which keeps every world from opening, so it's left out while one is gone.
 */
final class EditMods {
    /** Where the loaders keep what has to be so for a file to be loaded, like another mod being there. */
    private static final List<String> CONDITIONS = List.of("fabric:load_conditions", "neoforge:conditions", "forge:conditions", "forge:condition");

    private EditMods() {
    }

    static Set<String> of(ResourceManager resources, Kind kind, ResourceLocation id, String json) {
        Set<String> out = new TreeSet<>();
        out.add(id.getNamespace());
        JsonElement parsed = JsonParser.parseString(json);
        if (kind == Kind.BIOMES) {
            requiredIn(parsed, out);
        } else {
            namespaces(parsed, out);
        }
        conditions(parsed, out);
        for (ResourceLocation needed : StructureFileCheck.needs(kind, json)) {
            resources.getResource(needed).ifPresent(file -> {
                String text = JsonFiles.textOf(file);
                if (text != null) {
                    try {
                        conditions(JsonParser.parseString(text), out);
                    } catch (JsonParseException e) {
                        // The game can't read it either, so it has no conditions to go by.
                    }
                }
            });
        }
        out.retainAll(JustEnoughStructures.modVersions().keySet());
        out.remove("minecraft");
        return out;
    }

    /** A tag can do without an entry that says it isn't required, and so without that entry's mod. */
    private static void requiredIn(JsonElement tag, Set<String> out) {
        if (tag instanceof JsonObject object && object.get("values") instanceof JsonArray values) {
            for (JsonElement value : values) {
                TagEntry entry = TagEntry.read(value);
                if (entry != null && entry.required()) {
                    out.add(entry.id().getNamespace());
                }
            }
        }
    }

    private static void namespaces(JsonElement json, Set<String> out) {
        if (json instanceof JsonArray array) {
            array.forEach(each -> namespaces(each, out));
        } else if (json instanceof JsonObject object) {
            object.entrySet().forEach(entry -> namespaces(entry.getValue(), out));
        } else if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()) {
            String text = json.getAsString();
            int colon = text.indexOf(':');
            if (colon > 0) {
                out.add(text.startsWith("#") ? text.substring(1, colon) : text.substring(0, colon));
            }
        }
    }

    /** Every word in a file's conditions. Only those that are a loaded mod's id are kept. */
    private static void conditions(JsonElement json, Set<String> out) {
        if (json instanceof JsonObject object) {
            CONDITIONS.stream().filter(object::has).forEach(key -> words(object.get(key), out));
        }
    }

    private static void words(JsonElement json, Set<String> out) {
        if (json instanceof JsonArray array) {
            array.forEach(each -> words(each, out));
        } else if (json instanceof JsonObject object) {
            object.entrySet().forEach(entry -> words(entry.getValue(), out));
        } else if (json.isJsonPrimitive()) {
            out.add(json.getAsString());
        }
    }
}
