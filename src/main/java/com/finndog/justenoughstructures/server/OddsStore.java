package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootTables;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * Loot tables' odds kept on disk, so a start or a /reload doesn't roll them again: the odds players ask
 * for come back at once, and the loot index's rolls use them instead of rolling.
 *
 * <p>Each table's odds are kept under its hash ({@link LootTables#tableHash}), with the tables it nests
 * and the item tags it gives, so a table that changed, or whose nested tables or tags did, is rolled again. They're in a file named after everything else a roll depends on ({@link CacheKeys#odds}): the game and every
 * mod's version, the files of loot modifiers and of Loot Integrations, which change what a table
 * gives as it's rolled, and Item Obliterator's config, which takes items out ({@link com.finndog.justenoughstructures.loot.RemovedItems}).
 * Other mods' configs can change rolls too and aren't in it. Structure and pool files aren't in it
 * either, so changing a datapack's structures keeps every table's odds. Items are kept by name, as
 * each world of the game can number them its own way.
 */
public final class OddsStore {
    // Server thread only.
    private static Map<ResourceLocation, OddsFiles.Kept> kept = new HashMap<>();
    /** Each table's hash as loaded now, worked out once per load. */
    private static final Map<ResourceLocation, String> hashes = new HashMap<>();
    private static String key;
    private static boolean changed;
    /**
     * Whether what's kept is for the game as it's loaded now. From a start or /reload until
     * {@link #refresh} has read the odds for it, the tables and the file they belong in may have
     * changed, so nothing is answered or kept.
     */
    private static boolean ready;

    private OddsStore() {
    }

    /** When a start or /reload begins, on the server thread: nothing is answered or kept until {@link #refresh} has caught up. */
    static void reloaded() {
        ready = false;
        hashes.clear();
    }

    /**
     * After a start or /reload, on a thread of its own: reads the odds kept for the game as it is now,
     * and hands them to the server thread, unless {@code current} says another /reload has come since,
     * whose own refresh follows. With {@code wipe}, for /jes reload, those kept for the game as it is now
     * are deleted instead, so they're rolled again: here, once it's known which they are.
     */
    static void refresh(MinecraftServer server, BooleanSupplier current, boolean wipe) {
        String now = CacheKeys.odds(server);
        if (wipe && now != null) {
            Path file = OddsFiles.path(now);
            try {
                Files.deleteIfExists(file);
            } catch (IOException | RuntimeException e) {
                JustEnoughStructures.LOGGER.warn("Couldn't delete the kept loot chances in {}, so the next start reads them again: {}", file, e.toString());
            }
        }
        Map<ResourceLocation, OddsFiles.Kept> read = now == null || wipe ? new HashMap<>() : OddsFiles.read(server.registryAccess(), OddsFiles.path(now));
        server.execute(() -> {
            if (!current.getAsBoolean()) {
                return;
            }
            // Tables may have changed with a /reload, so their hashes are worked out again.
            hashes.clear();
            ready = true;
            if (now != null && now.equals(key) && !wipe) {
                // The same game: what's kept here is what was read, and what was kept since.
                return;
            }
            if (changed && key != null && !key.equals(now)) {
                OddsFiles.write(server.registryAccess(), OddsFiles.path(key), kept);
            }
            key = now;
            kept = read;
            changed = false;
            JesLog.debug("Kept loot odds: {} tables", read.size());
        });
    }

    /** Whether kept odds are answered and kept now: not from a start or /reload until they've been read for it. Test hook. */
    public static boolean isReady() {
        return ready;
    }

    /** The odds kept for a loaded table as it is now, if they're good enough to answer a player with. Server thread only. */
    public static LootOdds forPlayers(MinecraftServer server, ResourceLocation table) {
        OddsFiles.Kept k = current(server, table);
        return k != null && k.forPlayers() ? k.odds() : null;
    }

    /** The odds kept for a loaded table as it is now, of any kind. Server thread only. */
    static LootOdds any(MinecraftServer server, ResourceLocation table) {
        OddsFiles.Kept k = current(server, table);
        return k == null ? null : k.odds();
    }

    /**
     * Keeps a loaded table's odds. Odds good enough for players aren't replaced by the loot index's
     * fewer rolls. Server thread only.
     */
    static void keep(MinecraftServer server, LootOdds odds, boolean forPlayers) {
        if (key == null || !ready) {
            return;
        }
        ResourceLocation table = odds.tableId();
        OddsFiles.Kept before = current(server, table);
        if (before != null && before.forPlayers() && !forPlayers) {
            return;
        }
        kept.put(table, new OddsFiles.Kept(hash(server, table), odds, forPlayers));
        changed = true;
    }

    /**
     * Forgets the odds kept in memory, for /jes reload, so none of them is saved again. Those on disk
     * are deleted by the refresh that follows, once it's known which setup they're for. Server thread only.
     */
    static void forgetAll() {
        kept = new HashMap<>();
        changed = false;
        hashes.clear();
    }

    /** Saves what's kept, if anything changed. Server thread only. */
    public static void save(MinecraftServer server) {
        if (changed && key != null) {
            OddsFiles.write(server.registryAccess(), OddsFiles.path(key), kept);
            changed = false;
        }
    }

    /** When the server stops: saves, then forgets. */
    static void stop(MinecraftServer server) {
        if (server != null) {
            save(server);
        }
        kept = new HashMap<>();
        hashes.clear();
        key = null;
        changed = false;
        ready = false;
    }

    private static OddsFiles.Kept current(MinecraftServer server, ResourceLocation table) {
        if (!ready) {
            return null;
        }
        OddsFiles.Kept k = kept.get(table);
        return k != null && k.hash().equals(hash(server, table)) && !k.hash().isEmpty() ? k : null;
    }

    private static String hash(MinecraftServer server, ResourceLocation table) {
        return hashes.computeIfAbsent(table, t -> LootTables.tableHash(server, t));
    }

    /** For tests: the file the odds are kept in now, or null. */
    public static Path fileNow() {
        return key == null ? null : OddsFiles.path(key);
    }

    /** For tests: a table's odds as read back from the file they're kept in now, as a start reads them, or null. */
    public static LootOdds readBack(MinecraftServer server, ResourceLocation table) {
        Path file = fileNow();
        OddsFiles.Kept k = file == null ? null : OddsFiles.read(server.registryAccess(), file).get(table);
        return k == null ? null : k.odds();
    }
}
