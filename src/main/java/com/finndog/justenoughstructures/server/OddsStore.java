package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.CacheFiles;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.RemovedItems;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.Codecs;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * Loot tables' odds kept on disk, so a start or a /reload doesn't roll them again: the odds players ask
 * for come back at once, and the loot index's rolls use them instead of rolling.
 *
 * <p>Each table's odds are kept under its hash ({@link LootIndex#tableHash}), with the tables it nests
 * and the item tags it gives, so a table that changed, or whose nested tables or tags did, is rolled again. They're in a file named after everything else a roll depends on: the game and every
 * mod's version, the files of loot modifiers and of Loot Integrations, which change what a table
 * gives as it's rolled, and Item Obliterator's config, which takes items out ({@link RemovedItems}).
 * Other mods' configs can change rolls too and aren't in it. Structure and pool files aren't in it
 * either, so changing a datapack's structures keeps every table's odds. Items are kept by name, as
 * each world of the game can number them its own way.
 */
public final class OddsStore {
    /** Bump when what's kept, or how it's rolled, changes. 3: items by name, not by number. */
    private static final String FORMAT = "3";
    private static final int KEPT_FILES = 4;
    private static final List<String> SOURCES = List.of("loot_modifiers", "loot");
    private static final String SUFFIX = ".odds";

    /**
     * A table's kept odds. {@code forPlayers} is whether they're good enough to answer a player with:
     * worked out, or rolled as many times as the odds roll. The loot index's own rolls are fewer, and are
     * kept only for its next build.
     */
    private record Kept(String hash, LootOdds odds, boolean forPlayers) {
    }

    // Server thread only.
    private static Map<ResourceLocation, Kept> kept = new HashMap<>();
    /** Each table's hash as loaded now, worked out once per load. */
    private static final Map<ResourceLocation, String> hashes = new HashMap<>();
    private static String key;
    private static boolean changed;
    /** Added to the key, as a changed loot modifier changes it. Test hook. */
    private static volatile String keySalt = "";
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
        String now = keyOf(server);
        if (wipe && now != null) {
            Path file = file(now);
            try {
                Files.deleteIfExists(file);
            } catch (IOException | RuntimeException e) {
                JustEnoughStructures.LOGGER.warn("Couldn't delete the kept loot chances in {}, so the next start reads them again: {}", file, e.toString());
            }
        }
        Map<ResourceLocation, Kept> read = now == null || wipe ? new HashMap<>() : read(server.registryAccess(), file(now));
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
                write(server.registryAccess(), key, kept);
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
        Kept k = current(server, table);
        return k != null && k.forPlayers() ? k.odds() : null;
    }

    /** The odds kept for a loaded table as it is now, of any kind. Server thread only. */
    static LootOdds any(MinecraftServer server, ResourceLocation table) {
        Kept k = current(server, table);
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
        Kept before = current(server, table);
        if (before != null && before.forPlayers() && !forPlayers) {
            return;
        }
        kept.put(table, new Kept(hash(server, table), odds, forPlayers));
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
            write(server.registryAccess(), key, kept);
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

    private static Kept current(MinecraftServer server, ResourceLocation table) {
        if (!ready) {
            return null;
        }
        Kept k = kept.get(table);
        return k != null && k.hash().equals(hash(server, table)) && !k.hash().isEmpty() ? k : null;
    }

    private static String hash(MinecraftServer server, ResourceLocation table) {
        return hashes.computeIfAbsent(table, t -> LootIndex.tableHash(server, t));
    }

    /** Makes the key another, as a changed loot modifier does, from the next start or /reload; "" for none. Test hook. */
    public static void saltKey(String salt) {
        keySalt = salt;
    }

    /** A hash of what every table's rolls depend on besides the table itself, or null if the files can't be read. */
    public static String keyOf(MinecraftServer server) {
        try {
            Hasher hasher = Hashing.sha256().newHasher();
            //? if >=26.1 {
            /*String game = SharedConstants.getCurrentVersion().name();
            *///?} else {
            String game = SharedConstants.getCurrentVersion().getName();
            //?}
            hasher.putString(FORMAT + "|" + game + "|", StandardCharsets.UTF_8);
            new TreeMap<>(JustEnoughStructures.modVersions()).forEach((id, version) -> hasher.putString(id + "@" + version + "|", StandardCharsets.UTF_8));
            LootIndexStore.hashFiles(hasher, server.getResourceManager(), SOURCES, null);
            hasher.putString(RemovedItems.fingerprint(), StandardCharsets.UTF_8);
            hasher.putString(keySalt, StandardCharsets.UTF_8);
            return hasher.hash().toString();
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't fingerprint what loot rolls depend on, so no odds are kept", e);
            return null;
        }
    }

    private static Path file(String key) {
        return JustEnoughStructures.cacheDir().resolve("loot-index").resolve("odds-" + key + SUFFIX);
    }

    private static Map<ResourceLocation, Kept> read(RegistryAccess registries, Path file) {
        Map<ResourceLocation, Kept> out = new HashMap<>();
        if (!Files.exists(file)) {
            return out;
        }
        try {
            FriendlyByteBuf buf = Blobs.fromBytes(registries, Blobs.inflate(Files.readAllBytes(file)));
            int count = buf.readVarInt();
            for (int i = 0; i < count; i++) {
                ResourceLocation table = buf.readResourceLocation();
                String hash = buf.readUtf();
                boolean forPlayers = buf.readBoolean();
                byte[] odds = buf.readByteArray();
                try {
                    out.put(table, new Kept(hash, Codecs.readSavedOdds(Blobs.fromBytes(registries, odds)), forPlayers));
                } catch (RuntimeException e) {
                    // An item from a mod that's gone, say: that table is rolled again.
                    JesLog.debug("Couldn't read the kept odds of {}", table, e);
                }
            }
            CacheFiles.markUsed(file);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't read the kept loot odds {}, so they're rolled again", file, e);
        }
        return out;
    }

    private static void write(RegistryAccess registries, String key, Map<ResourceLocation, Kept> what) {
        Path file = file(key);
        // Each table's odds on their own, as odds are read to the end of what they're in, and so one
        // that can't be saved, as an item with data the game can't save, is left out on its own.
        Map<ResourceLocation, byte[]> saved = new TreeMap<>();
        what.forEach((table, k) -> {
            try {
                saved.put(table, Blobs.toBytes(registries, b -> Codecs.writeSavedOdds(b, k.odds())));
            } catch (RuntimeException e) {
                JesLog.debug("Couldn't save the kept odds of {}, so they're rolled again", table, e);
            }
        });
        try {
            byte[] bytes = Blobs.deflate(Blobs.toBytes(registries, buf -> {
                buf.writeVarInt(saved.size());
                saved.forEach((table, odds) -> {
                    Kept k = what.get(table);
                    buf.writeResourceLocation(table);
                    buf.writeUtf(k.hash());
                    buf.writeBoolean(k.forPlayers());
                    buf.writeByteArray(odds);
                });
            }));
            Files.createDirectories(file.getParent());
            SafeFiles.write(file, bytes);
            CacheFiles.keepNewest(file.getParent(), p -> p.toString().endsWith(SUFFIX), KEPT_FILES, file);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't save the kept loot odds to {}", file, e);
        }
    }

    /** For tests: the file the odds are kept in now, or null. */
    public static Path fileNow() {
        return key == null ? null : file(key);
    }

    /** For tests: a table's odds as read back from the file they're kept in now, as a start reads them, or null. */
    public static LootOdds readBack(MinecraftServer server, ResourceLocation table) {
        Path file = fileNow();
        Kept k = file == null ? null : read(server.registryAccess(), file).get(table);
        return k == null ? null : k.odds();
    }
}
