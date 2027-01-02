package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.server.BiomeReach;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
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
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** What the open world's game left out of the files it reads only as a world opens. */
    private static volatile Map<ResourceLocation, OverridePack.LeftOut> leftOutAtOpening = Map.of();

    private static final Map<Kind, DatapackOverrides> FILES = new EnumMap<>(Kind.class);

    static {
        for (Kind kind : Kind.values()) {
            FILES.put(kind, new DatapackOverrides(new DatapackOverrides.Kind(kind.folder(), "structure file",
                    (id, json) -> StructureFileCheck.check(kind, id, json),
                    id -> PackToolsServer.waiting(kind, id),
                    kind == Kind.BIOMES ? StructureFiles::biomes : null,
                    text -> StructureFormat.current(kind, text),
                    (resources, id, json) -> EditMods.of(resources, kind, id, json),
                    true)));
        }
    }

    private StructureFiles() {
    }

    public static LootOverrides.View view(ResourceManager resources, Kind kind, ResourceLocation id) {
        return FILES.get(kind).view(resources, id);
    }

    /** As a world opens, with the files it's read from. */
    public static void opening(ResourceManager resources) {
        leftOutAtOpening = OverridePack.leftOut(resources);
    }

    /** How a file's edit stands with the game, by what the game read and what was saved since. */
    public static Standing standing(ResourceManager resources, Kind kind, ResourceLocation id) {
        MinecraftServer server = JesServer.running();
        boolean reopen = !kind.reloads() ? PackToolsServer.changed(kind, id)
                : server != null && PackToolsServer.changedSinceOpened(id) && BiomeReach.needsReopening(server, id);
        if (kind.reloads() && PackToolsServer.changed(kind, id)) {
            return reopen ? Standing.AFTER_RELOAD_AND_REOPEN : Standing.AFTER_RELOAD;
        }
        if (!kind.reloads() && reopen) {
            return Standing.AFTER_REOPEN;
        }
        if (!has(kind, id)) {
            return reopen ? Standing.AFTER_REOPEN : Standing.NONE;
        }
        // A tag is read again on a /reload, so for one it's what the last left out.
        Map<ResourceLocation, OverridePack.LeftOut> leftOut = kind.reloads() ? OverridePack.leftOut(resources) : leftOutAtOpening;
        OverridePack.LeftOut out = leftOut.get(StructureFileCheck.file(kind.folder(), id));
        if (out == null) {
            return reopen ? Standing.AFTER_REOPEN : Standing.IN_USE;
        }
        boolean original = out.original() && original(resources, kind, id) != null;
        return Standing.leftOut(Component.translatable("screen.justenoughstructures.files.left_out" + (original ? "" : ".nothing"), out.why()));
    }

    /** The same for the file's own screen, which also says what's wrong with one broken by hand since. */
    public static Standing standing(ResourceManager resources, Kind kind, ResourceLocation id, LootOverrides.View view) {
        Standing standing = standing(resources, kind, id);
        return view.status() == LootOverrides.Status.BROKEN ? standing.because(StructureFileCheck.check(kind, id, String.valueOf(view.current()))) : standing;
    }

    /** The file as the mods and datapacks have it, or null if none of them has it. */
    static String original(ResourceManager resources, Kind kind, ResourceLocation id) {
        return FILES.get(kind).original(resources, id);
    }

    /** Where a file is in a datapack. */
    public static ResourceLocation file(Kind kind, ResourceLocation id) {
        return StructureFileCheck.file(kind.folder(), id);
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
        Component wrong = StructureFileCheck.wrong(resources, kind, id, json);
        return wrong != null ? new Outcome(false, wrong) : FILES.get(kind).save(resources, id, json);
    }

    public static Outcome keep(ResourceManager resources, Kind kind, ResourceLocation id) {
        return FILES.get(kind).keep(resources, id);
    }

    /** Turns an edit off, unless it's of a file no mod has that another edit still names, which would be left without it. */
    public static Outcome remove(ResourceManager resources, Kind kind, ResourceLocation id) {
        if (has(kind, id) && view(resources, kind, id).original() == null) {
            ResourceLocation user = editNaming(resources, kind, id);
            if (user != null) {
                return new Outcome(false, Component.translatable("screen.justenoughstructures.files.still_used", user.toString()));
            }
        }
        return undoSave(kind, id);
    }

    /** Another edited file that names this one, or null if none does. */
    public static ResourceLocation editNaming(ResourceManager resources, Kind kind, ResourceLocation id) {
        ResourceLocation file = StructureFileCheck.file(kind.folder(), id);
        for (Kind other : Kind.values()) {
            for (ResourceLocation edited : statuses(resources, other).keySet()) {
                if (!(other == kind && edited.equals(id)) && named(resources, other, edited).contains(file)) {
                    return edited;
                }
            }
        }
        return null;
    }

    /** The edited files of a kind that the edit of a file names, or none if the file isn't edited. */
    public static Set<ResourceLocation> editsNamedBy(ResourceManager resources, Kind kind, ResourceLocation id, Kind wanted) {
        if (!has(kind, id)) {
            return Set.of();
        }
        Set<ResourceLocation> named = named(resources, kind, id);
        Set<ResourceLocation> out = new TreeSet<>(statuses(resources, wanted).keySet());
        out.removeIf(edited -> !named.contains(StructureFileCheck.file(wanted.folder(), edited)));
        return out;
    }

    private static Set<ResourceLocation> named(ResourceManager resources, Kind kind, ResourceLocation id) {
        String json = view(resources, kind, id).current();
        return json == null ? Set.of() : StructureFileCheck.names(kind, json);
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

    /** Turns an edit off without looking for others that name it, for one saved a moment ago that nothing uses yet. */
    public static Outcome undoSave(Kind kind, ResourceLocation id) {
        return FILES.get(kind).remove(id);
    }

    /** The mods an edit was made with that aren't here any more: see {@link DatapackOverrides#gone}. */
    static List<String> gone(Path root, Kind kind, ResourceLocation id) {
        return FILES.get(kind).gone(root, id);
    }

    // Forge and NeoForge let a tag's file take out what others put in. Fabric ignores that part.
    //? if fabric {
    private static final boolean TAGS_REMOVE = false;
    //?} else {
    /*private static final boolean TAGS_REMOVE = true;
    *///?}

    /**
     * A tag as every mod and datapack together make it, less JES's own edit, or null if none has it.
     * They each add to a tag rather than replace it, so the one on top alone isn't what the game uses.
     * It replaces, as an edit of it does: otherwise a biome taken out would still be put in by its mod.
     */
    private static String biomes(ResourceManager resources, ResourceLocation file) {
        Map<String, JsonElement> values = new LinkedHashMap<>();
        Map<String, JsonElement> removed = new LinkedHashMap<>();
        boolean any = false;
        for (Resource resource : resources.getResourceStack(file)) {
            String text = JesPack.ID.equals(resource.sourcePackId()) ? null : JsonFiles.textOf(resource);
            if (text == null) {
                continue;
            }
            JsonObject tag;
            Map<String, JsonElement> added;
            Map<String, JsonElement> takenOut;
            try {
                tag = JsonParser.parseString(text).getAsJsonObject();
                added = entries(tag, "values");
                takenOut = TAGS_REMOVE ? entries(tag, "remove") : Map.of();
            } catch (RuntimeException e) {
                // The game leaves out the whole of a file it can't read too.
                JesLog.debug("Couldn't read the tag {} from {}", file, resource.sourcePackId(), e);
                continue;
            }
            any = true;
            if (tag.get("replace") instanceof JsonPrimitive replace && replace.getAsBoolean()) {
                values.clear();
                removed.clear();
            }
            added.keySet().forEach(removed::remove);
            values.putAll(added);
            takenOut.keySet().forEach(values::remove);
            // A biome can be in it by way of another tag too, so taking it out has to stay in the file.
            if (values.keySet().stream().anyMatch(name -> name.startsWith("#")) || takenOut.keySet().stream().anyMatch(name -> name.startsWith("#"))) {
                removed.putAll(takenOut);
            }
        }
        if (!any) {
            return null;
        }
        JsonObject merged = new JsonObject();
        merged.addProperty("replace", true);
        merged.add("values", list(values));
        if (!removed.isEmpty()) {
            merged.add("remove", list(removed));
        }
        return merged.toString();
    }

    /** A tag file's entries by what they name. Throws if one isn't an entry, as then the game doesn't use the file. */
    private static Map<String, JsonElement> entries(JsonObject tag, String key) {
        Map<String, JsonElement> out = new LinkedHashMap<>();
        if (tag.has(key)) {
            for (JsonElement value : tag.getAsJsonArray(key)) {
                TagEntry entry = TagEntry.read(value);
                if (entry == null) {
                    throw new IllegalArgumentException("not a tag entry: " + value);
                }
                out.put(entry.name(), value);
            }
        }
        return out;
    }

    private static JsonArray list(Map<String, JsonElement> entries) {
        JsonArray out = new JsonArray();
        entries.values().forEach(out::add);
        return out;
    }
}
