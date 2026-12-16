package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.FileFormat;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.TrailingCommas;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * The server owner's settings, from {@code config/justenoughstructures/server.json5}: structures to
 * keep out of the browser, who can find and teleport to them, and who can use Pack tools. Read when
 * the server starts and again on /reload.
 */
public final class ServerConfig {
    public static final String FILE_NAME = "server.json5";

    private static final Gson GSON = new Gson();
    private static final String TEMPLATE = """
            // Just Enough Structures server settings. Changes apply after /reload or a restart.
            {
              // Which version of this file's layout it is, for Just Enough Structures itself. Leave it as it is.
              "format": 1,

              // Structures to leave out of the browser. They can't be previewed or located and their
              // loot isn't listed, so nothing gives them away. Use a structure's id, or "modid:*" for
              // everything from one mod. For example: ["minecraft:ancient_city", "somemod:*"]
              "hidden": %s,

              // Who can use the locate button, as a vanilla permission level: 0 is everyone, 2 is the
              // same as /locate. /op gives level 4, and so does singleplayer with cheats on.
              "locate_permission": %s,

              // Who can Ctrl-click it to teleport there. 2 is the same as /tp.
              "teleport_permission": %s,

              // False keeps where every structure's loot is out of the browser: no chest markers and
              // no opening chests in the preview. What the loot can be is still listed. A structure's
              // own datapack file can hide just its loot instead.
              "show_loot_locations": %s,

              // Who can use Pack tools on this server: editing loot tables, chests and spawners and
              // hiding structures. Anyone a permissions mod gives the justenoughstructures.pack_tools
              // permission can, and so can anyone with the level below. In singleplayer, having
              // cheats on is enough.
              "pack_tools": {%s
                // A permission level that also gets it: -1 for none, or 0 to 4. /op gives level 4
                // unless op-permission-level in server.properties says otherwise, so any level here
                // lets every operator in.
                "permission_level": %s
              },

              // False stops using the containers pointed at other loot tables, the spawners given other
              // mobs and the blocks changed in structure pieces, so every structure is as its mod made
              // it. They're kept in loot_overrides/containers.json, spawners.json and blocks.json, and
              // used again when this is true.
              "container_changes": %s
            }
            """;

    /** What {@link #get()} returns until a file is read, for a file with mistakes in it, and the default for anything a file leaves out. */
    public static final Settings DEFAULTS = new Settings(Set.of(), Set.of(), 2, 2, true, PackTools.NONE, true);

    private static volatile Settings current = DEFAULTS;

    private ServerConfig() {
    }

    /**
     * @param hiddenStructures single structures that are hidden
     * @param hiddenMods       namespaces whose every structure is hidden
     */
    public record Settings(Set<ResourceLocation> hiddenStructures, Set<String> hiddenMods, int locatePermission, int teleportPermission,
                           boolean showLootLocations, PackTools packTools, boolean containerChanges) {
        public Settings(Set<ResourceLocation> hiddenStructures, Set<String> hiddenMods, int locatePermission, int teleportPermission,
                        boolean showLootLocations, PackTools packTools) {
            this(hiddenStructures, hiddenMods, locatePermission, teleportPermission, showLootLocations, packTools, true);
        }

        public boolean hides(ResourceLocation id) {
            return hiddenMods.contains(id.getNamespace()) || hiddenStructures.contains(id);
        }

        public Settings withHidden(Set<ResourceLocation> structures, Set<String> mods) {
            return new Settings(structures, mods, locatePermission, teleportPermission, showLootLocations, packTools, containerChanges);
        }

        public Settings withLocatePermission(int level) {
            return new Settings(hiddenStructures, hiddenMods, level, teleportPermission, showLootLocations, packTools, containerChanges);
        }

        public Settings withTeleportPermission(int level) {
            return new Settings(hiddenStructures, hiddenMods, locatePermission, level, showLootLocations, packTools, containerChanges);
        }

        public Settings withShowLootLocations(boolean show) {
            return new Settings(hiddenStructures, hiddenMods, locatePermission, teleportPermission, show, packTools, containerChanges);
        }

        public Settings withPackTools(PackTools tools) {
            return new Settings(hiddenStructures, hiddenMods, locatePermission, teleportPermission, showLootLocations, tools, containerChanges);
        }

        public Settings withContainerChanges(boolean use) {
            return new Settings(hiddenStructures, hiddenMods, locatePermission, teleportPermission, showLootLocations, packTools, use);
        }
    }

    /**
     * Who can use Pack tools besides anyone a permissions mod allows: anyone with
     * {@code permissionLevel}, or nobody else at -1. {@code players} are names a file written before
     * 1.4.0 lists, still let in so nobody loses access; nothing offers the list any more.
     */
    public record PackTools(List<String> players, int permissionLevel) {
        public static final PackTools NONE = new PackTools(List.of(), -1);

        public static PackTools level(int permissionLevel) {
            return new PackTools(List.of(), permissionLevel);
        }
    }

    public static Settings get() {
        return current;
    }

    /** Swaps the settings in place of the file's, for tests. */
    public static void set(Settings settings) {
        current = settings;
    }

    public static boolean hides(ResourceLocation id) {
        return current.hides(id);
    }

    public static Path file() {
        return JustEnoughStructures.configDir().resolve(FILE_NAME);
    }

    /**
     * A settings file with mistakes in it: each one, naming the setting and what's wrong. Nothing in
     * such a file is used, and nothing is saved over it, until its owner fixes it.
     */
    public static final class Invalid extends IOException {
        private final List<String> problems;

        Invalid(String source, List<String> problems) {
            super(source + " has " + (problems.size() == 1 ? "a mistake" : problems.size() + " mistakes") + ": " + String.join("; ", problems));
            this.problems = List.copyOf(problems);
        }

        public List<String> problems() {
            return problems;
        }
    }

    /** Reads the file in the config folder, writing a commented one first if there isn't one. */
    public static Settings load() {
        return load(file());
    }

    /**
     * The same for any file. A file that can't be read or has a mistake in it isn't used at all:
     * the game's log says what's wrong, once, and the default settings are used until it's fixed
     * and read again by /reload or a restart. The file itself is left as it is.
     */
    public static Settings load(Path file) {
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                SafeFiles.write(file, render(DEFAULTS));
            }
            JsonObject json = object(file.toString(), Files.readString(file));
            current = settings(json, file.toString(), true);
            addMissingSettings(file, json, current);
        } catch (IOException e) {
            String problem = e instanceof Invalid ? e.getMessage() : "couldn't read " + file + ": " + e;
            JesLog.errorOnce(brokenKey(file.toString(), problem), "{}. Fix it, then run /reload. Until then Just Enough Structures uses "
                    + "its default settings.", problem);
            current = DEFAULTS;
        }
        return current;
    }

    /** The log key of the error a broken settings file gives, for the game tests. */
    public static String brokenKey(String source, String problem) {
        return "settings-broken|" + source + "|" + problem;
    }

    /** Every setting the file has, in the order it lists them. */
    private static final List<String> KEYS = List.of("format", "hidden", "locate_permission", "teleport_permission", "show_loot_locations",
            "pack_tools", "container_changes");

    /**
     * A file written by an older version doesn't have the settings added since, so its owner can't
     * see them to change them. It's written again from the template, with its comments and the
     * owner's own values, and the file as it was is kept beside it. Only a file with no mistakes in
     * it gets here.
     */
    private static void addMissingSettings(Path file, JsonObject json, Settings settings) {
        List<String> missing = KEYS.stream().filter(key -> !json.has(key)).toList();
        if (missing.isEmpty() || FileFormat.newer(json)) {
            return;
        }
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".old"), StandardCopyOption.REPLACE_EXISTING);
            SafeFiles.write(file, render(settings));
            JesLog.debug("Added {} to {}, keeping the old file as {}.old", missing, file, file.getFileName());
        } catch (IOException e) {
            JesLog.debug("Couldn't add {} to {}", missing, file, e);
        }
    }

    /**
     * The settings in the file, without applying them: the defaults if there's no file. A file that
     * can't be read throws, as an {@link Invalid} when it has mistakes in it.
     */
    public static Settings read(Path file) throws IOException {
        return Files.exists(file) ? settings(object(file.toString(), Files.readString(file)), file.toString(), false) : DEFAULTS;
    }

    /**
     * Writes these settings to the file, comments and all. The server picks them up on /reload. A
     * file that can't be read or has mistakes in it is never written over: this throws instead, so
     * its owner's file stays as they wrote it. The names in pack_tools.players are the file's own,
     * whatever these settings have: nothing offers that list any more, so only its owner changes it.
     */
    public static void save(Path file, Settings settings) throws IOException {
        List<String> listed = List.of();
        if (Files.exists(file)) {
            JsonObject existing = object(file.toString(), Files.readString(file));
            FileFormat.check(existing, file);
            listed = settings(existing, file.toString(), false).packTools().players();
        }
        Files.createDirectories(file.getParent());
        SafeFiles.write(file, render(settings.withPackTools(new PackTools(listed, settings.packTools().permissionLevel()))));
    }

    /** The settings file with these values in it. */
    public static String render(Settings settings) {
        List<String> hidden = new ArrayList<>();
        settings.hiddenMods().stream().sorted().forEach(mod -> hidden.add(mod + ":*"));
        settings.hiddenStructures().stream().map(ResourceLocation::toString).sorted().forEach(hidden::add);
        List<String> players = settings.packTools().players();
        // Only a file that already lists names keeps them, with a note on what to use instead.
        String listed = players.isEmpty() ? "" : "\n    // No longer offered. These players keep Pack tools, but set a permission level"
                + "\n    // below or give them the permission with a permissions mod instead."
                + "\n    \"players\": " + GSON.toJson(players) + ",";
        return TEMPLATE.formatted(GSON.toJson(hidden), settings.locatePermission(), settings.teleportPermission(), settings.showLootLocations(),
                listed, settings.packTools().permissionLevel(), settings.containerChanges());
    }

    /**
     * Reads the settings, taking comments and trailing commas, as JSON5 does. A setting that's
     * missing has its default; one that's wrong makes the whole text an {@link Invalid}, naming
     * every mistake.
     */
    public static Settings parse(String text, String source) throws Invalid {
        return settings(object(source, text), source, false);
    }

    /** The text as JSON, or an Invalid if it isn't an object. */
    private static JsonObject object(String source, String text) throws Invalid {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(TrailingCommas.strip(text));
        } catch (JsonParseException e) {
            throw new Invalid(source, List.of("it isn't valid JSON5 (" + e.getMessage() + ")"));
        }
        if (!parsed.isJsonObject()) {
            throw new Invalid(source, List.of("it should be one { } section with the settings in it"));
        }
        return parsed.getAsJsonObject();
    }

    /**
     * Each setting in the file, or its default where it's missing. With {@code report}, the server
     * reading its own file, a file that still lists players by name says so in the log.
     */
    private static Settings settings(JsonObject json, String source, boolean report) throws Invalid {
        List<String> problems = new ArrayList<>();
        Set<ResourceLocation> structures = new LinkedHashSet<>();
        Set<String> mods = new LinkedHashSet<>();
        JsonElement hidden = json.get("hidden");
        if (hidden != null && hidden.isJsonArray()) {
            for (JsonElement element : hidden.getAsJsonArray()) {
                String entry = element.isJsonPrimitive() && element.getAsJsonPrimitive().isString() ? element.getAsString().trim() : "";
                String mod = entry.endsWith(":*") ? entry.substring(0, entry.length() - 2) : null;
                ResourceLocation id = entry.isEmpty() || mod != null ? null : ResourceLocation.tryParse(entry);
                if (mod != null && isMod(mod)) {
                    mods.add(mod);
                } else if (id != null) {
                    structures.add(id);
                } else {
                    problems.add(element + " in hidden isn't a structure id or modid:*");
                }
            }
        } else if (hidden != null) {
            problems.add("hidden should be a list, like [\"minecraft:ancient_city\"], not " + hidden);
        }
        int locate = level(json, "locate_permission", DEFAULTS.locatePermission(), 0, "", problems);
        int teleport = level(json, "teleport_permission", DEFAULTS.teleportPermission(), 0, "", problems);
        boolean showLoot = flag(json, "show_loot_locations", DEFAULTS.showLootLocations(), problems);
        PackTools packTools = packTools(json.get("pack_tools"), problems);
        boolean containers = flag(json, "container_changes", DEFAULTS.containerChanges(), problems);
        if (!problems.isEmpty()) {
            throw new Invalid(source, problems);
        }
        if (report && !packTools.players().isEmpty()) {
            JesLog.warnOnce(listedKey(source), "{}: pack_tools.players is no longer offered. The players listed there keep Pack tools, but set "
                    + "pack_tools.permission_level or give them the {} permission with a permissions mod instead", source, PackToolsAccess.NODE);
        }
        return new Settings(Set.copyOf(structures), Set.copyOf(mods), locate, teleport, showLoot, packTools, containers);
    }

    /** The log key of the warning that a file still lists players by name, for the game tests. */
    public static String listedKey(String source) {
        return "pack-tools-players|" + source;
    }

    /** Whether a mod id can be one, for {@code modid:*} in hidden. */
    public static boolean isMod(String mod) {
        return !mod.isEmpty() && ResourceLocation.tryParse(mod + ":any") != null;
    }

    private static boolean flag(JsonObject json, String key, boolean fallback, List<String> problems) {
        JsonElement value = json.get(key);
        if (value == null) {
            return fallback;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
            return value.getAsBoolean();
        }
        problems.add(key + " should be true or false, not " + value);
        return fallback;
    }

    /** The pack_tools section: a level from -1 to 4, and the names a file from before 1.4.0 can still list. */
    private static PackTools packTools(JsonElement value, List<String> problems) {
        if (value == null) {
            return DEFAULTS.packTools();
        }
        if (!value.isJsonObject()) {
            problems.add("pack_tools should be a section, like {\"permission_level\": -1}, not " + value);
            return DEFAULTS.packTools();
        }
        JsonObject section = value.getAsJsonObject();
        List<String> players = new ArrayList<>();
        JsonElement names = section.get("players");
        if (names != null && names.isJsonArray()) {
            for (JsonElement name : names.getAsJsonArray()) {
                String text = name.isJsonPrimitive() && name.getAsJsonPrimitive().isString() ? name.getAsString().trim() : "";
                if (!isPlayerName(text)) {
                    problems.add(name + " in pack_tools.players isn't a player's name");
                } else if (players.stream().noneMatch(text::equalsIgnoreCase)) {
                    players.add(text);
                }
            }
        } else if (names != null) {
            problems.add("pack_tools.players should be a list of names, not " + names);
        }
        int level = level(section, "permission_level", DEFAULTS.packTools().permissionLevel(), -1, "pack_tools.", problems);
        return new PackTools(List.copyOf(players), level);
    }

    /** Letters, digits and underscores, 1 to 16 of them, as Minecraft allows. */
    public static boolean isPlayerName(String name) {
        return name.matches("[A-Za-z0-9_]{1,16}");
    }

    /** A permission level from {@code lowest} to 4, under {@code key} in a section whose path is {@code prefix}. */
    private static int level(JsonObject json, String key, int fallback, int lowest, String prefix, List<String> problems) {
        JsonElement value = json.get(key);
        if (value == null) {
            return fallback;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            double level = value.getAsDouble();
            if (level == Math.rint(level) && level >= lowest && level <= 4) {
                return (int) level;
            }
        }
        problems.add(prefix + key + " should be a permission level from " + (lowest < 0 ? "-1 for none, or 0" : "0") + " to 4, not " + value);
        return fallback;
    }
}
