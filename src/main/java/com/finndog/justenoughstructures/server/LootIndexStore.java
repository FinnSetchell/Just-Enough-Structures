package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.Threads;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootIntegrations;
import com.finndog.justenoughstructures.loot.LootTables;
import com.finndog.justenoughstructures.loot.ScanParts;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.loot.StructureScanner;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.LootCodecs;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The loot index, saved to disk so it's only rebuilt when its sources change.
 *
 * <p>The slow part, which loot tables each structure uses and what it places itself, is saved as a {@link StructureScan}
 * under a key of the game, JES and the set of mods ({@link CacheKeys#scan}): a mod added or taken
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
 * get the finished index when it's done. A start that reads a saved scan but has to roll its loot
 * tables again sends what the scan reads as an early index too, before the rolls.
 */
public final class LootIndexStore {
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
    /** The last scan finished, or an early one, kept while the next is built, for which structures use each piece. */
    private static StructureScan lastScan;
    private static LootIndex index;
    private static byte[] payload;
    private static String fingerprint;
    // What the scan is saved under and what its rolls depend on (CacheKeys).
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
        Path dir = ScanFiles.folder();
        // Read at once, not behind a build that's going on, so a player's odds aren't rolled again meanwhile.
        CompletableFuture<Void> odds = CompletableFuture.runAsync(() -> OddsStore.refresh(server, () -> generation == GENERATION.get(), wiping), ODDS);
        inBackground(server, generation, () -> {
            long started = System.nanoTime();
            CacheKeys.Sources sources = CacheKeys.sources(server);
            String current = sources.fingerprint();
            String pack = CacheKeys.scan();
            String rolls = CacheKeys.rolls(server);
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
                ScanFiles.forget(dir, pack);
                server.execute(() -> {
                    if (generation == GENERATION.get()) {
                        wipe = false;
                    }
                });
            }
            StructureScan saved = wiping || rolls == null ? null : pack.equals(known) ? knownScan : ScanFiles.read(dir, pack);
            // A build that was cut short, by quitting, a crash, a stop or a /reload, is gone on with from
            // what it kept: its structures still to generate are among those to try again.
            boolean goingOn = false;
            if (saved == null && rolls != null && !wiping) {
                saved = ScanFiles.readKept(dir, pack);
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
                        progress = goOnFrom(server, generation, base, StructureScanner.toGenerateAgain(base, stale), goingOn);
                    }
                    updated = StructureScanner.update(server, base, stale, () -> generation != GENERATION.get() || !server.isRunning(), progress);
                    if (updated == null) {
                        return;
                    }
                    // Each table is written out once for its hash.
                    Map<ResourceLocation, String> hashes = LootTables.hashes(server, updated.usedTables());
                    updatedIndex = LootIndex.of(server, updated, hashes);
                    unrolled = updated.unrolled(hashes);
                    if (updated != saved || goingOn) {
                        ScanFiles.write(dir, pack, updated);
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
                chestItems = LootTables.chestItems(server);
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
                    if (!toRoll.isEmpty() && (index == null || partial)) {
                        // The rolls can take minutes, after any mod's update, so players with no finished index
                        // get what the saved scan reads as an early one meanwhile, as on a build from nothing.
                        total = server.registryAccess().registryOrThrow(Registries.STRUCTURE).size();
                        done = total;
                        useEarly(server, readyIndex, ready);
                    }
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
        WORKER.execute(() -> ScanFiles.forget(dir, key));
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
        lastScan = null;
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
        Path dir = ScanFiles.folder();
        inBackground(server, generation, () -> {
            long started = System.nanoTime();
            if (chestItems == null) {
                chestItems = LootTables.chestItems(server);
            }
            AtomicInteger failed = new AtomicInteger();
            // This also captures every structure's first view along the way, which is saved for players.
            // What it has done is kept as it goes, so a build cut short is gone on with at the next start.
            StructureScan made = StructureScanner.scan(server, ids, d -> {
                        done = d;
                        sayProgress(server, generation);
                        progressWatcher.accept(d);
                    }, () -> generation != GENERATION.get() || !server.isRunning(), failed,
                    (id, firstView) -> SavedPreviews.offer(server, id, StructureCapture.defaultSeed(id), firstView),
                    early -> {
                        if (key != null) {
                            ScanFiles.keep(dir, key, early);
                        }
                        publishEarly(server, generation, early, started);
                    },
                    sofar -> {
                        if (key != null) {
                            ScanFiles.keep(dir, key, sofar);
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
            Map<ResourceLocation, String> unrolled = scanned.unrolled(LootTables.hashes(server, scanned.usedTables()));
            JesLog.debug("Indexed the loot of {} structures in {} s ({} wouldn't generate, {} to try again)", ids.size(),
                    (System.nanoTime() - started) / 1_000_000_000L, failed.get(), scanned.retry().size());
            if (key != null) {
                // Saved before the rolls as well, so a server stopped during them only has those left to do.
                ScanFiles.write(dir, key, scanned);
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
        SpareTime.add(server, new IndexRolls(server, unrolled.keySet(), read, () -> generation != GENERATION.get() || !server.isRunning(), (seen, never) -> {
            Rolls done = afterRolls(scanned, read, unrolled, seen, never);
            OddsStore.save(server);
            finish(server, done.scan(), done.index());
            if (key != null) {
                inBackground(server, generation, () -> ScanFiles.write(dir, key, done.scan()));
            }
        }));
    }

    /** A scan with its tables' rolls kept, and the index with what they found and didn't. */
    public record Rolls(StructureScan scan, LootIndex index) {
    }

    /**
     * The scan with what rolling each of these tables gave, and gives at most 0.1% of the time or never,
     * kept with it ({@code seen}, {@code never}, from {@link IndexRolls}), and the index {@code read} from
     * it before the rolls, with what reading doesn't show added and what's that rare taken out.
     */
    private static Rolls afterRolls(StructureScan scanned, LootIndex read, Map<ResourceLocation, String> unrolled,
                                    Map<ResourceLocation, Set<ResourceLocation>> seen, Map<ResourceLocation, Set<ResourceLocation>> never) {
        Map<ResourceLocation, StructureScan.Rolled> rolled = new TreeMap<>();
        Map<ResourceLocation, Set<ResourceLocation>> added = new TreeMap<>();
        seen.forEach((table, items) -> {
            Set<ResourceLocation> unread = new TreeSet<>(items);
            unread.removeAll(read.itemsByTable().getOrDefault(table, Set.of()));
            rolled.put(table, new StructureScan.Rolled(unrolled.get(table), unread, never.getOrDefault(table, Set.of())));
            if (!unread.isEmpty()) {
                added.put(table, unread);
            }
        });
        JesLog.debug("Rolling found items that reading doesn't show in {} loot tables {}, and gave some it does show at most 0.1% of the time in {} {}",
                added.size(), added, never.size(), never);
        return new Rolls(scanned.withRolled(rolled), read.withItems(added, never, LootIntegrations.read()));
    }

    /**
     * Rolls the tables {@code scan}'s structures use as the loot index does, in the server's spare time,
     * without odds kept from before, then hands {@code done} the scan and index as the index would have
     * them after. Test hook. Server thread only.
     */
    public static void rollAsTheIndexDoes(MinecraftServer server, StructureScan scan, Consumer<Rolls> done) {
        Map<ResourceLocation, String> hashes = LootTables.hashes(server, scan.usedTables());
        LootIndex read = LootIndex.of(server, scan, hashes);
        Map<ResourceLocation, String> unrolled = scan.unrolled(hashes);
        SpareTime.add(server, new IndexRolls(server, unrolled.keySet(), read, LootHooks.find(server), false, () -> !server.isRunning(),
                (seen, never) -> done.accept(afterRolls(scan, read, unrolled, seen, never))));
    }

    /** Makes these the scan and the index, and sends the index. Server thread only. */
    private static void finish(MinecraftServer server, StructureScan done, LootIndex finished) {
        building = false;
        scan = done;
        lastScan = done;
        index = finished;
        publish(server);
        built(true);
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
     * counts those for {@link StructureScanner#update}. Called on the index's thread.
     */
    private static IntConsumer goOnFrom(MinecraftServer server, int generation, StructureScan kept, int left, boolean cutShort) {
        int structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE).size();
        total = structures;
        done = Math.max(0, structures - left);
        if (chestItems == null) {
            chestItems = LootTables.chestItems(server);
        }
        LootIndex soon = LootIndex.of(server, kept);
        server.execute(() -> {
            if (generation != GENERATION.get() || (index != null && !partial)) {
                return;
            }
            JesLog.debug(cutShort ? "Going on with the loot index build that was cut short: {} of {} structures still to generate"
                    : "Bringing the saved loot index up to date: {} of {} structures to generate again", left, structures);
            useEarly(server, soon, kept);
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
            useEarly(server, soon, early);
        });
    }

    /**
     * Makes this the index for now and sends it, with how far the rest has got. Its scan knows the pieces
     * each structure's pools can place, so it stands in for which structures use a piece. Server thread only.
     */
    private static void useEarly(MinecraftServer server, LootIndex early, StructureScan earlyScan) {
        index = early;
        lastScan = earlyScan;
        partial = true;
        send(server);
        Players.forEachOnline(server, WAITING, LootIndexStore::tellProgress);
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
        return scan == null ? Set.of() : scan.entry(structure).templates();
    }

    /** Goes up at each start, /reload and stop, so what's kept for one of them is known not to be for the next. */
    public static int generation() {
        return GENERATION.get();
    }

    /**
     * The templates each structure's pieces can be, as the last scan found them, or, while the index is
     * built, the early one or the scan before; null before there's been a scan. Server thread only.
     */
    public static Map<ResourceLocation, Set<ResourceLocation>> piecesByStructure() {
        StructureScan known = scan != null ? scan : lastScan;
        return known == null ? null : known.templates();
    }

    /**
     * What each structure was scanned from ({@link ScanParts}), its pools and processor lists among them,
     * as {@link #piecesByStructure} has its templates. Empty before there's been a scan. Server thread only.
     */
    public static Map<ResourceLocation, Map<String, String>> partsByStructure() {
        StructureScan known = scan != null ? scan : lastScan;
        return known == null ? Map.of() : known.parts();
    }

    /** Whether every structure has been scanned as the game has them now, so a file {@link #partsByStructure} has nowhere isn't used. Server thread only. */
    public static boolean scanned() {
        return scan != null;
    }

    /**
     * For each of {@code templates}, the structures whose pieces can be it, as the last scan found them:
     * none before there's been a scan, or for a piece no structure uses any more. While the index is built,
     * the early one, or the scan before, says, as which structures use a piece seldom changes. Server thread only.
     */
    public static Map<ResourceLocation, List<ResourceLocation>> structuresUsing(Collection<ResourceLocation> templates) {
        StructureScan known = scan != null ? scan : lastScan;
        if (known == null) {
            Map<ResourceLocation, List<ResourceLocation>> out = new TreeMap<>();
            templates.forEach(template -> out.put(template, List.of()));
            return out;
        }
        return known.structuresUsing(templates);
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

    /** The saved scan without the structures the game no longer has. */
    private static StructureScan stillHere(MinecraftServer server, StructureScan saved) {
        Set<ResourceLocation> now = server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet();
        Set<ResourceLocation> gone = new TreeSet<>(saved.entries().keySet());
        gone.removeAll(now);
        if (gone.isEmpty()) {
            return saved;
        }
        JesLog.debug("{} structures in the saved loot index are gone from the game: {}", gone.size(), gone);
        return saved.without(gone);
    }

    /**
     * The structures to generate again because something their entry was made from has changed, or
     * because the saved scan doesn't have them at all. The debug log says which and why.
     */
    private static Set<ResourceLocation> stale(MinecraftServer server, StructureScan base, Map<String, String> files) {
        ScanParts partsOf = new ScanParts(server, files);
        Set<ResourceLocation> stale = new TreeSet<>();
        List<String> why = new ArrayList<>();
        for (ResourceLocation id : new TreeSet<>(server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet())) {
            if (base.retry().contains(id)) {
                continue;
            }
            Map<String, String> saved = base.entry(id).parts();
            if (saved.isEmpty()) {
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
}
