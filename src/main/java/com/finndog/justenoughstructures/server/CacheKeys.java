package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Folders;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.WorldgenJson;
import com.finndog.justenoughstructures.loot.RemovedItems;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * What the loot index and everything kept beside it on disk are saved under. Each key is a hash of what
 * the saved thing depends on, so it's only read back while that is the same. A key that comes out
 * differently for the same game has every player's structures scanned, or tables rolled, again.
 *
 * <ul>
 * <li>{@link #scan}: the scan of the structures.</li>
 * <li>{@link #rolls}: the rolls kept with a scan.</li>
 * <li>{@link #odds}: the loot chances.</li>
 * <li>{@link #fingerprint}: the first views and the structure list's pictures.</li>
 * </ul>
 */
public final class CacheKeys {
    /** Bump when the saved scan's format or what goes in it changes, so old files aren't read as new. 10: what rolls give at most 0.1% of the time kept with them, not only what they never give. 11: that of tables whose rolls were cut short too. */
    private static final String SCAN_FORMAT = "11";
    /**
     * Bump when the odds kept, or how they're rolled, change. 3: items by name, not by number. 4: Loot
     * Integrations rolls its sources afresh in each roll, not from what it kept from the last few. 5: at least 1,000
     * rolls of a table slow to roll.
     */
    private static final String ODDS_FORMAT = "5";
    // Loot modifiers are Forge's and NeoForge's, listed in forge/ or neoforge/ except on NeoForge from 26.1.
    private static final String LOOT_MODIFIERS = "loot_modifiers";
    /** Loot Integrations' files. */
    private static final String LOOT_INTEGRATIONS = "loot";
    /** What the game reads only as a world opens, not on a /reload. */
    private static final List<String> WORLDGEN = List.of("worldgen/structure", "worldgen/template_pool", "worldgen/processor_list");
    private static final List<String> SOURCES = Stream.of(List.of(Folders.STRUCTURES), WORLDGEN, List.of(LOOT_MODIFIERS)).flatMap(List::stream).toList();

    /** Added to the odds' key, as a changed loot modifier changes it. Test hook. */
    private static volatile String oddsSalt = "";
    /** The {@link #WORLDGEN} files the running server opened with, or null before they're first read. */
    private static volatile Opened opened;
    // For the debug log: what each source file hashed to last time, to say which ones changed.
    private static volatile Map<String, String> lastFiles = Map.of();

    private CacheKeys() {
    }

    /**
     * The key of a pack's scan: the same as long as the game, JES and the set of mods are. A mod added
     * or taken out can change any structure, through code that reaches into others', so then every
     * structure is generated again. A mod's new version only changes the structures it owns.
     */
    public static String scan() {
        StringBuilder text = new StringBuilder(SCAN_FORMAT).append('|').append(game()).append('|')
                .append(JustEnoughStructures.modVersions().getOrDefault(JustEnoughStructures.MOD_ID, "")).append('|');
        new TreeSet<>(JustEnoughStructures.modVersions().keySet()).forEach(mod -> text.append(mod).append('|'));
        return Hashing.sha256().hashString(text, StandardCharsets.UTF_8).toString();
    }

    /**
     * What the rolls kept with a scan depend on besides each table: the loot modifier files and every
     * mod's version, as mod code can change what a table gives as it's rolled. Null if the files can't
     * be read, and then nothing is saved. Unlike {@link #odds}, it doesn't have Loot Integrations' files
     * or Item Obliterator's config.
     */
    public static String rolls(MinecraftServer server) {
        try {
            Hasher hasher = Hashing.sha256().newHasher();
            putMods(hasher);
            hashFiles(hasher, server.getResourceManager(), List.of(LOOT_MODIFIERS), null);
            return hasher.hash().toString();
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't read the loot modifier files, so the loot index won't be saved", e);
            return null;
        }
    }

    /**
     * What every table's odds depend on besides the table itself: the game and every mod's version, the
     * files of loot modifiers and of Loot Integrations, and Item Obliterator's config. Null if the
     * files can't be read.
     */
    public static String odds(MinecraftServer server) {
        try {
            Hasher hasher = gameAndMods(ODDS_FORMAT);
            hashFiles(hasher, server.getResourceManager(), List.of(LOOT_MODIFIERS, LOOT_INTEGRATIONS), null);
            hasher.putString(RemovedItems.fingerprint(), StandardCharsets.UTF_8);
            hasher.putString(oddsSalt, StandardCharsets.UTF_8);
            return hasher.hash().toString();
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't fingerprint what loot rolls depend on, so no odds are kept", e);
            return null;
        }
    }

    /** Makes the odds' key another, as a changed loot modifier does, from the next start or /reload; "" for none. Test hook. */
    public static void saltOdds(String salt) {
        oddsSalt = salt;
    }

    private record Opened(MinecraftServer server, String hash) {
    }

    /** Forgets what the server opened with, when it stops. */
    static void stopped() {
        opened = null;
    }

    /**
     * A hash of the game and mod versions, every structure, pool, processor, template and loot
     * modifier file, in every mod and datapack, and Pack tools' changes to templates: what the
     * structure list's pictures and its saved first views are
     * kept under, as a structure's picture can change with any of them. While the files read only as a
     * world opens are others than the server opened with, those are in it too: what's drawn then is still
     * the old structures, which isn't what the same files give once the world is opened again. Null if the
     * files couldn't be read. The loot index's scan is kept under {@link #scan} instead, structure by structure.
     */
    public static String fingerprint(MinecraftServer server) {
        return sources(server).fingerprint();
    }

    /**
     * The fingerprint ({@link #fingerprint}), and the hash of each source file by its place, which the
     * check of a saved scan uses for templates rather than reading them all again. A null fingerprint
     * and no files if they couldn't be read.
     */
    record Sources(String fingerprint, Map<String, String> files) {
    }

    static Sources sources(MinecraftServer server) {
        try {
            Hasher hasher = gameAndMods(SCAN_FORMAT);
            Map<String, String> files = new HashMap<>();
            hashFiles(hasher, server.getResourceManager(), SOURCES, files);
            // Pack tools' changes, as read when the templates are, at the start and on each /reload.
            LootOverrides.hashPatches(hasher);
            String worldgen = worldgen(files);
            Opened first = opened;
            if (first == null || first.server() != server) {
                opened = new Opened(server, worldgen);
            } else if (!first.hash().equals(worldgen)) {
                hasher.putString("opened with " + first.hash(), StandardCharsets.UTF_8);
            }
            if (JesLog.enabled()) {
                logChanges(files);
            }
            return new Sources(hasher.hash().toString(), files);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't fingerprint the loot index's sources, so it won't be saved", e);
            return new Sources(null, Map.of());
        }
    }

    private static String worldgen(Map<String, String> files) {
        Hasher hasher = Hashing.sha256().newHasher();
        new TreeMap<>(files).forEach((file, hash) -> {
            String path = file.substring(file.indexOf(':') + 1);
            if (WORLDGEN.stream().anyMatch(folder -> path.startsWith(folder + "/"))) {
                hasher.putString(file + "|" + hash + "|", StandardCharsets.UTF_8);
            }
        });
        return hasher.hash().toString();
    }

    /** A hasher with the format, the game's version and every mod's version in it. */
    private static Hasher gameAndMods(String format) {
        Hasher hasher = Hashing.sha256().newHasher();
        hasher.putString(format + "|" + game() + "|", StandardCharsets.UTF_8);
        putMods(hasher);
        return hasher;
    }

    private static void putMods(Hasher hasher) {
        new TreeMap<>(JustEnoughStructures.modVersions()).forEach((id, version) -> hasher.putString(id + "@" + version + "|", StandardCharsets.UTF_8));
    }

    private static String game() {
        //? if >=1.21.11 {
        /*return SharedConstants.getCurrentVersion().name();
        *///?} else {
        return SharedConstants.getCurrentVersion().getName();
        //?}
    }

    /**
     * Hashes the name and bytes of every file in these folders of the server's data, from every mod
     * and datapack, in the same order each time. Each file's hash also goes in {@code files}, unless
     * that is null.
     */
    static void hashFiles(Hasher hasher, ResourceManager resources, List<String> sources, Map<String, String> files) throws IOException {
        for (String source : sources) {
            for (Map.Entry<ResourceLocation, Resource> file : new TreeMap<>(resources.listResources(source, path -> true)).entrySet()) {
                hasher.putString(file.getKey().toString(), StandardCharsets.UTF_8);
                try (InputStream in = file.getValue().open()) {
                    byte[] bytes = in.readAllBytes();
                    hasher.putBytes(bytes);
                    if (files != null) {
                        files.put(file.getKey().toString(), WorldgenJson.hash(bytes));
                    }
                }
            }
        }
    }

    /**
     * For the debug log: which source files changed since the last fingerprint. A pack whose files
     * come out different on every reload has its whole index built again each time.
     */
    private static void logChanges(Map<String, String> files) {
        Map<String, String> before = lastFiles;
        lastFiles = files;
        if (before.isEmpty()) {
            return;
        }
        List<String> changed = files.entrySet().stream().filter(e -> !e.getValue().equals(before.get(e.getKey())))
                .map(Map.Entry::getKey).sorted().toList();
        List<String> gone = before.keySet().stream().filter(file -> !files.containsKey(file)).sorted().toList();
        if (!changed.isEmpty() || !gone.isEmpty()) {
            JesLog.debug("Since the last check of the loot index, {} of its source files changed or are new {} and {} are gone {}",
                    changed.size(), changed.subList(0, Math.min(10, changed.size())), gone.size(), gone.subList(0, Math.min(10, gone.size())));
        }
    }
}
