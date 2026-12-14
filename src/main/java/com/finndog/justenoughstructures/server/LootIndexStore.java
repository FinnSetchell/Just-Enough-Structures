package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.CacheFiles;
import com.finndog.justenoughstructures.Folders;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.Threads;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootIntegrations;
import com.finndog.justenoughstructures.loot.ScanParts;
import com.finndog.justenoughstructures.loot.LootMath;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.network.LootCodecs;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.google.common.hash.HashCode;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The loot index, saved to disk so it's only rebuilt when its sources change.
 *
 * <p>The slow part, which loot tables each structure uses and what it places itself, is saved as a {@link StructureScan}
 * under a key of the game, JES and the set of mods ({@link ScanParts#packKey}): a mod added or taken
 * out rebuilds the whole scan. Within it each structure's entry keeps what it was made from, part by
 * part ({@link ScanParts}): the structure, the pools, processor lists and templates it reaches, and
 * the versions of the mods that own it. A start generates again only the structures where one of
 * those has changed, so a pack update that changes a few mods only rescans their structures. Loot
 * tables aren't in it: what each table can give is read again after every start and /reload, which
 * is quick. Pack tools changes to containers, and spawners switched to or from trial spawners,
 * regenerate only the structures that place those templates, as do structures that failed for a
 * temporary reason. A failed update rebuilds the whole scan, and so does deleting the loot-index
 * folder in the cache before a /reload.
 *
 * <p>Loot modifiers on Forge and NeoForge, and Fabric's event that changes what a table drops, only
 * show what they add when a table is rolled. So before the finished index goes out, each table is
 * rolled a few hundred times on the server thread, in the time its ticks leave over, and what that
 * adds is saved with the scan under a hash of the table. Only a table that changed, or one no
 * structure used before, is rolled again, or every table once the loot modifier files or any mod's
 * version have changed, as mod code can change what a table gives as it's rolled.
 *
 * <p>It all runs on a separate thread and never holds up the server starting or players joining.
 * It builds as soon as the server has started, in singleplayer too, so it's as far on as it can be
 * when recipe viewers load as the world is joined. While a rebuild runs, the old index stays in use.
 *
 * <p>With no old index, a build sends an early one first: every structure's template pools plus
 * the structures without pools, which is most of the loot. Players see progress for the rest and
 * get the finished index when it's done.
 */
public final class LootIndexStore {
    /** Bump when the saved format or what goes in it changes, so old files aren't read as new. */
    private static final String FORMAT = "8";
    private static final int KEPT_FILES = 4;
    /** What a build cut short kept, beside the finished scans' ".bin" files. */
    private static final String KEPT_SUFFIX = ".partial";
    // Loot modifiers are Forge's and NeoForge's, listed in forge/ or neoforge/ except on NeoForge from 26.1.
    private static final List<String> SOURCES = List.of(Folders.STRUCTURES, "worldgen/structure", "worldgen/template_pool",
            "worldgen/processor_list", "loot_modifiers");
    /**
     * How many times each loot table is rolled for the index. The odds players see are rolled more
     * times from the same seed in the same level, so whatever these rolls find has a chance there too,
     * unless the table reads something that changed in between, like the weather.
     */
    private static final int ROLLS = 500;
    /** The most of the server's time one table's rolls take. A table some mod makes slow to roll gets fewer. */
    private static final long TABLE_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    /**
     * How many times each table is rolled first. A table whose first rolls fit what it gives worked out
     * ({@link LootMath#check}) has nothing changing it as it's rolled, so it's rolled no further: what it
     * can give is read from it, and its chances are worked out. The rest are rolled {@link #ROLLS} times.
     */
    private static final int FIRST_ROLLS = 32;

    // The index captures every structure, so it runs on a separate thread and never holds up previews.
    private static final ExecutorService WORKER = Threads.single("Just Enough Structures loot index", Thread.MIN_PRIORITY);
    // Kept odds are read on a thread of their own, so a build going on can't hold them up (OddsStore.refresh).
    private static final ExecutorService ODDS = Threads.single("Just Enough Structures kept odds", Thread.MIN_PRIORITY);
    private static final AtomicInteger GENERATION = new AtomicInteger();
    // Players who've asked for the index. They're sent the new one whenever it changes.
    private static final Set<UUID> WAITING = ConcurrentHashMap.newKeySet();
    /** Told once the next finished index is sent, or that it failed (/jes reload). Server thread only. */
    private static final List<Consumer<Boolean>> WHEN_BUILT = new ArrayList<>();

    // Changed on the server thread only.
    private static StructureScan scan;
    private static LootIndex index;
    private static byte[] payload;
    private static String fingerprint;
    // What the scan is saved under (ScanParts.packKey), and what its rolls depend on (rollsKeyOf).
    private static String packKey;
    private static String rollsKey;
    private static boolean checking;
    private static boolean building;
    // Building failed, and won't be tried again until the next /reload.
    private static boolean broken;
    // /jes reload's: what's saved for the setup the next refresh settles on is to be deleted, and the
    // index built from nothing, even if a /reload's refresh takes over from the command's own.
    private static boolean wipe;
    // The index players have is an early one, with more to come. Read on the index's thread too.
    private static volatile boolean partial;
    private static volatile long progressSaid;
    private static volatile int done;
    private static volatile int total;
    // The items chest loot can give, sent with progress so recipe viewers can show a waiting row on
    // them. Null until worked out for a build. Written on the index's thread.
    private static volatile Set<ResourceLocation> chestItems;
    // For the debug log: what each source file hashed to last time, to say which ones changed.
    private static volatile Map<String, HashCode> lastFiles = Map.of();
    // For tests: the tables the last check of a saved index found to roll again. Null until one is checked.
    private static volatile Set<ResourceLocation> lastToRoll;
    // For tests: the structures the last check of a saved index found made from something that has changed. Null until one is checked.
    private static volatile Set<ResourceLocation> lastStale;
    // For tests: called with the number of structures done, each time one finishes.
    private static volatile IntConsumer progressWatcher = d -> {
    };

    private LootIndexStore() {
    }

    /**
     * Returns the fingerprint of the server's structure sources, or null while it's still being
     * computed after a start or /reload. Server thread only.
     */
    public static String knownFingerprint() {
        return checking ? null : fingerprint;
    }

    /**
     * The loot tables the last check of a saved index found to roll again, or null if no saved index has
     * been checked since the server started. Test hook for the scripted scenarios.
     */
    public static Set<ResourceLocation> lastToRoll() {
        return lastToRoll;
    }

    /** Whether the last build or check failed, so no index comes until the next /reload. Test hook. Server thread only. */
    public static boolean broken() {
        return broken;
    }

    /**
     * The structures the last check of a saved index generated again because something they were made
     * from had changed, or they were new, or null if no saved index has been checked since the server
     * started. Test hook.
     */
    public static Set<ResourceLocation> lastStale() {
        return lastStale;
    }

    /** Whether the index is built and up to date, so nothing's generating structures for it. Server thread only. */
    public static boolean ready() {
        return !checking && !building && index != null;
    }

    /** Called when the server has started and after /reload: checks whether the saved index still matches. */
    public static void refresh(MinecraftServer server) {
        refresh(server, false);
    }

    /**
     * With {@code fromNothing}, what's saved for the game as it's set up now, the scan and the kept
     * chances, is deleted and not read: the index is built again. That holds for every refresh after
     * until one has deleted them, so a /reload straight after doesn't read them back.
     */
    private static void refresh(MinecraftServer server, boolean fromNothing) {
        int generation = GENERATION.incrementAndGet();
        wipe |= fromNothing;
        boolean wiping = wipe;
        checking = true;
        building = false;
        broken = false;
        String known = scan == null ? null : packKey;
        StructureScan knownScan = scan;
        Path dir = folder();
        // Read at once, not behind a build that's going on, so a player's odds aren't rolled again meanwhile.
        CompletableFuture<Void> odds = CompletableFuture.runAsync(() -> OddsStore.refresh(server, () -> generation == GENERATION.get(), wiping), ODDS);
        inBackground(server, generation, () -> {
            long started = System.nanoTime();
            Sources sources = sourcesOf(server);
            String current = sources.fingerprint();
            String pack = packKeyOf();
            String rolls = rollsKeyOf(server);
            if (generation != GENERATION.get()) {
                return;
            }
            // The kept odds are handed to the server thread before anything here is, as the index's rolls use them.
            odds.exceptionally(e -> {
                JesLog.warnOnce("kept-odds-read", "Couldn't read the kept loot odds, so they're rolled again when asked for", e);
                return null;
            }).join();
            if (wiping) {
                // Here, on the index's thread, after anything it was saving, so nothing saves it again after.
                forgetSaved(dir, pack);
                server.execute(() -> {
                    if (generation == GENERATION.get()) {
                        wipe = false;
                    }
                });
            }
            StructureScan saved = wiping || rolls == null ? null : pack.equals(known) ? knownScan : read(dir, pack);
            // A build that was cut short, by quitting, a crash, a stop or a /reload, is gone on with from
            // what it kept: its structures still to generate are among those to try again.
            boolean goingOn = false;
            if (saved == null && rolls != null && !wiping) {
                saved = readKept(dir, pack);
                goingOn = saved != null;
            }
            // Rolls made with other loot modifiers or mod versions are made again. Structures made from
            // something that has changed since, or that are new, are generated again (ScanParts).
            StructureScan base = saved == null ? null : stillHere(server, saved).rolledUnder(rolls);
            if (base != null) {
                // Everyone is told the fingerprint before the update generates anything, which going on
                // with a build cut short can take minutes to do, so saved list pictures and first views
                // are used meanwhile, as they are while a build from nothing goes on.
                server.execute(() -> handOver(server, generation, current));
            }
            StructureScan updated = null;
            LootIndex updatedIndex = null;
            Map<ResourceLocation, String> unrolled = Map.of();
            if (base != null) {
                // Only structures placing patched templates, and those to retry, are generated
                // again; what each table can give is read from the current loot tables.
                try {
                    // Inside the try, so anything that fails while working out what's changed builds the index again instead.
                    Set<ResourceLocation> stale = stale(server, base, sources.files());
                    IntConsumer progress = d -> progressWatcher.accept(d);
                    if (goingOn || !stale.isEmpty()) {
                        // Players with no index get what was saved meanwhile, as an early one, and
                        // are told how far the rest has got, as while a build from nothing goes on.
                        progress = goOnFrom(server, generation, base, LootIndex.toGenerateAgain(base, stale), goingOn);
                    }
                    updated = LootIndex.update(server, base, stale, () -> generation != GENERATION.get() || !server.isRunning(), progress);
                    if (updated == null) {
                        return;
                    }
                    // Each table is written out once for its hash.
                    Map<ResourceLocation, String> hashes = LootIndex.hashes(server, updated);
                    updatedIndex = LootIndex.of(server, updated, hashes);
                    unrolled = LootIndex.unrolled(updated, hashes);
                    if (updated != saved || goingOn) {
                        write(dir, pack, updated);
                    }
                } catch (RuntimeException | LinkageError | StackOverflowError e) {
                    JesLog.debug("Couldn't bring the saved loot index up to date, so it's built again", e);
                    updated = null;
                    updatedIndex = null;
                }
            }
            long millis = (System.nanoTime() - started) / 1_000_000L;
            StructureScan ready = updated;
            LootIndex readyIndex = updatedIndex;
            Map<ResourceLocation, String> toRoll = unrolled;
            if (ready == null) {
                // A build can follow, so this is ready before anyone is told how it's going.
                chestItems = LootIndex.chestItems(server);
            }
            server.execute(() -> {
                if (generation != GENERATION.get()) {
                    return;
                }
                boolean handedOver = !checking;
                checking = false;
                fingerprint = current;
                packKey = rolls == null ? null : pack;
                rollsKey = rolls;
                if (!handedOver) {
                    JesServer.fingerprintKnown(server, current);
                }
                if (ready != null) {
                    JesLog.debug("The loot index is up to date in {} ms, with {} loot tables to roll", millis, toRoll.size());
                    lastToRoll = Set.copyOf(toRoll.keySet());
                    rollThenPublish(server, generation, ready, readyIndex, toRoll, packKey, dir);
                    return;
                }
                scan = null;
                // Built at once, in singleplayer too, so it's as far on as it can be when the world is
                // joined and recipe viewers load. Anyone who had the old one keeps it until it's done.
                build(server, generation);
            });
        });
    }

    /**
     * Forgets the saved scans and what any build cut short kept, and builds the index from nothing, for
     * /jes reload. Players keep the index they have until the new one is sent. Server thread only.
     */
    public static void rebuild(MinecraftServer server) {
        scan = null;
        refresh(server, true);
    }

    /** Deletes the scan saved under this fingerprint and what a build cut short kept, each on its own. */
    private static void forgetSaved(Path dir, String key) {
        for (Path file : List.of(dir.resolve(key + ".bin"), dir.resolve(key + KEPT_SUFFIX))) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException | RuntimeException e) {
                JustEnoughStructures.LOGGER.warn("Couldn't delete the saved loot index {}, so a start before the new one is saved reads it: {}",
                        file, e.toString());
            }
        }
    }

    /**
     * Tells {@code done} once the next finished index is sent, or that building it failed. Server thread
     * only. Forgotten when the server stops.
     */
    public static void whenBuilt(Consumer<Boolean> done) {
        WHEN_BUILT.add(done);
    }

    private static void built(boolean ok) {
        List<Consumer<Boolean>> waiting = new ArrayList<>(WHEN_BUILT);
        WHEN_BUILT.clear();
        waiting.forEach(done -> done.accept(ok));
    }

    /**
     * Makes the fingerprint known while the index's thread goes on with a saved scan: the update that
     * follows counts as building, so a player asking meanwhile doesn't start another build. Server thread only.
     */
    private static void handOver(MinecraftServer server, int generation, String current) {
        if (generation != GENERATION.get() || !checking) {
            return;
        }
        checking = false;
        building = true;
        fingerprint = current;
        JesServer.fingerprintKnown(server, current);
    }

    /**
     * Sets a watcher, called on the index's thread with the number of structures done each time one
     * finishes, after any progress message to players has been queued. Null clears it. For tests.
     */
    public static void watchProgress(IntConsumer watcher) {
        progressWatcher = watcher != null ? watcher : d -> {
        };
    }

    /**
     * Deletes the scan saved under {@code key} and what a build cut short kept, on the index's thread
     * once it has done what it was given before, as /jes reload does: deleted at once, a check or build
     * an earlier test left going could still save it again after. A refresh after this comes after it.
     * For tests.
     */
    public static void forgetSavedInTurn(Path dir, String key) {
        WORKER.execute(() -> forgetSaved(dir, key));
    }

    /**
     * Done once the index's thread has finished what it was given before this, such as saving a scan
     * with its rolls, which comes after the index is sent. For tests that delete what was saved.
     */
    public static CompletableFuture<Void> workSoFarDone() {
        return CompletableFuture.runAsync(() -> {
        }, WORKER);
    }

    /** When the server stops: drops everything and stops any work in progress. */
    public static void stop() {
        GENERATION.incrementAndGet();
        lastToRoll = null;
        lastStale = null;
        scan = null;
        index = null;
        payload = null;
        fingerprint = null;
        packKey = null;
        rollsKey = null;
        checking = false;
        building = false;
        broken = false;
        partial = false;
        wipe = false;
        // In singleplayer the next world's server starts in the same game, and a player asking it
        // before it has started a build of its own would be told how far this one got.
        done = 0;
        total = 0;
        chestItems = null;
        WAITING.clear();
        WHEN_BUILT.clear();
    }

    /** When a player leaves: they're no longer sent the index. */
    public static void left(UUID player) {
        WAITING.remove(player);
    }

    /** Sends the index if it's ready. Otherwise starts it if nothing else will, and says how far along it is, or that it failed. */
    public static void request(ServerPlayer player) {
        WAITING.add(player.getUUID());
        if (payload != null) {
            JesServer.sendIndex(player, payload);
            if (partial) {
                // It's an early index, so they're told there's more to come and how far that has got.
                tellProgress(player);
            }
            return;
        }
        if (!checking && !building && !broken) {
            build(Players.server(player), GENERATION.get());
        }
        tellProgress(player);
    }

    /**
     * Tells a player how far the build has got. It never reports all done, as every structure can be
     * generated a while before the finished index is ready: the finished index says that by arriving,
     * and "done" beside an early index would read as finished. Once the build fails it says so after
     * the last count, which older clients just keep showing. The items chest loot can give come next,
     * for recipe viewers to show a waiting row on, and last whether the first index is on its way: no
     * index has gone out yet and one is being made, which takes seconds, as it only reads the pools.
     * EMI's first load waits for that one. Server thread only.
     */
    private static void tellProgress(ServerPlayer player) {
        Set<ResourceLocation> items = chestItems;
        boolean firstComing = payload == null && !broken && (checking || building);
        JesServer.sendIndexProgress(player, Math.max(0, Math.min(done, total - 1)), total, broken, items == null ? Set.of() : items, firstComing);
    }

    private static void build(MinecraftServer server, int generation) {
        building = true;
        List<ResourceLocation> ids = new ArrayList<>(server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet());
        done = 0;
        total = ids.size();
        String key = packKey;
        String rolls = rollsKey;
        Path dir = folder();
        inBackground(server, generation, () -> {
            long started = System.nanoTime();
            if (chestItems == null) {
                chestItems = LootIndex.chestItems(server);
            }
            AtomicInteger failed = new AtomicInteger();
            // This also captures every structure's first view along the way, which is saved for players.
            // What it has done is kept as it goes, so a build cut short is gone on with at the next start.
            StructureScan made = LootIndex.scan(server, ids, d -> {
                        done = d;
                        sayProgress(server, generation);
                        progressWatcher.accept(d);
                    }, () -> generation != GENERATION.get() || !server.isRunning(), failed,
                    (id, firstView) -> SavedPreviews.offer(server, id, StructureCapture.defaultSeed(id), firstView),
                    early -> {
                        if (key != null) {
                            keep(dir, key, early);
                        }
                        publishEarly(server, generation, early, started);
                    },
                    sofar -> {
                        if (key != null) {
                            keep(dir, key, sofar);
                        }
                        // What's been generated so far goes out too, so the browser and Found in fill in as it comes.
                        publishEarly(server, generation, sofar, started);
                    });
            if (made == null) {
                JesLog.debug("Stopped building the loot index after {} of {} structures, as {}", done, ids.size(),
                        server.isRunning() ? "the server's data was reloaded" : "the server is stopping");
                return;
            }
            StructureScan scanned = rolls == null ? made : made.rolledUnder(rolls);
            LootIndex built = LootIndex.of(server, scanned);
            Map<ResourceLocation, String> unrolled = LootIndex.unrolled(server, scanned);
            JesLog.debug("Indexed the loot of {} structures in {} s ({} wouldn't generate, {} to try again)", ids.size(),
                    (System.nanoTime() - started) / 1_000_000_000L, failed.get(), scanned.retry().size());
            if (key != null) {
                // Saved before the rolls as well, so a server stopped during them only has those left to do.
                write(dir, key, scanned);
            }
            server.execute(() -> {
                if (generation == GENERATION.get()) {
                    rollThenPublish(server, generation, scanned, built, unrolled, key, dir);
                }
            });
        });
    }

    /**
     * Rolls the tables in {@code unrolled}, adds to the index what the rolls gave that reading the
     * tables doesn't show, then makes it the index and sends it. It's sent only then, as EMI loads
     * all over again for each index. The scan is saved again with the rolls, under {@code key} unless
     * that's null. Server thread only.
     */
    private static void rollThenPublish(MinecraftServer server, int generation, StructureScan scanned, LootIndex read,
                                        Map<ResourceLocation, String> unrolled, String key, Path dir) {
        if (unrolled.isEmpty()) {
            finish(server, scanned, read);
            return;
        }
        building = true;
        SpareTime.add(server, new TableRolls(server, unrolled.keySet(), read, () -> generation != GENERATION.get() || !server.isRunning(), seen -> {
            Map<ResourceLocation, StructureScan.Rolled> rolled = new TreeMap<>();
            Map<ResourceLocation, Set<ResourceLocation>> added = new TreeMap<>();
            seen.forEach((table, items) -> {
                Set<ResourceLocation> unread = new TreeSet<>(items);
                unread.removeAll(read.itemsByTable().getOrDefault(table, Set.of()));
                rolled.put(table, new StructureScan.Rolled(unrolled.get(table), unread));
                if (!unread.isEmpty()) {
                    added.put(table, unread);
                }
            });
            JesLog.debug("Rolling found items that reading doesn't show in {} loot tables {}", added.size(), added);
            OddsStore.save(server);
            StructureScan withRolls = scanned.withRolled(rolled);
            finish(server, withRolls, read.withItems(added, LootIntegrations.read()));
            if (key != null) {
                inBackground(server, generation, () -> write(dir, key, withRolls));
            }
        }));
    }

    /** Makes these the scan and the index, and sends the index. Server thread only. */
    private static void finish(MinecraftServer server, StructureScan done, LootIndex finished) {
        building = false;
        scan = done;
        index = finished;
        publish(server);
        built(true);
    }

    /**
     * Rolls these tables as the loot index does, in the server's spare time, with {@code hooks} for what
     * other mods' code changes as tables are rolled and without odds kept from before, then hands
     * {@code done} each table rolled and whether it was rolled in full rather than stopped after its
     * first rolls. Test hook. Server thread only.
     */
    public static void rollAsTheIndexDoes(MinecraftServer server, Set<ResourceLocation> tables, LootHooks.Found hooks,
                                          Consumer<Map<ResourceLocation, Boolean>> done) {
        TableRolls[] job = new TableRolls[1];
        job[0] = new TableRolls(server, tables, new LootIndex(Map.of(), Map.of()), hooks, false, () -> !server.isRunning(),
                seen -> done.accept(job[0].inFull));
        SpareTime.add(server, job[0]);
    }

    /**
     * Rolls loot tables on the server thread in the time its ticks leave over ({@link SpareTime}),
     * then hands {@code done} the items each one gave. Loot modifiers and other mods' loot code run in
     * the rolls as they do when a chest is filled, and some of them touch the world, so the rolls can't
     * run on the index's thread. Stops once {@code stale} is true, without calling {@code done}.
     */
    private static final class TableRolls implements SpareTime.Job {
        private final MinecraftServer server;
        private final Iterator<ResourceLocation> tables;
        private final int count;
        private final BooleanSupplier stale;
        private final Consumer<Map<ResourceLocation, Set<ResourceLocation>>> done;
        private final Map<ResourceLocation, Set<ResourceLocation>> seen = new TreeMap<>();
        /** The tables other mods' code changes as they're rolled, which are rolled in full. */
        private final LootHooks.Found hooks;
        /** What the index lists each table gives before these rolls. */
        private final Map<ResourceLocation, Set<ResourceLocation>> read;
        private final long started = System.nanoTime();
        /** Whether odds kept from an earlier start are used instead of rolling. */
        private final boolean reuseKept;
        /** Each table rolled, and whether it was rolled in full rather than stopped after its first rolls. */
        private final Map<ResourceLocation, Boolean> inFull = new TreeMap<>();
        private int stoppedEarly;
        private int reused;
        private ResourceLocation table;
        private LootRolls.Roller roller;
        /** Whether {@link #roller} is the table's first {@link #FIRST_ROLLS}. */
        private boolean first;
        private long tableNanos;
        private long rollingNanos;
        private int rolls;

        TableRolls(MinecraftServer server, Set<ResourceLocation> tables, LootIndex read, BooleanSupplier stale,
                   Consumer<Map<ResourceLocation, Set<ResourceLocation>>> done) {
            this(server, tables, read, LootHooks.find(server), true, stale, done);
        }

        TableRolls(MinecraftServer server, Set<ResourceLocation> tables, LootIndex read, LootHooks.Found hooks, boolean reuseKept,
                   BooleanSupplier stale, Consumer<Map<ResourceLocation, Set<ResourceLocation>>> done) {
            this.server = server;
            this.hooks = hooks;
            this.reuseKept = reuseKept;
            this.read = read.itemsByTable();
            // Tables Loot Integrations adds to go last, after the tables it rolls into them (givesOnlyListed).
            List<ResourceLocation> ordered = new ArrayList<>(tables);
            ordered.sort(Comparator.comparing(hooks::listed));
            this.tables = ordered.iterator();
            this.count = tables.size();
            this.stale = stale;
            this.done = done;
        }

        /**
         * Whether a table Loot Integrations adds to gave nothing in its first rolls that the index
         * doesn't list already: what reading it shows, and what the tables Loot Integrations rolls into
         * it give, including what their own rolls here found, like loot modifiers' items.
         */
        private boolean givesOnlyListed(ResourceLocation table, LootOdds odds) {
            Set<ResourceLocation> listed = new HashSet<>(read.getOrDefault(table, Set.of()));
            for (ResourceLocation source : hooks.integrations().sourcesOf(table)) {
                for (ResourceLocation item : seen.getOrDefault(source, Set.of())) {
                    if (!hooks.integrations().leftOut().contains(item)) {
                        listed.add(item);
                    }
                }
            }
            return listed.containsAll(itemsOf(odds));
        }

        @Override
        public boolean work(long nanos) {
            if (stale.getAsBoolean()) {
                return true;
            }
            long sliceStarted = System.nanoTime();
            long left;
            while ((left = nanos - (System.nanoTime() - sliceStarted)) > 0) {
                if (table == null) {
                    if (!tables.hasNext()) {
                        rollingNanos += System.nanoTime() - sliceStarted;
                        JesLog.debug("Rolled {} loot tables {} times in all for the loot index, in {} ms of the server's time over {} ms; "
                                        + "{} stopped after their first {} rolls fit what they give, {} named by other mods' loot code{}, {} with what "
                                        + "Loot Integrations adds listed; {} kept from an earlier start",
                                count, rolls, rollingNanos / 1_000_000L, (System.nanoTime() - started) / 1_000_000L, stoppedEarly, FIRST_ROLLS,
                                hooks.tables().size(), hooks.anyTable() ? ", which may change any table" : "",
                                hooks.integrations().map().keySet().stream().filter(hooks::listed).count(), reused);
                        done.accept(seen);
                        return true;
                    }
                    table = tables.next();
                    roller = null;
                    tableNanos = 0;
                }
                long before = System.nanoTime();
                boolean finished;
                boolean broke = false;
                try {
                    if (roller == null) {
                        LootOdds kept = reuseKept ? OddsStore.any(server, table) : null;
                        if (kept != null) {
                            // Rolled before, as it is now, on an earlier start: those rolls are used again.
                            reused++;
                            seen.put(table, itemsOf(kept));
                            if (OddsStore.forPlayers(server, table) != null) {
                                JesServer.keepOdds(kept);
                            }
                            table = null;
                            continue;
                        }
                        // From the seed and in the level the odds are rolled with. A table other mods' code
                        // changes as it's rolled is rolled in full from the start.
                        first = !hooks.touches(table);
                        roller = new LootRolls.Roller(LootRolls.level(server), table, first ? FIRST_ROLLS : ROLLS, table.hashCode());
                    }
                    finished = roller.rollFor(Math.min(left, TABLE_NANOS - tableNanos));
                } catch (RuntimeException | LinkageError | StackOverflowError e) {
                    // The roller leaves out a roll that throws and goes on, so this is JES's own code failing.
                    // What it found so far stops short, so it isn't kept, and the table is rolled again next time.
                    JesLog.warnOnce("index-roll:" + table, "Rolling the loot table {} for the loot index broke off, so it's rolled again next time", table, e);
                    finished = true;
                    broke = true;
                }
                tableNanos += System.nanoTime() - before;
                if (first && finished && !broke) {
                    if (hooks.listed(table) ? !givesOnlyListed(table, roller.odds()) : !LootMath.check(server, roller.odds()).fits()) {
                        // Something may change the table as it's rolled: rolled in full, from the same
                        // seed, so the first rolls are among them.
                        roller = new LootRolls.Roller(LootRolls.level(server), table, ROLLS, table.hashCode());
                        first = false;
                        continue;
                    }
                    stoppedEarly++;
                }
                if (finished || tableNanos >= TABLE_NANOS) {
                    if (!broke) {
                        LootOdds odds = roller.odds();
                        // Where the rolls fit what the table gives, its chances are worked out from it, and
                        // players get those without the table being rolled again for them. Not where the odds
                        // show items as these few rolls gave them, like the kinds of potion and book: a player's
                        // odds roll the table in full, which lists every kind and each named item as it comes.
                        LootMath.Checked checked = LootMath.check(server, odds);
                        boolean forPlayers = checked.fits() && !checked.variants();
                        if (forPlayers) {
                            JesServer.keepOdds(checked.odds());
                        }
                        OddsStore.keep(server, forPlayers ? checked.odds() : odds, forPlayers);
                        inFull.put(table, !first);
                        rolls += odds.rolls();
                        seen.put(table, itemsOf(odds));
                    }
                    table = null;
                }
            }
            rollingNanos += System.nanoTime() - sliceStarted;
            return false;
        }
    }

    /** The items a table's odds list. */
    private static Set<ResourceLocation> itemsOf(LootOdds odds) {
        Set<ResourceLocation> items = new TreeSet<>();
        for (LootOdds.Row row : odds.rows()) {
            items.add(BuiltInRegistries.ITEM.getKey(row.example().getItem()));
        }
        return items;
    }

    /**
     * Runs {@code task} on the index's thread. Anything it throws is logged, and the index isn't
     * tried again until the next /reload, as it would only fail the same way. Otherwise the thread
     * would end, players would wait for the index forever, and nothing would reach the log when a
     * pack's crash reporter handles uncaught errors.
     */
    private static void inBackground(MinecraftServer server, int generation, Runnable task) {
        WORKER.execute(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                JustEnoughStructures.LOGGER.error("Couldn't build the loot index, so finding structures by item won't work until the next /reload", t);
                server.execute(() -> {
                    if (generation == GENERATION.get()) {
                        checking = false;
                        building = false;
                        broken = true;
                        // Whoever is waiting for an index, or for the rest of an early one, is told
                        // that none is coming. Those with an earlier finished index keep using it.
                        if (payload == null || partial) {
                            Players.forEachOnline(server, WAITING, LootIndexStore::tellProgress);
                        }
                        built(false);
                    }
                });
            }
        });
    }

    /**
     * For a start that goes on with a build cut short ({@code cutShort}), or that generates again the
     * structures made from something that has changed: players get what was kept as an early index,
     * and are told how far it has got as the {@code left} structures are generated. Hands back what
     * counts those for {@link LootIndex#update}. Called on the index's thread.
     */
    private static IntConsumer goOnFrom(MinecraftServer server, int generation, StructureScan kept, int left, boolean cutShort) {
        int structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE).size();
        total = structures;
        done = Math.max(0, structures - left);
        if (chestItems == null) {
            chestItems = LootIndex.chestItems(server);
        }
        LootIndex soon = LootIndex.of(server, kept);
        server.execute(() -> {
            if (generation != GENERATION.get() || (index != null && !partial)) {
                return;
            }
            JesLog.debug(cutShort ? "Going on with the loot index build that was cut short: {} of {} structures still to generate"
                    : "Bringing the saved loot index up to date: {} of {} structures to generate again", left, structures);
            index = soon;
            partial = true;
            send(server);
            Players.forEachOnline(server, WAITING, LootIndexStore::tellProgress);
        });
        int from = done;
        return d -> {
            done = from + d;
            sayProgress(server, generation);
            progressWatcher.accept(done);
        };
    }

    /**
     * Called once the quick part of a build is done, and again about once a minute while structures are
     * generated. Players get the partial index instead of nothing until every structure has been
     * generated, unless they already have a finished one. Called on the index's thread.
     */
    private static void publishEarly(MinecraftServer server, int generation, StructureScan early, long started) {
        LootIndex soon = LootIndex.of(server, early);
        server.execute(() -> {
            if (generation != GENERATION.get() || !building || (index != null && !partial)) {
                return;
            }
            JesLog.debug("The loot index can be used after {} s, with {} of {} structures still to generate", (System.nanoTime() - started) / 1_000_000_000L,
                    total - done, total);
            index = soon;
            partial = true;
            send(server);
            Players.forEachOnline(server, WAITING, LootIndexStore::tellProgress);
        });
    }

    /** While the rest of an early index is built, tells everyone who has it how far that has got, at most every 2 seconds. Called on the index's thread. */
    private static void sayProgress(MinecraftServer server, int generation) {
        long now = System.currentTimeMillis();
        // Not once the last one is done: the finished index is on its way, and says so by arriving.
        if (!partial || done >= total || now - progressSaid < 2000) {
            return;
        }
        progressSaid = now;
        server.execute(() -> {
            if (generation == GENERATION.get() && partial) {
                Players.forEachOnline(server, WAITING, LootIndexStore::tellProgress);
            }
        });
    }

    /** Sends the finished index to everyone who asked; a dedicated server then saves the first views it hasn't saved yet. */
    private static void publish(MinecraftServer server) {
        partial = false;
        send(server);
        SavedPreviews.fill(server);
    }

    /** Builds what players get from the current index, leaving hidden structures out, and sends it to everyone who asked. */
    private static void send(MinecraftServer server) {
        payload = shown(server);
        Players.forEachOnline(server, WAITING, player -> JesServer.sendIndex(player, payload));
    }

    /**
     * After Pack tools changed which structures are hidden: everyone who asked gets the index again,
     * if that changed what they're sent. Only then, as EMI reloads fully for each index. Server thread only.
     */
    public static void hiddenChanged(MinecraftServer server) {
        if (index == null) {
            return;
        }
        byte[] now = shown(server);
        if (!Arrays.equals(now, payload)) {
            payload = now;
            Players.forEachOnline(server, WAITING, player -> JesServer.sendIndex(player, now));
        }
    }

    /** What players are sent of the current index. */
    private static byte[] shown(MinecraftServer server) {
        LootIndex shown = visible(index);
        boolean early = partial;
        return Blobs.deflate(Blobs.toBytes(server.registryAccess(), buf -> {
            LootCodecs.writeIndex(buf, shown);
            // Appended after the index, so older clients stop reading before it. Marks an early index
            // for EMI, which reloads fully for each index and so waits for the finished one.
            LootCodecs.writeIndexEarly(buf, early);
            // Then what structures place themselves, where clients from before it stop.
            LootCodecs.writeIndexPlaced(buf, shown.placedByStructure());
            // Then the kinds of potion and book each table gives, where clients from before kinds stop.
            LootCodecs.writeIndexKinds(buf, shown.kindsByTable());
        }));
    }

    /**
     * The templates a structure's pieces can be, as the last scan found them: none before there's a scan
     * or for a structure not built from pools. Server thread only.
     */
    public static Set<ResourceLocation> templates(ResourceLocation structure) {
        return scan == null ? Set.of() : scan.templates().getOrDefault(structure, Set.of());
    }

    /** The index without the structures the server hides, and without loot tables only they use. */
    public static LootIndex visible(LootIndex full) {
        Map<ResourceLocation, Set<ResourceLocation>> tables = new TreeMap<>();
        full.tablesByStructure().forEach((id, used) -> {
            if (!ServerConfig.hides(id)) {
                tables.put(id, used);
            }
        });
        Map<ResourceLocation, Set<ResourceLocation>> placed = new TreeMap<>();
        full.placedByStructure().forEach((id, items) -> {
            if (!ServerConfig.hides(id)) {
                placed.put(id, items);
            }
        });
        Set<ResourceLocation> stillUsed = tables.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        Map<ResourceLocation, Set<ResourceLocation>> items = new TreeMap<>();
        full.itemsByTable().forEach((table, found) -> {
            if (stillUsed.contains(table)) {
                items.put(table, found);
            }
        });
        Map<ResourceLocation, Map<ResourceLocation, Set<String>>> kinds = new TreeMap<>();
        full.kindsByTable().forEach((table, given) -> {
            if (stillUsed.contains(table)) {
                kinds.put(table, given);
            }
        });
        return new LootIndex(tables, items, placed, kinds);
    }

    /** What the scan is saved under: the same while the game, JES and the set of mods are (see {@link ScanParts#packKey}). Also for tests that delete what is saved. */
    public static String packKeyOf() {
        //? if >=26.1 {
        /*String game = SharedConstants.getCurrentVersion().name();
        *///?} else {
        String game = SharedConstants.getCurrentVersion().getName();
        //?}
        return ScanParts.packKey(FORMAT, game);
    }

    /**
     * What the rolls kept with a scan depend on besides each table: the loot modifier files and every
     * mod's version, as mod code can change what a table gives as it's rolled. Null if the files can't
     * be read, and then nothing is saved. Also for tests.
     */
    public static String rollsKeyOf(MinecraftServer server) {
        try {
            Hasher hasher = Hashing.sha256().newHasher();
            new TreeMap<>(JustEnoughStructures.modVersions()).forEach((id, version) -> hasher.putString(id + "@" + version + "|", StandardCharsets.UTF_8));
            hashFiles(hasher, server.getResourceManager(), List.of("loot_modifiers"), null);
            return hasher.hash().toString();
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't read the loot modifier files, so the loot index won't be saved", e);
            return null;
        }
    }

    /** The saved scan without the structures the game no longer has. */
    private static StructureScan stillHere(MinecraftServer server, StructureScan saved) {
        Set<ResourceLocation> now = server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet();
        Set<ResourceLocation> gone = new TreeSet<>();
        for (Map<ResourceLocation, ?> map : List.of(saved.tables(), saved.templates(), saved.placed(), saved.parts())) {
            map.keySet().stream().filter(id -> !now.contains(id)).forEach(gone::add);
        }
        if (gone.isEmpty()) {
            return saved;
        }
        JesLog.debug("{} structures in the saved loot index are gone from the game: {}", gone.size(), gone);
        Map<ResourceLocation, Set<ResourceLocation>> tables = new TreeMap<>(saved.tables());
        Map<ResourceLocation, Set<ResourceLocation>> templates = new TreeMap<>(saved.templates());
        Map<ResourceLocation, Set<ResourceLocation>> placed = new TreeMap<>(saved.placed());
        Map<ResourceLocation, Map<String, String>> parts = new TreeMap<>(saved.parts());
        Set<ResourceLocation> retry = new TreeSet<>(saved.retry());
        for (ResourceLocation id : gone) {
            tables.remove(id);
            templates.remove(id);
            placed.remove(id);
            parts.remove(id);
            retry.remove(id);
        }
        return new StructureScan(tables, templates, saved.patches(), retry, placed, saved.rolled(), saved.rolledUnder(), parts);
    }

    /**
     * The structures to generate again because something their entry was made from has changed, or
     * because the saved scan doesn't have them at all. The debug log says which and why.
     */
    private static Set<ResourceLocation> stale(MinecraftServer server, StructureScan base, Map<String, HashCode> files) {
        ScanParts partsOf = new ScanParts(server, files);
        Set<ResourceLocation> stale = new TreeSet<>();
        List<String> why = new ArrayList<>();
        for (ResourceLocation id : new TreeSet<>(server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet())) {
            if (base.retry().contains(id)) {
                continue;
            }
            Map<String, String> saved = base.parts().get(id);
            if (saved == null) {
                stale.add(id);
                why.add(id + " (new)");
                continue;
            }
            Set<String> changed = ScanParts.changed(saved, partsOf.again(id, saved));
            if (!changed.isEmpty()) {
                stale.add(id);
                why.add(id + " " + changed);
            }
        }
        if (!stale.isEmpty()) {
            JesLog.debug("{} structures are generated again, as what they were made from changed: {}", stale.size(),
                    why.subList(0, Math.min(why.size(), 40)));
        }
        lastStale = Set.copyOf(stale);
        return stale;
    }

    /**
     * A hash of the game and mod versions, every structure, pool, processor, template and loot
     * modifier file, in every mod and datapack, and Pack tools' changes to templates: what the
     * structure list's pictures and its saved first views are
     * kept under, as a structure's picture can change with any of them. Null if the files couldn't be
     * read. The loot index's scan is kept under {@link #packKeyOf} instead, structure by structure.
     */
    public static String fingerprintOf(MinecraftServer server) {
        return sourcesOf(server).fingerprint();
    }

    /**
     * The fingerprint ({@link #fingerprintOf}), and the hash of each source file by its place, which the
     * check of a saved scan uses for templates rather than reading them all again. A null fingerprint
     * and no files if they couldn't be read.
     */
    private record Sources(String fingerprint, Map<String, HashCode> files) {
    }

    private static Sources sourcesOf(MinecraftServer server) {
        try {
            Hasher hasher = Hashing.sha256().newHasher();
            //? if >=26.1 {
            /*String game = SharedConstants.getCurrentVersion().name();
            *///?} else {
            String game = SharedConstants.getCurrentVersion().getName();
            //?}
            hasher.putString(FORMAT + "|" + game + "|", StandardCharsets.UTF_8);
            new TreeMap<>(JustEnoughStructures.modVersions()).forEach((id, version) ->
                    hasher.putString(id + "@" + version + "|", StandardCharsets.UTF_8));
            Map<String, HashCode> files = new HashMap<>();
            hashFiles(hasher, server.getResourceManager(), SOURCES, files);
            // Pack tools' changes, as read when the templates are, at the start and on each /reload.
            LootOverrides.hashPatches(hasher);
            if (JesLog.enabled()) {
                logChanges(files);
            }
            return new Sources(hasher.hash().toString(), files);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't fingerprint the loot index's sources, so it won't be saved", e);
            return new Sources(null, Map.of());
        }
    }

    /**
     * Hashes the name and bytes of every file in these folders of the server's data, from every mod
     * and datapack, in the same order each time. Each file's hash also goes in {@code files}, unless
     * that is null.
     */
    static void hashFiles(Hasher hasher, ResourceManager resources, List<String> sources, Map<String, HashCode> files) throws IOException {
        for (String source : sources) {
            for (Map.Entry<ResourceLocation, Resource> file : new TreeMap<>(resources.listResources(source, path -> true)).entrySet()) {
                hasher.putString(file.getKey().toString(), StandardCharsets.UTF_8);
                try (InputStream in = file.getValue().open()) {
                    byte[] bytes = in.readAllBytes();
                    hasher.putBytes(bytes);
                    if (files != null) {
                        files.put(file.getKey().toString(), Hashing.murmur3_128().hashBytes(bytes));
                    }
                }
            }
        }
    }

    /**
     * For the debug log: which source files changed since the last fingerprint. A pack whose files
     * come out different on every reload has its whole index built again each time.
     */
    private static void logChanges(Map<String, HashCode> files) {
        Map<String, HashCode> before = lastFiles;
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

    private static Path folder() {
        return JustEnoughStructures.cacheDir().resolve("loot-index");
    }

    /** Returns the scan saved under this fingerprint, or null if there's none or it can't be read. */
    public static StructureScan read(Path dir, String key) {
        return readFile(dir.resolve(key + ".bin"));
    }

    /**
     * What a build cut short under this fingerprint kept (see {@link #keep}), or null. Kept apart from the
     * finished scan, under {@link #KEPT_SUFFIX}, so that only a start that finds no finished one goes on
     * with it, and versions from before don't read it.
     */
    static StructureScan readKept(Path dir, String key) {
        return readFile(dir.resolve(key + KEPT_SUFFIX));
    }

    /** Keeps what a build has done so far under this fingerprint, until the finished scan is saved. */
    private static void keep(Path dir, String key, StructureScan sofar) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve(key + KEPT_SUFFIX);
            SafeFiles.write(file, Blobs.deflate(Blobs.toBytes(RegistryAccess.EMPTY, buf -> Codecs.writeScan(buf, sofar))));
            CacheFiles.keepNewest(dir, p -> p.toString().endsWith(KEPT_SUFFIX), 2, file);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't keep the loot index build so far in {}", dir, e);
        }
    }

    private static StructureScan readFile(Path file) {
        if (!Files.exists(file)) {
            return null;
        }
        try {
            StructureScan saved = Codecs.readScan(Blobs.fromBytes(RegistryAccess.EMPTY, Blobs.inflate(Files.readAllBytes(file))));
            CacheFiles.markUsed(file);
            return saved;
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't read the saved loot index {}, building it again", file, e);
            return null;
        }
    }

    /**
     * Saves the scan under this fingerprint, keeping the few most recently used others. What a build cut
     * short kept under it is no longer needed.
     */
    public static void write(Path dir, String key, StructureScan saved) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve(key + ".bin");
            SafeFiles.write(file, Blobs.deflate(Blobs.toBytes(RegistryAccess.EMPTY, buf -> Codecs.writeScan(buf, saved))));
            CacheFiles.keepNewest(dir, p -> p.toString().endsWith(".bin"), KEPT_FILES, file);
            Files.deleteIfExists(dir.resolve(key + KEPT_SUFFIX));
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't save the loot index to {}", dir, e);
        }
    }
}
