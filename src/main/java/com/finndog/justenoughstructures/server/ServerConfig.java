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
import java.util.TreeSet;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.helpers.MessageFormatter;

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

    /** What {@link #get()} returns until a file is read, and the default for anything a file leaves out. */
    public static final Settings DEFAULTS = new Settings(Set.of(), Set.of(), 2, 2, true, PackTools.NONE, true);

    private static volatile Settings current = DEFAULTS;
    /** Whether the settings in use were read from the file since the server started. */
    private static volatile boolean inUseFromFile;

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

    /** Reads the file in the config folder when the server starts. See {@link #start(Path)}. */
    public static Settings start() {
        return start(file());
    }

    /**
     * Reads the file when the server starts. Nothing read from it is in use yet, so a file that can't
     * be read gives the defaults.
     */
    public static Settings start(Path file) {
        inUseFromFile = false;
        return load(file);
    }

    /** Reads the file in the config folder, writing a commented one first if there isn't one. */
    public static Settings load() {
        return load(file());
    }

    /**
     * The same for any file. Once settings read from it are in use, a file that can't be read keeps
     * them, so a mistake made before a /reload doesn't show hidden structures again or change who can
     * use Pack tools. Before that it gives the defaults. The log says which.
     */
    public static Settings load(Path file) {
        String text;
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                SafeFiles.write(file, render(DEFAULTS));
            }
            text = Files.readString(file);
        } catch (IOException e) {
            String kept = keepOrReset();
            JesLog.warnOnce("read:" + file + "|" + e + "|" + kept, "Couldn't read {}, {}: {}", file, kept, e.toString());
            JesLog.debug("Couldn't read {}", file, e);
            return current;
        }
        JsonObject json;
        try {
            json = object(text);
        } catch (JsonParseException e) {
            String kept = keepOrReset();
            problem(true, file.toString(), "{} isn't valid, {}: {}", file, kept, e.getMessage());
            return current;
        }
        current = settings(json, file.toString(), true);
        inUseFromFile = true;
        addMissingSettings(file, json, current);
        return current;
    }

    /**
     * For a file that can't be read: keeps the settings in use if they came from it, or else uses
     * the defaults. Says which, for the log.
     */
    private static String keepOrReset() {
        if (inUseFromFile) {
            return "keeping the settings already in use";
        }
        current = DEFAULTS;
        return "using the default settings";
    }

    /** Every setting the file has, in the order it lists them. */
    private static final List<String> KEYS = List.of("format", "hidden", "locate_permission", "teleport_permission", "show_loot_locations",
            "pack_tools", "container_changes");

    /**
     * A file written by an older version doesn't have the settings added since, so its owner can't
     * see them to change them. It's written again from the template, with its comments and the
     * owner's own values, and the file as it was is kept beside it. A file that doesn't read is left
     * alone for its owner to fix.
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

    /** The settings in the file, without applying them. The defaults if there's no file or it can't be read. */
    public static Settings read(Path file) {
        try {
            return Files.exists(file) ? parse(Files.readString(file), file.toString(), false) : DEFAULTS;
        } catch (IOException e) {
            JesLog.debug("Couldn't read {}", file, e);
            return DEFAULTS;
        }
    }

    /**
     * Writes these settings to the file, comments and all. The server picks them up on /reload. The
     * names in pack_tools.players are the file's own, whatever these settings have: nothing offers
     * that list any more, so only its owner changes it, by hand.
     */
    public static void save(Path file, Settings settings) throws IOException {
        List<String> listed = List.of();
        if (Files.exists(file)) {
            try {
                JsonObject existing = object(Files.readString(file));
                FileFormat.check(existing, file);
                listed = settings(existing, file.toString(), false).packTools().players();
            } catch (JsonParseException e) {
                // A file that doesn't read is written over, as the owner asked for these settings.
            }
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
        String listed = players.isEmpty() ? "" : "\n    // No longer offered. These players keep Pack tools, but give them a permission"
                + "\n    // level below or the permission from a permissions mod instead."
                + "\n    \"players\": " + GSON.toJson(players) + ",";
        return TEMPLATE.formatted(GSON.toJson(hidden), settings.locatePermission(), settings.teleportPermission(), settings.showLootLocations(),
                listed, settings.packTools().permissionLevel(), settings.containerChanges());
    }

    /** Reads the settings without reporting their mistakes in the game's log. */
    public static Settings parse(String text, String source) {
        return parse(text, source, false);
    }

    /**
     * Reads the settings, tolerating comments and trailing commas, as JSON5 does. A mistake in one
     * setting is logged and that setting keeps its default, so a typo doesn't throw away the rest of
     * the file. With {@code report} each mistake is a warning in the game's log, once, for the
     * server's own file; otherwise they only go to the debug log.
     */
    public static Settings parse(String text, String source, boolean report) {
        JsonObject json;
        try {
            json = object(text);
        } catch (JsonParseException e) {
            problem(report, source, "{} isn't valid, using the default settings: {}", source, e.getMessage());
            return DEFAULTS;
        }
        return settings(json, source, report);
    }

    /** The file's text as JSON, or a JsonParseException if it isn't an object. */
    private static JsonObject object(String text) {
        JsonElement parsed = JsonParser.parseString(TrailingCommas.strip(text));
        if (!parsed.isJsonObject()) {
            throw new JsonParseException("expected an object with settings in it");
        }
        return parsed.getAsJsonObject();
    }

    /** Each setting in the file, or its default where it's missing or wrong. */
    private static Settings settings(JsonObject json, String source, boolean report) {
        Set<ResourceLocation> structures = new LinkedHashSet<>();
        Set<String> mods = new LinkedHashSet<>();
        JsonElement hidden = json.get("hidden");
        if (hidden != null && hidden.isJsonArray()) {
            for (JsonElement element : hidden.getAsJsonArray()) {
                String entry = element.isJsonPrimitive() && element.getAsJsonPrimitive().isString() ? element.getAsString().trim() : "";
                String mod = entry.endsWith(":*") ? entry.substring(0, entry.length() - 2) : null;
                ResourceLocation id = entry.isEmpty() || mod != null ? null : ResourceLocation.tryParse(entry);
                if (mod != null && !mod.isEmpty() && ResourceLocation.tryParse(mod + ":any") != null) {
                    mods.add(mod);
                } else if (id != null) {
                    structures.add(id);
                } else {
                    problem(report, source, "{}: {} in hidden isn't a structure id or modid:*", source, element);
                }
            }
        } else if (hidden != null) {
            problem(report, source, "{}: hidden should be a list, like [\"minecraft:ancient_city\"]", source);
        }

        PackTools packTools = packTools(json.get("pack_tools"), source, report);
        if (report && !packTools.players().isEmpty()) {
            JesLog.warnOnce(listedKey(source), "{}: pack_tools.players is no longer offered. The players listed there keep Pack tools, but give them "
                    + "pack_tools.permission_level or the {} permission from a permissions mod instead", source, PackToolsAccess.NODE);
        }
        return new Settings(Set.copyOf(structures), Set.copyOf(mods),
                level(json, "locate_permission", DEFAULTS.locatePermission(), source, report),
                level(json, "teleport_permission", DEFAULTS.teleportPermission(), source, report),
                flag(json, "show_loot_locations", DEFAULTS.showLootLocations(), source, report),
                packTools,
                flag(json, "container_changes", DEFAULTS.containerChanges(), source, report));
    }

    /** The log key of the warning that a file still lists players by name, for the game tests. */
    public static String listedKey(String source) {
        return "pack-tools-players|" + source;
    }

    /**
     * Logs a config problem once, since the server reads its file at start and on every /reload.
     * Elsewhere, like the settings screen checking its values, it goes to the debug log.
     */
    private static void problem(boolean report, String source, String format, Object... args) {
        if (report) {
            JesLog.warnOnce(source + "|" + MessageFormatter.arrayFormat(format, args).getMessage(), format, args);
        } else {
            JesLog.debug(format, args);
        }
    }

    private static boolean flag(JsonObject json, String key, boolean fallback, String source, boolean report) {
        JsonElement value = json.get(key);
        if (value == null) {
            return fallback;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
            return value.getAsBoolean();
        }
        problem(report, source, "{}: {} should be true or false, not {}", source, key, value);
        return fallback;
    }

    /** The pack_tools section: names that look like player names, and a level from -1 to 4. */
    private static PackTools packTools(JsonElement value, String source, boolean report) {
        if (value == null) {
            return DEFAULTS.packTools();
        }
        if (!value.isJsonObject()) {
            problem(report, source, "{}: pack_tools should be a section, like {\"players\": [], \"permission_level\": -1}", source);
            return DEFAULTS.packTools();
        }
        JsonObject section = value.getAsJsonObject();
        List<String> players = new ArrayList<>();
        JsonElement names = section.get("players");
        if (names != null && names.isJsonArray()) {
            for (JsonElement name : names.getAsJsonArray()) {
                String text = name.isJsonPrimitive() && name.getAsJsonPrimitive().isString() ? name.getAsString().trim() : "";
                if (isPlayerName(text)) {
                    if (players.stream().noneMatch(text::equalsIgnoreCase)) {
                        players.add(text);
                    }
                } else {
                    problem(report, source, "{}: {} in pack_tools.players isn't a player's name", source, name);
                }
            }
        } else if (names != null) {
            problem(report, source, "{}: pack_tools.players should be a list of names, like [\"Steve\"]", source);
        }
        int level = DEFAULTS.packTools().permissionLevel();
        JsonElement levelValue = section.get("permission_level");
        if (levelValue != null) {
            if (levelValue.isJsonPrimitive() && levelValue.getAsJsonPrimitive().isNumber() && levelValue.getAsInt() >= -1 && levelValue.getAsInt() <= 4) {
                level = levelValue.getAsInt();
            } else {
                problem(report, source, "{}: pack_tools.permission_level should be -1 for none, or 0 to 4, not {}", source, levelValue);
            }
        }
        return new PackTools(List.copyOf(players), level);
    }

    /** Only what server.json5 allows: levels from 0 to 4, or -1 to 4 for Pack tools, and real player names. */
    public static Settings checked(Settings s) {
        Set<String> names = new LinkedHashSet<>();
        for (String name : s.packTools().players()) {
            String trimmed = name.trim();
            if (isPlayerName(trimmed) && names.stream().noneMatch(trimmed::equalsIgnoreCase)) {
                names.add(trimmed);
            }
        }
        Set<String> mods = new TreeSet<>();
        for (String mod : s.hiddenMods()) {
            if (ResourceLocation.tryParse(mod + ":any") != null) {
                mods.add(mod);
            }
        }
        return new Settings(Set.copyOf(s.hiddenStructures()), Set.copyOf(mods), clamp(s.locatePermission(), 0), clamp(s.teleportPermission(), 0),
                s.showLootLocations(), new PackTools(List.copyOf(names), clamp(s.packTools().permissionLevel(), -1)), s.containerChanges());
    }

    private static int clamp(int level, int lowest) {
        return Math.max(lowest, Math.min(4, level));
    }

    /** Letters, digits and underscores, 1 to 16 of them, as Minecraft allows. */
    public static boolean isPlayerName(String name) {
        return name.matches("[A-Za-z0-9_]{1,16}");
    }

    private static int level(JsonObject json, String key, int fallback, String source, boolean report) {
        JsonElement value = json.get(key);
        if (value == null) {
            return fallback;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            int level = value.getAsInt();
            if (level >= 0 && level <= 4) {
                return level;
            }
        }
        problem(report, source, "{}: {} should be a permission level from 0 to 4, not {}", source, key, value);
        return fallback;
    }
}
