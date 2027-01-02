package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.loot.LootMath;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import com.finndog.justenoughstructures.loot.RemovedItems;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.CatalogCodecs;
import com.finndog.justenoughstructures.network.LootCodecs;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.StructureNameFiles;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.TemplatePatches;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.structure.Structure;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * The server's side of JES as the game runs: starting, reloading and stopping, and the browser's list,
 * loot and loot chances. ServerPackets calls the requests on the server thread. Previews are
 * {@link Captures}', locating {@link Locating}'s and Pack tools' requests {@link PackToolsServer}'s.
 */
public final class JesServer {
    static final int MAX_CONTAINER_SLOTS = 54;
    /** How long one table's odds roll in all. A table some mod makes slow to roll gets fewer rolls. */
    static final long ODDS_BUDGET_NANOS = TimeUnit.SECONDS.toNanos(3);
    private static final AtomicInteger TRANSFER_IDS = new AtomicInteger();
    private static byte[] catalog;
    /** The fingerprint {@link #catalog} was sent with, which tells clients which saved pictures still match. */
    private static String catalogFingerprint;

    private static final Map<ResourceLocation, LootOdds> ODDS_CACHE = new ConcurrentHashMap<>();
    /** Odds still being rolled, with everyone waiting for each. Only touched on the server thread. */
    private static final Map<ResourceLocation, List<Consumer<LootOdds>>> ROLLING = new HashMap<>();
    // Players who've opened the browser or been in a structure edit plot this session, so they have the mod and
    // hear about a /reload and changes to who can use Pack tools.
    private static final Set<UUID> BROWSING = ConcurrentHashMap.newKeySet();

    private JesServer() {
    }

    /** The server that's running, for code with nothing else to ask, like a datapack being read. Null between worlds. */
    private static volatile MinecraftServer running;
    /** Whether the chunk guard's been checked since the server started. */
    private static boolean guardChecked;

    public static MinecraftServer running() {
        return running;
    }

    /** When the server has started and its worlds are loaded. */
    public static void started(MinecraftServer server) {
        reload(server);
        EditSessions.started(server);
    }

    /** When a player has joined. */
    public static void joined(ServerPlayer player) {
        PackToolsAccess.joined(player);
        EditSessions.joined(player);
    }

    /** At the end of each server tick. */
    public static void tickEnded(MinecraftServer server) {
        SpareTime.tickEnded(server);
        EditSessions.tick(server);
        tellEditors(server);
    }

    /**
     * Tells anyone in the structure edit dimension who hasn't been told yet what {@link #sendSettings} says,
     * as the chest and spawner popups there offer Pack tools without the browser ever being opened. They
     * count as browsing from then on, so a /reload or a change to the rules reaches the popups too. Looked
     * at each tick, not as they arrive, since on Fabric a player joining there is only known to have the
     * mod a moment later.
     */
    private static void tellEditors(MinecraftServer server) {
        ServerLevel level = EditPlots.level(server);
        if (level == null) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (!BROWSING.contains(player.getUUID()) && JesNetwork.canSend(player, JesNetwork.SETTINGS)) {
                BROWSING.add(player.getUUID());
                sendSettings(player, false, false);
            }
        }
    }

    /**
     * Reads the server settings again and starts over, when the server starts and after /reload.
     * Mentions hidden ids that aren't structures, which are usually typos.
     */
    public static void reload(MinecraftServer server) {
        running = server;
        reloadedFor = server.getResourceManager();
        reloads++;
        if (!guardChecked) {
            guardChecked = StructureCapture.checkChunkGuard(server);
        }
        warnUnknownHidden(server, ServerConfig.load());
        invalidate();
        PackToolsServer.reloaded();
        // Saved first views wait for the loot index's fingerprint, as what they were made from may have changed.
        SavedPreviews.forget();
        LootIndexStore.refresh(server);
        Players.forEachOnline(server, BROWSING, player -> sendSettings(player, true, true));
    }

    /**
     * {@code /jes reload}: forgets the loot index and the kept loot chances and, with {@code everything},
     * the names, captures and saved first views as well, those of the game as it's set up now, on disk
     * too, and builds them again from the game as it's loaded now. Unlike a /reload, nothing is read
     * from the datapacks again; server.json5 is read before this, by {@link #readSettings}. Everyone browsing is told, as after a /reload, so their
     * chances and index are asked for again. {@code done} is told once the index is built again, or that
     * it couldn't be. Server thread only.
     */
    public static void rebuild(MinecraftServer server, boolean everything, Consumer<Boolean> done) {
        running = server;
        if (everything) {
            StructureNameFiles.forget();
            Captures.clear();
            catalog = null;
            SavedPreviews.forgetAndWipe();
        }
        ODDS_CACHE.clear();
        ROLLING.clear();
        OddsStore.reloaded();
        OddsStore.forgetAll();
        RemovedItems.forget();
        LootIndexStore.whenBuilt(done);
        LootIndexStore.rebuild(server);
        Players.forEachOnline(server, BROWSING, player -> sendSettings(player, true, everything));
    }

    /**
     * For {@code /jes reload}: reads server.json5 again and puts it in use, as a Pack tools save
     * does, so structures newly hidden leave the loot index players have at once.
     * A change to container_changes waits for a /reload, as it does there: the structures' templates
     * only get it when they load again. Server thread only.
     */
    public static void readSettings(MinecraftServer server) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.Settings now = ServerConfig.load();
        warnUnknownHidden(server, now);
        PackToolsServer.rulesRead(before, now);
        structuresChanged(server);
    }

    /** The server's resources as JES last reloaded for them: each /reload makes new ones. Server thread only. */
    private static Object reloadedFor;
    // How many times JES has reloaded, and how many of those the tick check caught up with. Test hooks.
    private static int reloads;
    private static int lateReloads;

    /** How many times JES has reloaded since the game started. Test hook. */
    public static int reloads() {
        return reloads;
    }

    /** How many of those were a /reload caught up with on a tick, as its hook hadn't come. Test hook. */
    public static int lateReloads() {
        return lateReloads;
    }
    /** Whether the loaders' next reload hook is kept from JES, as another mod's mixin can stop the event firing. Test hook. */
    private static volatile boolean missReloadHooks;

    /**
     * Keeps the loaders' next reload hook from JES, or lets it through again. Only the next one, so a
     * test that times out can't keep every later /reload's from JES. Test hook.
     */
    public static void missReloadHooks(boolean miss) {
        missReloadHooks = miss;
    }

    /**
     * The loaders' hook for a /reload whose data is all in place. Nothing is done if JES has already
     * caught up with it ({@link #noticeReload}), so it's never done twice.
     */
    public static void reloaded(MinecraftServer server) {
        if (missReloadHooks) {
            missReloadHooks = false;
            return;
        }
        if (server.getResourceManager() != reloadedFor) {
            reload(server);
        }
    }

    /**
     * How long the loaders' reload hook has to come once the server's resources are new. It usually
     * comes in a task queued by the /reload, which the server runs within four ticks; until then other
     * mods' end-of-reload listeners, which JES may read, haven't all run either.
     */
    private static final int HOOK_GRACE_TICKS = 10;
    // New resources whose hook hasn't come yet, and the tick they were first seen on. Server thread only.
    private static Object noticed;
    private static int noticedAt;

    /**
     * As each server tick starts: a /reload whose hook didn't reach JES is caught up with here, from the
     * server's resources being new half a second after they were first seen so. Another mod's mixin can
     * return from the server's reload before Fabric's end-of-reload event is fired, and then no mod's
     * listener for it runs.
     */
    static void noticeReload(MinecraftServer server) {
        if (server != running || reloadedFor == null) {
            return;
        }
        Object now = server.getResourceManager();
        if (now == reloadedFor) {
            noticed = null;
            return;
        }
        if (now != noticed) {
            noticed = now;
            noticedAt = server.getTickCount();
            return;
        }
        if (server.getTickCount() - noticedAt < HOOK_GRACE_TICKS) {
            return;
        }
        noticed = null;
        JesLog.warnOnce("late-reload", "The loader's end-of-reload event didn't come within half a second of a /reload, "
                + "so Just Enough Structures caught up then. Another mod may be keeping that event from firing");
        lateReloads++;
        // On a tick, where a throw would stop the server, not in a task as the hook is.
        try {
            reload(server);
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            JustEnoughStructures.LOGGER.error("Couldn't catch up with a /reload", e);
        }
    }

    /** Mentions hidden ids that aren't structures, which are usually typos. */
    static void warnUnknownHidden(MinecraftServer server, ServerConfig.Settings settings) {
        var structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (ResourceLocation id : settings.hiddenStructures()) {
            if (!structures.containsKey(id)) {
                JustEnoughStructures.LOGGER.warn("{} is set to be hidden, but there's no structure with that id", id);
            }
        }
    }

    /**
     * After Pack tools changed the server's rules, which structures are shown or what's said about
     * them: the list is built again, the previews kept in memory are dropped, saved first views are
     * read from the folder for the new settings, everyone with the loot index gets it again if a
     * structure was hidden or shown, and everyone browsing is told, along with whether they can still
     * use Pack tools.
     */
    public static void structuresChanged(MinecraftServer server) {
        catalog = null;
        Captures.clear();
        SavedPreviews.use(server, LootIndexStore.knownFingerprint());
        LootIndexStore.hiddenChanged(server);
        Players.forEachOnline(server, BROWSING, player -> sendSettings(player, false, true));
    }

    /**
     * Before the world loads, so the settings and container changes are in place for the first
     * chunks it generates, not just from the first /reload.
     */
    public static void starting(MinecraftServer server) {
        running = server;
        ServerConfig.load();
        TemplatePatches.reloadAll();
        StructureFiles.opening(server.getResourceManager());
    }

    /** Drops what's cached from the current structures and loot. Called on start, after /reload and on stop. */
    public static void invalidate() {
        TemplatePatches.reloadAll();
        StructureNameFiles.forget();
        Captures.clear();
        catalog = null;
        ODDS_CACHE.clear();
        ROLLING.clear();
        OddsStore.reloaded();
        RemovedItems.forget();
    }

    /**
     * Called once the structure fingerprint is known. Resends the structure list to everyone browsing
     * who got it without that fingerprint, so clients know which saved pictures are still valid.
     * Server thread only.
     */
    static void fingerprintKnown(MinecraftServer server, String fingerprint) {
        SavedPreviews.use(server, fingerprint);
        if (catalog == null || Objects.equals(catalogFingerprint, fingerprint)) {
            return;
        }
        catalog = null;
        Players.forEachOnline(server, BROWSING, player -> sendSettings(player, false, true));
    }

    /**
     * When a player leaves, as the game removes them and before it saves them (Forge's and NeoForge's
     * logout event, Fabric API's leave event, or on Fabric 1.20.1 a mixin at the same place): sends them
     * back if they're editing a structure, drops anything they were halfway through sending, stops their
     * previews and pictures, and stops sending them the loot index, as they may come back without the mod.
     */
    public static void left(ServerPlayer player) {
        EditSessions.left(player);
        UUID id = player.getUUID();
        Uploads.forget(id);
        RequestLimits.forget(id);
        Captures.left(id);
        PackToolsServer.left(id);
        BROWSING.remove(id);
        LootIndexStore.left(id);
    }

    /** When the server stops: drops what belonged to that world, and stops the loot index and the captures under way. */
    public static void stop() {
        if (running != null) {
            // First, while players are still in the game.
            EditSessions.stopping(running);
        }
        OddsStore.stop(running);
        running = null;
        reloadedFor = null;
        noticed = null;
        guardChecked = false;
        invalidate();
        Uploads.clear();
        RequestLimits.clear();
        LootIndexStore.stop();
        CacheKeys.stopped();
        SpareTime.clear();
        SavedPreviews.stop();
        BROWSING.clear();
        Captures.stop();
        PackToolsServer.stopped();
        Locating.clear();
    }

    /** Whether the player has opened the browser or been in an edit plot this session and is still in the game. */
    static boolean browsing(UUID player) {
        return BROWSING.contains(player);
    }

    public static void onRequestIndex(ServerPlayer player) {
        LootIndexStore.request(player);
    }

    static void sendIndex(ServerPlayer player, byte[] payload) {
        if (maySend(player, payload)) {
            sendBlob(player, JesNetwork.KIND_INDEX, 0, payload);
        }
    }

    public static void sendIndexProgress(ServerPlayer player, int done, int total, boolean failed, Set<ResourceLocation> chestItems, boolean firstComing) {
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        Messages.writeIndexProgress(buf, new Messages.IndexProgress(done, total, failed, chestItems, firstComing));
        JesNetwork.send(player, JesNetwork.INDEX_PROGRESS, buf);
    }

    public static void onRequestCatalog(ServerPlayer player) {
        MinecraftServer server = Players.server(player);
        // A server with no chunk loaded when it started has one now, around this player.
        if (!guardChecked) {
            guardChecked = StructureCapture.checkChunkGuard(server);
        }
        if (catalog == null) {
            List<StructureCatalog.Entry> entries = visibleCatalog(server);
            String fingerprint = LootIndexStore.knownFingerprint();
            catalog = Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> {
                CatalogCodecs.writeFingerprint(buf, fingerprint);
                CatalogCodecs.writeCatalog(buf, entries);
                // Names go after the list, so older clients that don't read names stop before them.
                CatalogCodecs.writeNames(buf, StructureNameFiles.all());
                // Then the tags, likewise after the names.
                CatalogCodecs.writeTags(buf, structureTags(server, entries));
            }));
            catalogFingerprint = fingerprint;
        }
        BROWSING.add(player.getUUID());
        sendSettings(player, false, false);
        if (maySend(player, catalog)) {
            sendBlob(player, JesNetwork.KIND_CATALOG, 0, catalog);
        }
    }

    /**
     * Who can locate and teleport, and whether this player can use Pack tools, so the browser only
     * offers what the server will allow. {@code reloaded} drops everything the client has from before
     * a /reload; {@code structuresChanged} only the list of structures.
     */
    private static void sendSettings(ServerPlayer player, boolean reloaded, boolean structuresChanged) {
        ServerConfig.Settings settings = ServerConfig.get();
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        Messages.writeBrowserSettings(buf, new Messages.BrowserSettings(settings.locatePermission(), settings.teleportPermission(), reloaded,
                Locating.compassUsable(), PackToolsAccess.allowed(player), structuresChanged, JesNetwork.FEATURE_FILE_EDITOR));
        JesNetwork.send(player, JesNetwork.SETTINGS, buf);
    }

    /** Every structure except those the server hides, with loot locations hidden where the server or the structure says so. */
    public static List<StructureCatalog.Entry> visibleCatalog(MinecraftServer server) {
        boolean showLoot = ServerConfig.get().showLootLocations();
        return StructureCatalog.build(server).stream()
                .filter(entry -> !ServerConfig.hides(entry.id()))
                .map(entry -> showLoot ? entry : entry.withInfo(entry.info().hidingLoot()))
                .toList();
    }

    /** Each structure tag with the listed structures in it, for searching by tag. Tags with none of them are left out. */
    public static Map<ResourceLocation, List<ResourceLocation>> structureTags(MinecraftServer server, List<StructureCatalog.Entry> entries) {
        Set<ResourceLocation> listed = new HashSet<>();
        entries.forEach(entry -> listed.add(entry.id()));
        var structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Map<ResourceLocation, List<ResourceLocation>> tags = new TreeMap<>();
        Regs.tagIds(structures).forEach(tag -> {
            List<ResourceLocation> members = new ArrayList<>();
            for (Holder<Structure> structure : structures.getTagOrEmpty(tag)) {
                structure.unwrapKey().map(key -> Ids.of(key)).filter(listed::contains).ifPresent(members::add);
            }
            if (!members.isEmpty()) {
                tags.put(tag.location(), members);
            }
        });
        return tags;
    }

    public static void onRequestLoot(ServerPlayer player, int requestId, ResourceLocation table, long seed, int size) {
        answerLoot(player, requestId, table, LootRolls.table(Players.server(player), table), seed, size);
    }

    /** Answers with a roll of {@code loot}, which is handed in so that a test's needn't be a loaded table. */
    public static void answerLoot(ServerPlayer player, int requestId, ResourceLocation table, LootTable loot, long seed, int size) {
        List<ItemStack> items = LootRolls.fill(LootRolls.level(Players.server(player)), table, loot, seed, Math.max(1, Math.min(size, MAX_CONTAINER_SLOTS)));
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        buf.writeVarInt(requestId);
        LootCodecs.writeItems(buf, items);
        JesNetwork.send(player, JesNetwork.LOOT, buf);
    }

    public static void onRequestOdds(ServerPlayer player, int requestId, ResourceLocation table) {
        Consumer<LootOdds> reply = odds -> {
            FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
            buf.writeVarInt(requestId);
            LootCodecs.writeOdds(buf, odds);
            JesNetwork.send(player, JesNetwork.ODDS, buf);
        };
        MinecraftServer server = Players.server(player);
        // Only tables that exist are kept, so made-up names from a client can't fill the cache. One
        // that doesn't exist would only ever roll nothing, so that's the answer, without rolling it.
        if (!LootOverrides.exists(server, table)) {
            reply.accept(new LootOdds(table, LootOdds.FULL_ROLLS, LootOdds.FULL_ROLLS, List.of()));
            return;
        }
        odds(server, table, LootRolls.table(server, table), reply);
    }

    /**
     * Forgets a table's odds kept in memory, as a restart would. For tests. One table only, as other
     * tests running at the same time keep odds of their own.
     */
    public static void forgetOdds(ResourceLocation table) {
        ODDS_CACHE.remove(table);
    }

    /**
     * Keeps odds the loot index's rolls already worked out, so a player asking for them isn't kept
     * waiting while the table is rolled again. Kept until a reload, like the odds rolled for players.
     */
    public static void keepOdds(LootOdds odds) {
        ODDS_CACHE.put(odds.tableId(), odds);
    }

    /**
     * Keeps odds rolled for a player who asked for them. The loot index goes by what {@link OddsStore}
     * keeps, and would leave out every item a slow table's few rolls missed. So odds of fewer rolls than
     * it would make itself only answer the next players, until it has rolled the table.
     */
    public static void keepPlayersOdds(MinecraftServer server, LootOdds odds, boolean loaded) {
        if (!odds.workedOut() && odds.rolls() + odds.failedRolls() < IndexRolls.LEAST_ROLLS) {
            ODDS_CACHE.putIfAbsent(odds.tableId(), odds);
            return;
        }
        ODDS_CACHE.put(odds.tableId(), odds);
        if (loaded) {
            OddsStore.keep(server, odds, true);
        }
    }

    /**
     * Hands {@code reply} the odds of a table that exists, rolled once and kept until a reload, with
     * the chances worked out from the table where the rolls fit it ({@link LootMath#withWorkedOutChances}).
     * {@code loot} is handed in so that a test's needn't be a loaded table. Server thread only.
     */
    public static void odds(MinecraftServer server, ResourceLocation table, LootTable loot, Consumer<LootOdds> reply) {
        // Rolled with a fixed seed in the same level whoever asks, as the loot index is, so it's worked
        // out once and kept until a reload, even for a table that reads something that can change, like
        // the weather.
        LootOdds known = ODDS_CACHE.get(table);
        // Only the loaded table can be worked out or kept: a test's own table isn't in the game.
        boolean loaded = loot == LootRolls.table(server, table);
        String from = "kept in memory";
        if (known == null && loaded) {
            known = OddsStore.forPlayers(server, table);
            from = "kept on disk";
            if (known != null) {
                ODDS_CACHE.put(table, known);
            }
        }
        if (known != null) {
            JesLog.debug("Answered the odds of {} with those {}: {} rows from {} rolls", table, from, known.rows().size(), known.rolls());
            reply.accept(known);
            return;
        }
        List<Consumer<LootOdds>> waiting = ROLLING.get(table);
        if (waiting != null) {
            waiting.add(reply);
            return;
        }
        List<Consumer<LootOdds>> these = new ArrayList<>(List.of(reply));
        ROLLING.put(table, these);
        LootRolls.Roller roller = new LootRolls.Roller(LootRolls.level(server), table, loot, LootOdds.FULL_ROLLS, table.hashCode());
        rollInSlices(server, roller, ODDS_BUDGET_NANOS, () -> false, (rolled, keep) -> {
            LootOdds odds = loaded ? LootMath.withWorkedOutChances(server, rolled) : rolled;
            JesLog.debug("Answered the odds of {} with new rolls: {} rows from {} rolls{}", table, odds.rows().size(), odds.rolls(),
                    ROLLING.get(table) == these ? "" : ", from before a reload, so not kept");
            // After a /reload these are the old table's odds: still the answer to what was asked, but not kept.
            if (ROLLING.get(table) == these) {
                ROLLING.remove(table);
                if (keep) {
                    keepPlayersOdds(server, odds, loaded);
                }
            }
            these.forEach(waiter -> waiter.accept(odds));
        });
    }

    /**
     * Rolls in the time the server's ticks leave over ({@link SpareTime}), ahead of the loot index's
     * rolls as a player is waiting, so a table that's slow to roll can't hold the server up. With
     * {@code budget} of rolling used up it stops at the odds so far. The roller leaves out a roll that
     * throws and goes on, so anything thrown here is JES's own fault: the odds so far are still the
     * answer, but {@code done} is told they're not to be kept, as they stop short. Once {@code stop}
     * says so it stops at once, and {@code done} is told the same way.
     */
    static void rollInSlices(MinecraftServer server, LootRolls.Roller roller, long budget, BooleanSupplier stop,
                                     BiConsumer<LootOdds, Boolean> done) {
        SpareTime.addWaitedFor(server, new SpareTime.Job() {
            private long left = budget;

            @Override
            public boolean work(long nanos) {
                if (stop.getAsBoolean()) {
                    done.accept(roller.odds(), false);
                    return true;
                }
                long started = System.nanoTime();
                boolean finished;
                boolean broke = false;
                try {
                    finished = roller.rollFor(Math.min(nanos, left));
                } catch (RuntimeException | LinkageError | StackOverflowError e) {
                    JesLog.warnOnce("odds-roll:" + roller.odds().tableId(), "Rolling the loot table {} broke off after {} rolls, so its odds aren't kept",
                            roller.odds().tableId(), roller.odds().rolls(), e);
                    finished = true;
                    broke = true;
                }
                left -= System.nanoTime() - started;
                if (!finished && left > 0) {
                    return false;
                }
                LootOdds odds = roller.odds();
                if (!finished) {
                    JesLog.debug("{} is slow to roll, so its odds are from {} rolls", odds.tableId(), odds.rolls());
                }
                done.accept(odds, !broke);
                return true;
            }
        });
    }

    /**
     * Whether the player may be sent this big answer now, as each player is only sent so much so
     * quickly. A client that asks for more than it could be reading is the only one that's refused.
     */
    static boolean maySend(ServerPlayer player, byte[] compressed) {
        if (RequestLimits.send(player.getUUID(), compressed.length)) {
            return true;
        }
        JesLog.warnOnce("sent:" + player.getUUID(), "{} is asking for structures and lists far faster than the browser does, so some aren't being sent",
                player.getName().getString());
        return false;
    }

    static void sendBlob(ServerPlayer player, int kind, int requestId, byte[] compressed) {
        List<byte[]> parts = Blobs.split(compressed);
        int transferId = TRANSFER_IDS.incrementAndGet();
        for (int i = 0; i < parts.size(); i++) {
            FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
            new Blobs.Part(transferId, kind, requestId, i, parts.size(), parts.get(i)).write(buf);
            JesNetwork.send(player, JesNetwork.TRANSFER, buf);
        }
    }
}
