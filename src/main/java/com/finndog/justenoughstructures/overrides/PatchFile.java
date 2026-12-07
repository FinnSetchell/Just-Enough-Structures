package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.FileFormat;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.TrailingCommas;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * A file of changes to templates, each for one spot in one template: {"patches": [...], "removed": [...]}.
 * Every entry names its template and spot the same way, and its palette if it's only for one, so this
 * can find, replace and set aside entries without knowing what else they hold. A file that can't be read is never written over.
 */
final class PatchFile {
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final String name;

    PatchFile(String name) {
        this.name = name;
    }

    Path path() {
        return LootOverrides.folder().resolve(name);
    }

    /** The entries in use, in the order they were saved. Throws if the file can't be read. */
    JsonArray entries() throws IOException {
        return read().getAsJsonArray("patches");
    }

    /** Saves entries, each replacing any for the same spot. Every entry names its own template, palette and spot. */
    void save(List<JsonObject> entries) throws IOException {
        JsonObject json = read();
        Set<String> spots = spots(entries);
        JsonArray kept = new JsonArray();
        for (JsonElement element : json.getAsJsonArray("patches")) {
            if (!spots.contains(spot(element))) {
                kept.add(element);
            }
        }
        String now = Instant.now().toString();
        for (JsonObject entry : entries) {
            entry.addProperty("saved", now);
            kept.add(entry);
        }
        json.add("patches", kept);
        write(json);
    }

    /** Moves the entries for these spots, made by {@link #key}, to the list of removed ones. False if there were none. */
    boolean remove(List<JsonObject> spots) throws IOException {
        JsonObject json = read();
        JsonArray kept = new JsonArray();
        JsonArray removed = json.getAsJsonArray("removed");
        String now = Instant.now().toString();
        Set<String> wanted = spots(spots);
        boolean found = false;
        for (JsonElement element : json.getAsJsonArray("patches")) {
            if (wanted.contains(spot(element))) {
                JsonObject gone = element.getAsJsonObject().deepCopy();
                gone.addProperty("removed", now);
                removed.add(gone);
                found = true;
            } else {
                kept.add(element);
            }
        }
        if (found) {
            json.add("patches", kept);
            write(json);
        }
        return found;
    }

    /** What names a spot in an entry: its template, its palette unless it's for every palette, and its spot. */
    static JsonObject key(ResourceLocation template, int palette, BlockPos pos) {
        JsonObject key = new JsonObject();
        key.addProperty("template", template.toString());
        if (palette != PatchStore.Spot.EVERY_PALETTE) {
            key.addProperty("palette", palette);
        }
        key.add("pos", pos(pos));
        return key;
    }

    /** The palette an entry is for, or {@link PatchStore.Spot#EVERY_PALETTE} if it doesn't name one. */
    static int palette(JsonObject entry) {
        return entry.has("palette") ? entry.get("palette").getAsInt() : PatchStore.Spot.EVERY_PALETTE;
    }

    static JsonArray pos(BlockPos pos) {
        JsonArray out = new JsonArray();
        out.add(pos.getX());
        out.add(pos.getY());
        out.add(pos.getZ());
        return out;
    }

    /** The spot an entry is for, or null if it doesn't say. */
    static BlockPos pos(JsonObject entry) {
        JsonArray pos = entry.getAsJsonArray("pos");
        return pos.size() == 3 ? new BlockPos(pos.get(0).getAsInt(), pos.get(1).getAsInt(), pos.get(2).getAsInt()) : null;
    }

    private static Set<String> spots(List<JsonObject> entries) {
        Set<String> out = new HashSet<>();
        for (JsonObject entry : entries) {
            String spot = spot(entry);
            if (spot != null) {
                out.add(spot);
            }
        }
        return out;
    }

    /** The template, palette and spot an entry names, as one string, or null if it doesn't name them all. */
    private static String spot(JsonElement element) {
        try {
            JsonObject entry = element.getAsJsonObject();
            ResourceLocation template = ResourceLocation.tryParse(entry.get("template").getAsString());
            BlockPos pos = pos(entry);
            return template == null || pos == null ? null : template + "#" + palette(entry) + "@" + pos.toShortString();
        } catch (RuntimeException e) {
            // Nonsense in the file is kept as it is.
            return null;
        }
    }

    private JsonObject read() throws IOException {
        Path file = path();
        JsonObject json = Files.exists(file) ? JsonParser.parseString(TrailingCommas.strip(Files.readString(file))).getAsJsonObject() : new JsonObject();
        FileFormat.check(json, file);
        if (!json.has("patches") || !json.get("patches").isJsonArray()) {
            json.add("patches", new JsonArray());
        }
        if (!json.has("removed") || !json.get("removed").isJsonArray()) {
            json.add("removed", new JsonArray());
        }
        return json;
    }

    private void write(JsonObject json) throws IOException {
        Path file = path();
        Files.createDirectories(file.getParent());
        SafeFiles.write(file, PRETTY.toJson(FileFormat.stamped(json)));
    }
}
