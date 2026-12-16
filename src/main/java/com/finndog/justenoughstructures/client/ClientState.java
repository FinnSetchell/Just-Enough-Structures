package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.FileFormat;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.TrailingCommas;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;

/**
 * Browser settings that carry over to the next time it's opened, even after a restart: spin,
 * markers, ground, maximise, the Info tab's details, the loot sort order and the player's favourite
 * structures, which chest loot tabs the recipe viewers show, and the button beside them. Saved as the player uses the
 * browser, as JEI saves its state. The player's notes on structures are saved the same way, in a
 * separate file.
 */
public final class ClientState {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static boolean spin = true;
    public static boolean markers = true;
    public static boolean ground = true;
    public static boolean maximised;
    public static boolean details;
    public static boolean rarestFirst;
    /** Hides Pack tools for players who can use it but don't want to see it: no button, no popup icons, no marks on edited tables. */
    public static boolean hidePackTools;
    /**
     * Command only: JES adds nothing to the game until /jes open. No K key, no recipe viewer tabs, no
     * links in other mods' screens and no loot index asked for on joining. Pack tools changes still
     * apply. Set through {@code ChestLootTabs.setCommandOnly}, so the viewers update at once.
     */
    public static volatile boolean commandOnly;
    /** Whether the chest button at the bottom of the recipe viewer is shown. */
    public static boolean viewerButton = true;
    /** Whether the player has clicked that button, which then loses its "!" for good. */
    public static boolean viewerButtonClicked;
    /** Which chest loot tabs the recipe viewers show when another mod has one too. Set through {@code ChestLootTabs.choose}. */
    public static volatile ChestLoot chestLoot = ChestLoot.BOTH;
    /** Structure ids the player starred, shown at the top of the list in every world that has them. */
    public static final Set<String> favourites = new LinkedHashSet<>();
    /**
     * Player notes by structure id. Kept in notes.json, not state.json, because older versions rewrite
     * state.json and would drop them.
     */
    public static final Map<String, String> notes = new LinkedHashMap<>();
    /** Maximum note length, in characters. */
    public static final int NOTE_LIMIT = 2000;
    /** A setting that is on or off, by the key it's saved under in state.json. */
    private record Flag(String key, BooleanSupplier get, Consumer<Boolean> set) {
    }

    /** The settings that are on or off, in the order they're saved. */
    private static final List<Flag> FLAGS = List.of(
            new Flag("spin", () -> spin, value -> spin = value),
            new Flag("markers", () -> markers, value -> markers = value),
            new Flag("ground", () -> ground, value -> ground = value),
            new Flag("maximised", () -> maximised, value -> maximised = value),
            new Flag("details", () -> details, value -> details = value),
            new Flag("rarest_first", () -> rarestFirst, value -> rarestFirst = value),
            new Flag("hide_pack_tools", () -> hidePackTools, value -> hidePackTools = value),
            new Flag("command_only", () -> commandOnly, value -> commandOnly = value),
            new Flag("viewer_button", () -> viewerButton, value -> viewerButton = value),
            new Flag("viewer_button_clicked", () -> viewerButtonClicked, value -> viewerButtonClicked = value));
    private static boolean loaded;
    /** Files saved by a newer JES, which this version neither reads nor overwrites. */
    private static final Set<Path> newerFiles = new HashSet<>();
    /** State files with mistakes in them, which are left for their owner to fix. */
    private static final Set<Path> brokenFiles = new HashSet<>();
    /** What's wrong with the last state file read, or null. */
    private static volatile String broken;

    private ClientState() {
    }

    private static Path file() {
        return JustEnoughStructures.configDir().resolve("state.json");
    }

    private static Path notesFile() {
        return JustEnoughStructures.configDir().resolve("notes.json");
    }

    /** Which chest loot tabs the recipe viewers show. */
    public enum ChestLoot {
        /** JES's Found in structures and other mods' chest loot tabs, as without the setting. */
        BOTH,
        /** Found in structures, with other mods' chest loot tabs hidden. */
        JUST_ENOUGH_STRUCTURES,
        /** Other mods' chest loot tabs, without Found in structures. */
        OTHER_MODS;

        /** How it's written in state.json. */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The value written as {@code key}, or null if there's none. */
        public static ChestLoot of(String key) {
            for (ChestLoot value : values()) {
                if (value.key().equals(key)) {
                    return value;
                }
            }
            return null;
        }
    }

    /**
     * Reads the saved state and notes the first time the browser, the settings screen or a recipe
     * viewer needs them. Viewers load on threads of their own, so only one reads at a time.
     */
    public static synchronized void load() {
        if (!loaded) {
            loaded = true;
            read(file());
            readNotes(notesFile());
        }
    }

    /** Whether the player set JES to Command only. Reads the saved state first. Safe from any thread. */
    public static boolean isCommandOnly() {
        load();
        return commandOnly;
    }

    public static void save() {
        write(file());
    }

    /**
     * Reads the state file. A setting it leaves out keeps its default. A file that can't be read or
     * has a mistake in it isn't used at all: the game's log says what's wrong, every setting has its
     * default, and the file is never written over, so it stays as it is for its owner to fix.
     */
    public static void read(Path file) {
        if (!Files.exists(file)) {
            return;
        }
        List<String> problems = new ArrayList<>();
        JsonObject json = null;
        try {
            JsonElement parsed = JsonParser.parseString(TrailingCommas.strip(Files.readString(file)));
            if (parsed.isJsonObject()) {
                json = parsed.getAsJsonObject();
            } else {
                problems.add("it should be one { } section with the settings in it");
            }
        } catch (IOException e) {
            problems.add("it couldn't be read (" + e + ")");
        } catch (JsonParseException e) {
            problems.add("it isn't valid JSON (" + e.getMessage() + ")");
        }
        if (json != null && FileFormat.newer(json)) {
            newerFiles.add(file);
            try {
                FileFormat.check(json, file);
            } catch (IOException e) {
                // Said in the log; the file is left for the newer version.
            }
            return;
        }
        Map<Flag, Boolean> flags = new LinkedHashMap<>();
        ChestLoot loot = ChestLoot.BOTH;
        List<String> starred = new ArrayList<>();
        if (json != null) {
            for (Flag flag : FLAGS) {
                JsonElement value = json.get(flag.key());
                if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
                    flags.put(flag, value.getAsBoolean());
                } else if (value != null) {
                    problems.add(flag.key() + " should be true or false, not " + value);
                }
            }
            JsonElement chest = json.get("chest_loot_in_viewers");
            if (chest != null) {
                ChestLoot saved = chest.isJsonPrimitive() ? ChestLoot.of(chest.getAsString()) : null;
                if (saved != null) {
                    loot = saved;
                } else {
                    problems.add("chest_loot_in_viewers should be both, just_enough_structures or other_mods, not " + chest);
                }
            }
            JsonElement favs = json.get("favourites");
            if (favs != null && favs.isJsonArray()) {
                for (JsonElement id : favs.getAsJsonArray()) {
                    if (id.isJsonPrimitive() && id.getAsJsonPrimitive().isString() && ResourceLocation.tryParse(id.getAsString()) != null) {
                        starred.add(id.getAsString());
                    } else {
                        problems.add(id + " in favourites isn't a structure id");
                    }
                }
            } else if (favs != null) {
                problems.add("favourites should be a list of structure ids, not " + favs);
            }
        }
        defaults();
        if (!problems.isEmpty()) {
            brokenFiles.add(file);
            String problem = file + " has " + (problems.size() == 1 ? "a mistake" : problems.size() + " mistakes") + ": " + String.join("; ", problems);
            broken = problem;
            JesLog.errorOnce("settings-unreadable", "{}. Fix or delete it. Until then the browser uses its default settings and doesn't save them.", problem);
            return;
        }
        brokenFiles.remove(file);
        broken = null;
        flags.forEach((flag, value) -> flag.set().accept(value));
        chestLoot = loot;
        favourites.addAll(starred);
    }

    /** Every setting in the state file as it is before anything is read or changed. */
    private static void defaults() {
        spin = true;
        markers = true;
        ground = true;
        maximised = false;
        details = false;
        rarestFirst = false;
        hidePackTools = false;
        commandOnly = false;
        viewerButton = true;
        viewerButtonClicked = false;
        chestLoot = ChestLoot.BOTH;
        favourites.clear();
    }

    /** What's wrong with state.json when it couldn't be used, for the settings screen to say, or null. */
    public static String broken() {
        return broken;
    }

    public static void write(Path file) {
        if (newerFiles.contains(file) || brokenFiles.contains(file)) {
            return;
        }
        JsonObject json = new JsonObject();
        json.addProperty(FileFormat.KEY, FileFormat.CURRENT);
        for (Flag flag : FLAGS) {
            json.addProperty(flag.key(), flag.get().getAsBoolean());
        }
        json.addProperty("chest_loot_in_viewers", chestLoot.key());
        JsonArray starred = new JsonArray();
        favourites.forEach(starred::add);
        json.add("favourites", starred);
        try {
            Files.createDirectories(file.getParent());
            SafeFiles.write(file, GSON.toJson(json));
        } catch (IOException e) {
            JesLog.warnOnce("settings-unsaved", "Couldn't save the browser's settings to {}: {}", file, e.toString());
            JesLog.debug("Couldn't save {}", file, e);
        }
    }

    /** Stars or unstars a structure, and saves at once. */
    public static void toggleFavourite(ResourceLocation id) {
        if (!favourites.remove(id.toString())) {
            favourites.add(id.toString());
        }
        save();
    }

    public static boolean isFavourite(ResourceLocation id) {
        return favourites.contains(id.toString());
    }

    /** What the player wrote about a structure, or an empty string. */
    public static String note(ResourceLocation id) {
        return notes.getOrDefault(id.toString(), "");
    }

    /** Sets the player's note on a structure, or removes it when blank, and saves if it changed. */
    public static void setNote(ResourceLocation id, String text) {
        String kept = kept(text);
        if (kept.equals(note(id))) {
            return;
        }
        if (kept.isEmpty()) {
            notes.remove(id.toString());
        } else {
            notes.put(id.toString(), kept);
        }
        writeNotes(notesFile());
    }

    /** Normalises a note: empty if blank, trailing whitespace stripped, and cut to {@link #NOTE_LIMIT} characters. */
    public static String kept(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String kept = text.stripTrailing();
        return kept.length() > NOTE_LIMIT ? kept.substring(0, NOTE_LIMIT) : kept;
    }

    /** Reads the notes file. If it's missing or unreadable, the current notes stay. Notes whose key isn't an id are skipped. */
    public static void readNotes(Path file) {
        if (!Files.exists(file)) {
            return;
        }
        try {
            JsonObject json = GSON.fromJson(TrailingCommas.strip(Files.readString(file)), JsonObject.class);
            if (FileFormat.newer(json)) {
                newerFiles.add(file);
            }
            FileFormat.check(json, file);
            if (json != null && json.has("notes") && json.get("notes").isJsonObject()) {
                notes.clear();
                for (Map.Entry<String, JsonElement> note : json.getAsJsonObject("notes").entrySet()) {
                    if (note.getValue().isJsonPrimitive() && ResourceLocation.tryParse(note.getKey()) != null) {
                        String text = kept(note.getValue().getAsString());
                        if (!text.isEmpty()) {
                            notes.put(note.getKey(), text);
                        }
                    }
                }
            }
        } catch (IOException | JsonParseException | IllegalStateException e) {
            JesLog.warnOnce("notes-unreadable", "Couldn't read the notes written in the browser in {}: {}", file, e.toString());
            JesLog.debug("Couldn't read {}, keeping the notes as they were", file, e);
        }
    }

    public static void writeNotes(Path file) {
        if (newerFiles.contains(file)) {
            return;
        }
        JsonObject written = new JsonObject();
        notes.forEach(written::addProperty);
        JsonObject json = new JsonObject();
        json.addProperty(FileFormat.KEY, FileFormat.CURRENT);
        json.add("notes", written);
        try {
            Files.createDirectories(file.getParent());
            SafeFiles.write(file, GSON.toJson(json));
        } catch (IOException e) {
            JesLog.warnOnce("notes-unsaved", "Couldn't save the notes written in the browser to {}", file, e);
        }
    }

}
