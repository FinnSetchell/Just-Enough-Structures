package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The files that make up a structure, edited in Pack tools and saved in the JES pack: the structure
 * itself, the sets that say where it goes, its template pools, its processor lists and the tag of
 * biomes it's found in. An edit to one changes every structure that uses the file.
 *
 * <p>The game reads all but the tag only when a world is opened, so an edit to them waits for that, not
 * for a /reload.
 */
public final class StructureFiles {
    /** A kind of file, by its folder in a datapack. Sent by number, so new ones go last. */
    public enum Kind {
        STRUCTURE("worldgen/structure"),
        SET("worldgen/structure_set"),
        POOL("worldgen/template_pool"),
        PROCESSORS("worldgen/processor_list"),
        BIOMES("tags/worldgen/biome");

        private final String folder;

        Kind(String folder) {
            this.folder = folder;
        }

        public String folder() {
            return folder;
        }

        /** Whether a /reload is enough for an edit to be used. */
        public boolean reloads() {
            return this == BIOMES;
        }

        /** The kind's name in lang keys. */
        public String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private static final Map<Kind, DatapackOverrides> FILES = new EnumMap<>(Kind.class);

    static {
        for (Kind kind : Kind.values()) {
            FILES.put(kind, new DatapackOverrides(new DatapackOverrides.Kind(kind.folder(), "structure file",
                    (id, json) -> StructureFileCheck.check(kind, id, json),
                    id -> PackToolsServer.waiting(kind, id),
                    kind == Kind.BIOMES ? StructureFiles::biomes : null,
                    true)));
        }
    }

    private StructureFiles() {
    }

    public static LootOverrides.View view(ResourceManager resources, Kind kind, ResourceLocation id) {
        return FILES.get(kind).view(resources, id);
    }

    /** Whether an edit of the file is saved, whether or not it's in use yet. */
    public static boolean has(Kind kind, ResourceLocation id) {
        return FILES.get(kind).has(id);
    }

    /** Every edited file of a kind and how it stands. */
    public static Map<ResourceLocation, LootOverrides.Status> statuses(ResourceManager resources, Kind kind) {
        return FILES.get(kind).statuses(resources);
    }

    public static Outcome save(ResourceManager resources, Kind kind, ResourceLocation id, String json) {
        return FILES.get(kind).save(resources, id, json);
    }

    public static Outcome keep(ResourceManager resources, Kind kind, ResourceLocation id) {
        return FILES.get(kind).keep(resources, id);
    }

    /** The same, unless it's a file no mod has that another edit still names, as no world would open without it. */
    public static Outcome remove(ResourceManager resources, Kind kind, ResourceLocation id) {
        if (has(kind, id) && view(resources, kind, id).original() == null) {
            ResourceLocation file = StructureFileCheck.file(kind.folder(), id);
            for (Kind other : Kind.values()) {
                for (ResourceLocation edited : statuses(resources, other).keySet()) {
                    String json = other == kind && edited.equals(id) ? null : view(resources, other, edited).current();
                    if (json != null && StructureFileCheck.needs(other, json).contains(file)) {
                        return new Outcome(false, Component.translatable("screen.justenoughstructures.files.still_used", edited.toString()));
                    }
                }
            }
        }
        return remove(kind, id);
    }

    /** Whether a file the open world still has won't be there in the next: one of the dev's own whose edit was removed since. */
    static boolean goneOnceReopened(Kind kind, ResourceLocation id) {
        MinecraftServer server = JesServer.running();
        return server != null && PackToolsServer.changed(kind, id) && !has(kind, id) && view(server.getResourceManager(), kind, id).original() == null;
    }

    /** Tells apart what a file and its original are at one time from another, so a save can't undo one made since. */
    public static String fingerprint(LootOverrides.View view) {
        return DatapackOverrides.hash(String.valueOf(view.current())) + DatapackOverrides.hash(String.valueOf(view.original()));
    }

    public static Outcome remove(Kind kind, ResourceLocation id) {
        return FILES.get(kind).remove(id);
    }

    /** The kind kept in a folder of a datapack, or null. */
    static Kind in(String folder) {
        for (Kind kind : Kind.values()) {
            if (kind.folder().equals(folder)) {
                return kind;
            }
        }
        return null;
    }

    /** The mods an edit was made with that aren't here any more: see {@link DatapackOverrides#gone}. */
    static List<String> gone(Path root, Kind kind, ResourceLocation id) {
        return FILES.get(kind).gone(root, id);
    }

    /**
     * A tag as every mod and datapack together make it, less JES's own edit, or null if none has it.
     * They each add to a tag rather than replace it, so the one on top alone isn't what the game uses.
     * It replaces, as an edit of it does: otherwise a biome taken out would still be put in by its mod.
     */
    private static String biomes(ResourceManager resources, ResourceLocation file) {
        Map<String, JsonElement> values = new LinkedHashMap<>();
        boolean any = false;
        for (Resource resource : resources.getResourceStack(file)) {
            if (JesPack.ID.equals(resource.sourcePackId())) {
                continue;
            }
            try (InputStream in = resource.open()) {
                JsonObject tag = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                any = true;
                if (tag.has("replace") && tag.get("replace").getAsBoolean()) {
                    values.clear();
                }
                if (tag.get("values") instanceof JsonArray added) {
                    added.forEach(value -> values.put(tagEntry(value), value));
                }
                // Forge and NeoForge let a tag's file take out what others put in.
                if (tag.get("remove") instanceof JsonArray removed) {
                    removed.forEach(value -> values.remove(tagEntry(value)));
                }
            } catch (IOException | JsonParseException | IllegalStateException | ClassCastException e) {
                // The game leaves out a file it can't read too.
                com.finndog.justenoughstructures.JesLog.debug("Couldn't read the tag {} from {}", file, resource.sourcePackId(), e);
            }
        }
        if (!any) {
            return null;
        }
        JsonObject merged = new JsonObject();
        merged.addProperty("replace", true);
        JsonArray list = new JsonArray();
        values.values().forEach(list::add);
        merged.add("values", list);
        return merged.toString();
    }

    /** The biome or tag of biomes an entry names, whichever way it's written, with "minecraft:" where it has no namespace. */
    static String tagEntry(JsonElement value) {
        String id = value instanceof JsonObject object && object.has("id") ? object.get("id").getAsString() : value.getAsString();
        boolean tag = id.startsWith("#");
        ResourceLocation parsed = ResourceLocation.tryParse(tag ? id.substring(1) : id);
        return parsed == null ? id : (tag ? "#" : "") + parsed;
    }
}
