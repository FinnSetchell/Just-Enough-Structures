package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.FileFormat;
import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.TrailingCommas;
import com.finndog.justenoughstructures.overrides.LootOverrides.Status;
import com.finndog.justenoughstructures.overrides.LootOverrides.View;
import com.google.common.hash.Hashing;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Overrides of one kind of datapack file, saved in the {@link JesPack}. An override the game can't
 * load is refused when saving. Each remembers the file it was made from, so if the mod changes or
 * drops that file, the override is flagged instead of being silently kept or thrown away.
 */
final class DatapackOverrides {
    private static final String META = "overrides.json";
    /** The base recorded for an override of a file no mod had, so there's nothing to compare with. */
    private static final String NO_ORIGINAL = "none";

    /**
     * A kind of file: its folder under each namespace, its name in the log, what's wrong with a draft
     * of it (null if nothing), and what notes a saved one as waiting to be used. {@code merged} reads
     * the original where the game joins every pack's file into one, as for tags, or is null where the
     * one on top is used. {@code inFolder} keeps what's remembered about a file under its folder too, as
     * a structure and its set often share an id; loot tables, which came first, are kept by id alone.
     */
    record Kind(String folder, String name, BiFunction<ResourceLocation, String, Component> check, Consumer<ResourceLocation> waiting,
                BiFunction<ResourceManager, ResourceLocation, String> merged, boolean inFolder) {
        /** What the metadata calls a file. */
        private String key(ResourceLocation id) {
            return inFolder ? folder + "|" + id : id.toString();
        }

        /** Where a copy of a file goes in one of the pack's own folders. */
        private Path copy(Path in, ResourceLocation id) {
            return (inFolder ? in.resolve(folder.replace('/', '_')) : in).resolve(id.getNamespace()).resolve(id.getPath() + ".json");
        }
    }

    private final Kind kind;

    DatapackOverrides(Kind kind) {
        this.kind = kind;
    }

    Path file(Path root, ResourceLocation id) {
        return JesPack.inside(root, root.resolve("data").resolve(id.getNamespace()).resolve(kind.folder()).resolve(id.getPath() + ".json"));
    }

    /** Whether an override of the file is saved, whether or not it has been loaded yet. */
    boolean has(ResourceLocation id) {
        return Ids.fileSafe(id) && Files.exists(file(JesPack.folder(), id));
    }

    View view(ResourceManager resources, ResourceLocation id) {
        if (!Ids.fileSafe(id)) {
            return new View(id, null, null, null, Status.NONE);
        }
        String original = original(resources, id);
        Path root = JesPack.folder();
        Path file = file(root, id);
        if (!Files.exists(file)) {
            return new View(id, original, original, null, Status.NONE);
        }
        String override;
        try {
            override = Files.readString(file);
        } catch (IOException e) {
            return new View(id, original, original, null, Status.BROKEN);
        }
        String base = base(id);
        Status status;
        if (kind.check().apply(id, override) != null) {
            status = Status.BROKEN;
        } else if (original == null) {
            // A file made from scratch has no original, which is expected.
            status = NO_ORIGINAL.equals(base) ? Status.ACTIVE : Status.ORIGINAL_MISSING;
        } else if (!hash(original).equals(base)) {
            status = Status.ORIGINAL_CHANGED;
        } else {
            status = Status.ACTIVE;
        }
        return new View(id, override, original, baseText(root, id), status);
    }

    /** Every file with an override and its status. */
    Map<ResourceLocation, Status> statuses(ResourceManager resources) {
        Map<ResourceLocation, Status> out = new TreeMap<>();
        Path data = JesPack.folder().resolve("data");
        if (!Files.isDirectory(data)) {
            return out;
        }
        try (Stream<Path> files = Files.walk(data)) {
            files.filter(f -> f.toString().endsWith(".json")).forEach(f -> {
                // data/<namespace>/<folder>/<path>.json
                Path relative = data.relativize(f);
                String path = JesPack.under(relative, kind.folder());
                if (path == null) {
                    return;
                }
                ResourceLocation id = ResourceLocation.tryParse(relative.getName(0) + ":" + path.substring(0, path.length() - 5));
                if (id != null) {
                    out.put(id, view(resources, id).status());
                }
            });
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't list the {} overrides in {}", kind.name(), data, e);
        }
        return out;
    }

    /** The file as the mods and datapacks have it, leaving out any override, or null if none of them has it. */
    String original(ResourceManager resources, ResourceLocation id) {
        ResourceLocation location = Ids.of(id.getNamespace(), kind.folder() + "/" + id.getPath() + ".json");
        if (kind.merged() != null) {
            return kind.merged().apply(resources, location);
        }
        List<Resource> stack = resources.getResourceStack(location);
        // Lowest priority first, so the last one not from the JES pack is what the game would use without it.
        for (int i = stack.size() - 1; i >= 0; i--) {
            Resource resource = stack.get(i);
            if (JesPack.ID.equals(resource.sourcePackId())) {
                continue;
            }
            try (InputStream in = resource.open()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                JesLog.debug("Couldn't read the {} file {} from {}", kind.name(), id, resource.sourcePackId(), e);
                return null;
            }
        }
        return null;
    }

    /** Saves an edit, remembering the file it was made from. It applies after /reload, and waits for one in Pack tools. */
    Outcome save(ResourceManager resources, ResourceLocation id, String json) {
        if (!Ids.fileSafe(id)) {
            return refused(Component.translatable("screen.justenoughstructures.override.bad_id", id.toString()));
        }
        Component problem = kind.check().apply(id, json);
        if (problem != null) {
            return refused(problem);
        }
        Path root = JesPack.folder();
        Path file = file(root, id);
        try {
            JesPack.ensurePack(root);
            // Write the metadata and original first, so an unreadable metadata file stops the save
            // before the file changes. The file is written last.
            String original = original(resources, id);
            JsonObject meta = readMeta(root);
            JsonObject entry = new JsonObject();
            entry.addProperty("base", original == null ? NO_ORIGINAL : hash(original));
            entry.addProperty("saved", Instant.now().toString());
            if (kind.inFolder()) {
                entry.add("mods", mods(id, JsonParser.parseString(json)));
            }
            meta.add(kind.key(id), entry);
            writeBaseText(root, id, original);
            writeMeta(root, meta);
            JsonFiles.write(file, JsonParser.parseString(json));
        } catch (IOException | RuntimeException e) {
            JustEnoughStructures.LOGGER.warn("Couldn't save the {} override for {}: {}", kind.name(), id, e.toString());
            JesLog.debug("Couldn't save the {} override for {}", kind.name(), id, e);
            return refused(Component.translatable("screen.justenoughstructures.override.save_failed", message(e)));
        }
        kind.waiting().accept(id);
        return new Outcome(true, Component.translatable("screen.justenoughstructures.override.saved"));
    }

    /** Keeps an override as it is after its original changed, and stops flagging it until it changes again. */
    Outcome keep(ResourceManager resources, ResourceLocation id) {
        Path root = JesPack.folder();
        if (!Ids.fileSafe(id) || !Files.exists(file(root, id))) {
            return refused(Component.translatable("screen.justenoughstructures.override.none"));
        }
        String original = original(resources, id);
        try {
            JsonObject meta = readMeta(root);
            JsonObject entry = meta.has(kind.key(id)) && meta.get(kind.key(id)).isJsonObject()
                    ? meta.getAsJsonObject(kind.key(id)) : new JsonObject();
            entry.addProperty("base", original == null ? NO_ORIGINAL : hash(original));
            meta.add(kind.key(id), entry);
            writeMeta(root, meta);
            writeBaseText(root, id, original);
        } catch (IOException | RuntimeException e) {
            return refused(Component.translatable("screen.justenoughstructures.override.save_failed", message(e)));
        }
        return new Outcome(true, Component.translatable("screen.justenoughstructures.override.kept"));
    }

    /**
     * Turns an override off, from the next /reload, which it waits for in Pack tools. The file is moved
     * aside into a dated folder, never deleted, so an override removed by mistake can always be put back.
     */
    Outcome remove(ResourceLocation id) {
        Path root = JesPack.folder();
        if (!Ids.fileSafe(id)) {
            return refused(Component.translatable("screen.justenoughstructures.override.none"));
        }
        Path file = file(root, id);
        if (!Files.exists(file)) {
            return refused(Component.translatable("screen.justenoughstructures.override.none"));
        }
        Path kept = JesPack.inside(root, kind.copy(root.resolve("removed").resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))), id));
        try {
            Files.createDirectories(kept.getParent());
            Files.move(file, kept, StandardCopyOption.REPLACE_EXISTING);
            JsonObject meta = readMeta(root);
            meta.remove(kind.key(id));
            writeMeta(root, meta);
        } catch (IOException | RuntimeException e) {
            return refused(Component.translatable("screen.justenoughstructures.override.save_failed", message(e)));
        }
        kind.waiting().accept(id);
        return new Outcome(true, Component.translatable("screen.justenoughstructures.override.removed", root.relativize(kept).toString().replace('\\', '/')));
    }

    private static Outcome refused(Component message) {
        return new Outcome(false, message);
    }

    private String base(ResourceLocation id) {
        try {
            JsonObject meta = readMeta(JesPack.folder());
            JsonElement entry = meta.get(kind.key(id));
            return entry != null && entry.isJsonObject() && entry.getAsJsonObject().has("base")
                    ? entry.getAsJsonObject().get("base").getAsString() : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * A copy of the original an override was made from, kept next to it. Merging what the mod changed
     * since needs to know what the file was then, not only that it's different now.
     */
    private Path baseFile(Path root, ResourceLocation id) {
        return JesPack.inside(root, kind.copy(root.resolve("originals"), id));
    }

    private void writeBaseText(Path root, ResourceLocation id, String original) throws IOException {
        Path file = baseFile(root, id);
        if (original == null) {
            Files.deleteIfExists(file);
            return;
        }
        Files.createDirectories(file.getParent());
        SafeFiles.write(file, original);
    }

    private String baseText(Path root, ResourceLocation id) {
        Path file = baseFile(root, id);
        try {
            return Files.exists(file) ? Files.readString(file) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** The loaded mods a file has to do with: the one it's from, and those whose content it names. */
    private static JsonArray mods(ResourceLocation id, JsonElement json) {
        TreeSet<String> named = new TreeSet<>();
        named.add(id.getNamespace());
        namespaces(json, named);
        JsonArray out = new JsonArray();
        named.stream().filter(JustEnoughStructures.modVersions()::containsKey).filter(mod -> !mod.equals("minecraft")).forEach(out::add);
        return out;
    }

    private static void namespaces(JsonElement json, TreeSet<String> out) {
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

    /**
     * The mods an edit was saved with that aren't loaded any more. What they added is gone with them, and
     * a structure file that names something gone keeps the world from opening.
     */
    List<String> gone(Path root, ResourceLocation id) {
        List<String> out = new ArrayList<>();
        try {
            if (readMeta(root).get(kind.key(id)) instanceof JsonObject entry && entry.get("mods") instanceof JsonArray mods) {
                mods.forEach(mod -> {
                    if (!JustEnoughStructures.modVersions().containsKey(mod.getAsString())) {
                        out.add(mod.getAsString());
                    }
                });
            }
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't read which mods the edit of {} was made with", id, e);
        }
        return out;
    }

    private static JsonObject readMeta(Path root) throws IOException {
        Path file = root.resolve(META);
        if (!Files.exists(file)) {
            return new JsonObject();
        }
        JsonElement json = JsonParser.parseString(TrailingCommas.strip(Files.readString(file)));
        JsonObject meta = json.isJsonObject() ? json.getAsJsonObject() : new JsonObject();
        FileFormat.check(meta, file);
        return meta;
    }

    private static void writeMeta(Path root, JsonObject meta) throws IOException {
        JsonFiles.writeStamped(root.resolve(META), meta);
    }

    /** A fingerprint of a file that ignores spacing, so reformatting a file isn't taken as a change. */
    private static String hash(String json) {
        String normalised;
        try {
            normalised = JsonParser.parseString(json).toString();
        } catch (JsonParseException e) {
            normalised = json;
        }
        return Hashing.sha256().hashString(normalised, StandardCharsets.UTF_8).toString();
    }

    /** An exception's message, or its kind if it has none. */
    static String message(Exception e) {
        String message = e.getMessage();
        return message == null ? e.getClass().getSimpleName() : message;
    }
}
