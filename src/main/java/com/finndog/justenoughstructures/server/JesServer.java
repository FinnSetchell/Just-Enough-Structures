package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Memory;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.Threads;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.loot.LootMath;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import com.finndog.justenoughstructures.loot.RemovedItems;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.overrides.StructureNameFiles;
import com.mojang.datafixers.util.Pair;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Answers client requests. ServerPackets calls these. Most run on the server thread; onUploadPart, queueLocate
 * and queueCompass are called on the thread the packet arrives on and hand work to the server thread.
 */
public final class JesServer {
    private static final int MAX_CONTAINER_SLOTS = 54;
    private static final int ODDS_ROLLS = 2000;
    /** How long one table's odds roll in all. A table some mod makes slow to roll gets fewer rolls. */
    private static final long ODDS_BUDGET_NANOS = TimeUnit.SECONDS.toNanos(3);
    private static final int CACHED_CAPTURES = 32;
    private static final int MAX_QUEUED_PER_PLAYER = 3;

    // Structure generation normally runs on worker threads, so structure code expects to run off the
    // server thread. A thread for the structures players are looking at and one for the list's
    // pictures keep a busy screen from flooding the server with work. Only one capture runs at a time
    // either way, and a picture stops for a preview that's waiting, to be made again after it.
    private static final ExecutorService PREVIEWS = Threads.single("Just Enough Structures capture");
    private static final ExecutorService PICTURES = Threads.single("Just Enough Structures pictures");
    /** Each player's newest preview, so ones they've already moved on from stop. */
    private static final Map<UUID, Integer> LATEST_PREVIEW = new ConcurrentHashMap<>();
    /** Each player's newest loot editor draft being rolled, so ones the editor has already moved on from stop. */
    private static final Map<UUID, Object> LATEST_DRAFT = new ConcurrentHashMap<>();
    private static volatile Capturer capturer = JesServer::capture;

    private static final AtomicInteger TRANSFER_IDS = new AtomicInteger();
    /** Captures already sent, newest use last, kept to {@link #CACHED_CAPTURES} and {@link #CACHE_BYTES}. */
    private static final Map<String, Ready> CAPTURE_CACHE = new LinkedHashMap<>(16, 0.75f, true);
    /** Goes up whenever the kept captures are dropped, so one started before isn't kept after. */
    private static int captureGeneration;
    /** A few big structures can be megabytes each, so the cache is limited by size as well as count. */
    private static final long CACHE_BYTES = 48L << 20;
    private static long cachedBytes;
    private static final Map<UUID, AtomicInteger> QUEUED = new ConcurrentHashMap<>();
    private static byte[] catalog;
    /** The fingerprint {@link #catalog} was sent with, which tells clients which saved pictures still match. */
    private static String catalogFingerprint;

    private static final Map<ResourceLocation, LootOdds> ODDS_CACHE = new ConcurrentHashMap<>();
    /** Odds still being rolled, with everyone waiting for each. Only touched on the server thread. */
    private static final Map<ResourceLocation, List<Consumer<LootOdds>>> ROLLING = new HashMap<>();
    private static final Set<UUID> LOCATING = ConcurrentHashMap.newKeySet();
    // Players who've opened the browser this session, so they have the mod and hear about a /reload.
    private static final Set<UUID> BROWSING = ConcurrentHashMap.newKeySet();
    private static CompassSearch compassSearch;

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
            clearCaptures();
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
     * For {@code /jes reload}: reads server.json5 again and puts it in use, as Pack tools' Rules screen
     * does when it saves it, so structures newly hidden there leave the loot index players have at once.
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
        clearCaptures();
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
        ServerConfig.start();
        BlockPatches.reloaded();
        ContainerPatches.reloaded();
        SpawnerPatches.reloaded();
        MobPatches.reloaded();
    }

    /** Drops what's cached from the current structures and loot. Called on start, after /reload and on stop. */
    public static void invalidate() {
        BlockPatches.reloaded();
        ContainerPatches.reloaded();
        SpawnerPatches.reloaded();
        MobPatches.reloaded();
        StructureNameFiles.forget();
        clearCaptures();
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

    /** Drops the captures kept to send again, along with any still being made from before. */
    private static void clearCaptures() {
        synchronized (CAPTURE_CACHE) {
            captureGeneration++;
            CAPTURE_CACHE.clear();
            cachedBytes = 0;
        }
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
        LATEST_PREVIEW.remove(id);
        LATEST_DRAFT.remove(id);
        BROWSING.remove(id);
        QUEUED.remove(id);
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
        SpareTime.clear();
        SavedPreviews.stop();
        BROWSING.clear();
        LATEST_PREVIEW.clear();
        LATEST_DRAFT.clear();
        QUEUED.clear();
        LOCATING.clear();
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
        Codecs.writeIndexProgress(buf, new Codecs.IndexProgress(done, total, failed, chestItems, firstComing));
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
                Codecs.writeFingerprint(buf, fingerprint);
                Codecs.writeCatalog(buf, entries);
                // Names go after the list, so older clients that don't read names stop before them.
                Codecs.writeNames(buf, StructureNameFiles.all());
                // Then the tags, likewise after the names.
                Codecs.writeTags(buf, structureTags(server, entries));
            }));
            catalogFingerprint = fingerprint;
        }
        BROWSING.add(player.getUUID());
        sendSettings(player, false, false);
        if (maySend(player, catalog)) {
            sendBlob(player, JesNetwork.KIND_CATALOG, 0, catalog);
        }
    }

    // ------------------------------------------------------------------ loot table editing

    private static boolean canEdit(ServerPlayer player) {
        return PackToolsAccess.allowed(player);
    }

    /** A loot table for the editor, as it is now and as the mods have it. */
    public static Codecs.TableReply tableFor(ServerPlayer player, ResourceLocation id) {
        if (!canEdit(player)) {
            return new Codecs.TableReply(null, Component.translatable("screen.justenoughstructures.override.no_permission"));
        }
        return new Codecs.TableReply(LootOverrides.view(Players.server(player).getResourceManager(), id), null);
    }

    public static void onRequestTable(ServerPlayer player, int requestId, ResourceLocation id) {
        Codecs.TableReply reply = tableFor(player, id);
        sendBlob(player, JesNetwork.KIND_TABLE, requestId, Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> Codecs.writeTable(buf, reply))));
    }

    /** Which loot tables have an override, for players who can edit them, so the browser can mark them. */
    public static void onRequestOverrides(ServerPlayer player) {
        Map<ResourceLocation, LootOverrides.Status> statuses = canEdit(player)
                ? LootOverrides.statuses(Players.server(player).getResourceManager()) : Map.of();
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        Codecs.writeOverrides(buf, statuses);
        JesNetwork.send(player, JesNetwork.OVERRIDES, buf);
    }

    /** Keeps an override whose original changed, or turns one off. */
    public static Component tableAction(ServerPlayer player, ResourceLocation id, int action) {
        if (!canEdit(player)) {
            return Component.translatable("screen.justenoughstructures.override.no_permission");
        }
        if (action == JesNetwork.ACTION_KEEP) {
            return LootOverrides.keep(Players.server(player).getResourceManager(), id);
        }
        Component reply = LootOverrides.remove(id);
        if (replyIs(reply, "override.removed")) {
            PackToolsServer.waiting(PackToolsState.tableKey(id));
        }
        return reply;
    }

    private static boolean replyIs(Component reply, String keyEnd) {
        return reply != null && reply.getContents() instanceof TranslatableContents t && t.getKey().endsWith(keyEnd);
    }

    public static void onTableAction(ServerPlayer player, int requestId, ResourceLocation id, int action) {
        sendEditReply(player, requestId, tableAction(player, id, action), null);
    }

    /** What an unsaved edit would give, or what's wrong with it. */
    public record DraftOdds(Component problem, LootOdds odds) {
    }

    /**
     * Rolls an edit that isn't saved yet, so the editor can show what it would give. The editor only
     * shows its newest, so a player's earlier draft still rolling stops there, answered as skipped.
     */
    public static void draftOdds(ServerPlayer player, ResourceLocation id, String json, Consumer<DraftOdds> reply) {
        if (!canEdit(player)) {
            reply.accept(new DraftOdds(Component.translatable("screen.justenoughstructures.override.no_permission"), null));
            return;
        }
        Component problem = LootOverrides.check(id, json);
        if (problem != null) {
            reply.accept(new DraftOdds(problem, null));
            return;
        }
        LootRolls.Roller roller = new LootRolls.Roller(LootRolls.level(Players.server(player)), id, LootOverrides.parse(json), ODDS_ROLLS, id.hashCode());
        UUID playerId = player.getUUID();
        Object draft = new Object();
        LATEST_DRAFT.put(playerId, draft);
        BooleanSupplier superseded = () -> LATEST_DRAFT.get(playerId) != draft;
        rollInSlices(Players.server(player), roller, ODDS_BUDGET_NANOS, superseded, (odds, keep) -> reply.accept(superseded.getAsBoolean()
                ? new DraftOdds(Component.translatable("screen.justenoughstructures.error.superseded"), null) : new DraftOdds(null, odds)));
    }

    /** One roll of an edit that isn't saved yet, or nothing if it can't be rolled. */
    public static List<ItemStack> draftRoll(ServerPlayer player, Codecs.DraftRoll roll) {
        int size = Math.max(1, Math.min(roll.size(), MAX_CONTAINER_SLOTS));
        if (!canEdit(player) || LootOverrides.check(roll.draft().id(), roll.draft().json()) != null) {
            return java.util.Collections.nCopies(size, ItemStack.EMPTY);
        }
        return LootRolls.fill(LootRolls.level(Players.server(player)), roll.draft().id(), LootOverrides.parse(roll.draft().json()), roll.seed(), size);
    }

    public static Component saveTable(ServerPlayer player, ResourceLocation id, String json) {
        if (!canEdit(player)) {
            return Component.translatable("screen.justenoughstructures.override.no_permission");
        }
        Component reply = LootOverrides.save(Players.server(player).getResourceManager(), id, json);
        if (replyIs(reply, "override.saved")) {
            PackToolsServer.waiting(PackToolsState.tableKey(id));
        }
        return reply;
    }

    /**
     * Points one container in a template at another loot table, after checking the container is
     * really there and the table exists. It applies from the next /reload.
     */
    public static Component patchContainer(ServerPlayer player, ResourceLocation template, BlockPos pos, ResourceLocation table) {
        if (!canEdit(player)) {
            return Component.translatable("screen.justenoughstructures.override.no_permission");
        }
        MinecraftServer server = Players.server(player);
        Optional<StructureTemplate> loaded = server.getStructureManager().get(template);
        if (loaded.isEmpty()) {
            return Component.translatable("screen.justenoughstructures.container.no_template");
        }
        StructureTemplate.StructureBlockInfo container = null;
        for (StructureTemplate.Palette palette : ((StructureTemplateAccessor) loaded.get()).justenoughstructures$palettes()) {
            for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
                if (info.pos().equals(pos) && ContainerPatches.hasTable(info)) {
                    container = info;
                }
            }
        }
        if (container == null) {
            return Component.translatable("screen.justenoughstructures.container.not_there");
        }
        if (!LootOverrides.exists(server, table)) {
            return Component.translatable("screen.justenoughstructures.container.no_table", table.toString());
        }
        if (!ServerConfig.get().containerChanges()) {
            return Component.translatable("screen.justenoughstructures.container.turned_off");
        }
        // If the spot is already patched, keep the original that patch recorded.
        ContainerPatches.Patch existing = ContainerPatches.find(template, pos);
        String original = existing != null ? existing.original() : ContainerPatches.ownTable(template, pos, ContainerPatches.tableOf(container));
        Component reply = ContainerPatches.save(new ContainerPatches.Patch(template, pos, BuiltInRegistries.BLOCK.getKey(container.state().getBlock()), original, table));
        if (replyIs(reply, "container.saved")) {
            PackToolsServer.waiting(PackToolsState.chestKey(template, pos));
        }
        return reply;
    }

    public static Component unpatchContainer(ServerPlayer player, ResourceLocation template, BlockPos pos) {
        if (!canEdit(player)) {
            return Component.translatable("screen.justenoughstructures.override.no_permission");
        }
        Component reply = ContainerPatches.remove(template, pos);
        if (replyIs(reply, "container.removed")) {
            PackToolsServer.waiting(PackToolsState.chestKey(template, pos));
        }
        return reply;
    }

    /**
     * Gives one spawner in a template another mob, or none when {@code mob} is empty, after checking
     * the spawner is really there and the mob is one a spawner can make. It applies from the next /reload.
     */
    public static Component patchSpawner(ServerPlayer player, ResourceLocation template, BlockPos pos, String mob) {
        return patchSpawner(player, template, pos, mob, null);
    }

    /**
     * The same, and makes the spawner {@code block}: a spawner or a trial spawner, or what it was in
     * its template. Null leaves it the block it's set to be now.
     */
    public static Component patchSpawner(ServerPlayer player, ResourceLocation template, BlockPos pos, String mob, ResourceLocation block) {
        if (!canEdit(player)) {
            return Component.translatable("screen.justenoughstructures.override.no_permission");
        }
        MinecraftServer server = Players.server(player);
        Optional<StructureTemplate> loaded = server.getStructureManager().get(template);
        if (loaded.isEmpty()) {
            return Component.translatable("screen.justenoughstructures.container.no_template");
        }
        StructureTemplate.StructureBlockInfo spawner = null;
        for (StructureTemplate.Palette palette : ((StructureTemplateAccessor) loaded.get()).justenoughstructures$palettes()) {
            for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
                if (info.pos().equals(pos) && SpawnerPatches.isSpawner(info)) {
                    spawner = info;
                }
            }
        }
        if (spawner == null) {
            return Component.translatable("screen.justenoughstructures.spawner.not_there");
        }
        ResourceLocation id = mob.isEmpty() ? null : ResourceLocation.tryParse(mob);
        if (!mob.isEmpty() && (id == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(id) || !SpawnerPatches.spawnable(Regs.value(BuiltInRegistries.ENTITY_TYPE, id)))) {
            return Component.translatable("screen.justenoughstructures.spawner.not_a_mob", mob);
        }
        // If the spot is already patched, keep the original that patch recorded.
        SpawnerPatches.Patch existing = SpawnerPatches.find(template, pos);
        ResourceManager resources = server.getResourceManager();
        ResourceLocation own = existing != null ? existing.block() : SpawnerPatches.ownBlock(template, pos, spawner, resources);
        ResourceLocation target = block != null ? block : existing != null ? existing.target() : own;
        if (!target.equals(own) && !SpawnerPatches.canBecome(target)) {
            return Component.translatable("screen.justenoughstructures.spawner.cant_become", target.toString());
        }
        if (!ServerConfig.get().containerChanges()) {
            return Component.translatable("screen.justenoughstructures.spawner.turned_off");
        }
        String original = existing != null ? existing.original() : SpawnerPatches.ownMob(template, pos, spawner, resources);
        int others = existing != null ? existing.others() : SpawnerPatches.ownOthers(template, pos, spawner, resources);
        Component reply = SpawnerPatches.save(new SpawnerPatches.Patch(template, pos, own, original, others, id == null ? "" : id.toString(),
                target.equals(own) ? null : target));
        if (replyIs(reply, "spawner.saved")) {
            PackToolsServer.waiting(PackToolsState.spawnerKey(template, pos));
        }
        return reply;
    }

    public static Component unpatchSpawner(ServerPlayer player, ResourceLocation template, BlockPos pos) {
        if (!canEdit(player)) {
            return Component.translatable("screen.justenoughstructures.override.no_permission");
        }
        Component reply = SpawnerPatches.remove(template, pos);
        if (replyIs(reply, "spawner.removed")) {
            PackToolsServer.waiting(PackToolsState.spawnerKey(template, pos));
        }
        return reply;
    }

    // ------------------------------------------------------------------ Pack tools

    /** Everything Pack tools shows, for a player allowed to use it. */
    public static void onRequestTools(ServerPlayer player) {
        if (!canEdit(player)) {
            return;
        }
        PackToolsState state = PackToolsServer.state(Players.server(player));
        sendBlob(player, JesNetwork.KIND_TOOLS, 0, Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> Codecs.writeTools(buf, state))));
    }

    public static void onSaveRules(ServerPlayer player, int requestId, ServerConfig.Settings settings) {
        Component reply = canEdit(player) ? PackToolsServer.saveRules(Players.server(player), settings)
                : Component.translatable("screen.justenoughstructures.override.no_permission");
        sendEditReply(player, requestId, reply, null);
    }

    public static void onSaveStructure(ServerPlayer player, int requestId, ResourceLocation id, String notes, boolean secret) {
        Component reply = canEdit(player) ? PackToolsServer.saveStructure(Players.server(player), id, notes, secret)
                : Component.translatable("screen.justenoughstructures.override.no_permission");
        sendEditReply(player, requestId, reply, null);
    }

    public static void onSaveName(ServerPlayer player, int requestId, ResourceLocation id, String language, String name) {
        Component reply = canEdit(player) ? PackToolsServer.saveName(Players.server(player), id, language, name)
                : Component.translatable("screen.justenoughstructures.override.no_permission");
        sendEditReply(player, requestId, reply, null);
    }

    public static void onReload(ServerPlayer player, int requestId) {
        Component reply = canEdit(player) ? PackToolsServer.reload(Players.server(player))
                : Component.translatable("screen.justenoughstructures.override.no_permission");
        sendEditReply(player, requestId, reply, null);
    }

    public static void onContainerAction(ServerPlayer player, int requestId, ResourceLocation template, BlockPos pos, ResourceLocation table) {
        Component reply = table == null ? unpatchContainer(player, template, pos) : patchContainer(player, template, pos, table);
        sendEditReply(player, requestId, reply, null);
    }

    public static void onSpawnerAction(ServerPlayer player, int requestId, ResourceLocation template, BlockPos pos, String mob, ResourceLocation block) {
        Component reply = mob == null ? unpatchSpawner(player, template, pos) : patchSpawner(player, template, pos, mob, block);
        sendEditReply(player, requestId, reply, null);
    }

    /**
     * A part of an upload. Once it's all in, it's dealt with on the server thread. Every upload is a
     * Pack tools edit, so one from a player who can't use Pack tools is turned down before anything
     * is unpacked, and unpacking stops well short of filling the memory.
     */
    public static void onUploadPart(MinecraftServer server, ServerPlayer player, Blobs.Part part) {
        Uploads.Done done = Uploads.accept(player.getUUID(), part);
        if (done == null) {
            return;
        }
        server.execute(() -> {
            if (!canEdit(player)) {
                JesLog.warnOnce("upload-refused:" + player.getUUID(), "Ignoring an upload from {}, who can't use Pack tools", player.getName().getString());
                if (done.kind() == JesNetwork.KIND_DRAFT_ROLL) {
                    FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
                    buf.writeVarInt(done.requestId());
                    Codecs.writeItems(buf, List.of());
                    JesNetwork.send(player, JesNetwork.LOOT, buf);
                } else {
                    sendEditReply(player, done.requestId(), Component.translatable("screen.justenoughstructures.override.no_permission"), null);
                }
                return;
            }
            if (done.kind() == JesNetwork.KIND_DRAFT_ROLL) {
                Codecs.DraftRoll roll;
                try {
                    roll = Codecs.readDraftRoll(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(done.bytes(), Uploads.MOST_UNPACKED)));
                } catch (RuntimeException e) {
                    JesLog.warnOnce("upload:" + player.getUUID(), "Ignoring an upload from {} that didn't read: {}", player.getName().getString(), e.getMessage());
                    return;
                }
                FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
                buf.writeVarInt(done.requestId());
                Codecs.writeItems(buf, draftRoll(player, roll));
                JesNetwork.send(player, JesNetwork.LOOT, buf);
                return;
            }
            Codecs.Draft draft;
            try {
                draft = Codecs.readDraft(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(done.bytes(), Uploads.MOST_UNPACKED)));
            } catch (RuntimeException e) {
                JesLog.warnOnce("upload:" + player.getUUID(), "Ignoring an upload from {} that didn't read: {}", player.getName().getString(), e.getMessage());
                return;
            }
            if (done.kind() == JesNetwork.KIND_DRAFT) {
                draftOdds(player, draft.id(), draft.json(), result -> sendEditReply(player, done.requestId(), result.problem(), result.odds()));
            } else if (done.kind() == JesNetwork.KIND_SAVE) {
                sendEditReply(player, done.requestId(), saveTable(player, draft.id(), draft.json()), null);
            }
        });
    }

    private static void sendEditReply(ServerPlayer player, int requestId, Component message, LootOdds odds) {
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        Codecs.writeEditReply(buf, new Codecs.EditReply(requestId, message, odds));
        JesNetwork.send(player, JesNetwork.EDIT_REPLY, buf);
    }

    /** Set by the loader when a structure compass mod is installed. */
    public static void setCompassSearch(CompassSearch search) {
        compassSearch = search;
    }

    /** The current compass search, so a test can restore it after replacing it. */
    public static CompassSearch compassSearch() {
        return compassSearch;
    }

    /**
     * Who can locate and teleport, and whether this player can use Pack tools, so the browser only
     * offers what the server will allow. {@code reloaded} drops everything the client has from before
     * a /reload; {@code structuresChanged} only the list of structures.
     */
    private static void sendSettings(ServerPlayer player, boolean reloaded, boolean structuresChanged) {
        ServerConfig.Settings settings = ServerConfig.get();
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        Codecs.writeBrowserSettings(buf, new Codecs.BrowserSettings(settings.locatePermission(), settings.teleportPermission(), reloaded,
                compassSearch != null, PackToolsAccess.allowed(player), structuresChanged));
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

    /** Whether players are kept from seeing where this structure's loot is, by its datapack file or the server settings. */
    public static boolean hidesLootLocations(ResourceLocation structure) {
        return !ServerConfig.get().showLootLocations() || StructureInfo.forStructure(structure).hideLootLocations();
    }

    /** A capture as players get it: without where its loot is, when that's hidden. */
    public static CaptureResult forPlayers(ResourceLocation structure, CaptureResult result) {
        return hidesLootLocations(structure) ? result.withoutLoot() : result;
    }

    /**
     * {@code kept} is the {@link Blobs#hash} of the first view the player's game kept from before, or 0, so
     * it's only sent again if it's changed.
     */
    public static void onRequestCapture(ServerPlayer player, int requestId, ResourceLocation structure, long seed, boolean preview, long kept) {
        MinecraftServer server = Players.server(player);
        if (ServerConfig.hides(structure)) {
            CaptureResult hidden = CaptureResult.failure(Component.translatable("screen.justenoughstructures.error.hidden"), List.of(), 0);
            sendBlob(player, JesNetwork.KIND_CAPTURE, requestId,
                    Codecs.packCapture(player.level().registryAccess(), structure, seed, hidden));
            return;
        }
        String key = cacheKey(structure, seed, !preview);
        Ready cached;
        synchronized (CAPTURE_CACHE) {
            cached = CAPTURE_CACHE.get(key);
        }
        if (cached != null) {
            sendCapture(player, requestId, structure, seed, cached, kept);
            return;
        }

        // Only the list's pictures count towards a player's limit: the preview they're looking at is
        // never turned away, and a newer one replaces any they haven't been shown yet.
        AtomicInteger queued = QUEUED.computeIfAbsent(player.getUUID(), id -> new AtomicInteger());
        if (!preview && queued.incrementAndGet() > MAX_QUEUED_PER_PLAYER) {
            queued.decrementAndGet();
            CaptureResult busy = CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.too_many"), List.of(), 0);
            sendBlob(player, JesNetwork.KIND_CAPTURE, requestId,
                    Codecs.packCapture(player.level().registryAccess(), structure, seed, busy));
            return;
        }

        UUID playerId = player.getUUID();
        if (preview) {
            LATEST_PREVIEW.put(playerId, requestId);
        }
        int generation;
        synchronized (CAPTURE_CACHE) {
            generation = captureGeneration;
        }
        // A preview stops once its player has moved on to another or left, a picture once its player
        // has left, and both when the world closes, instead of holding on to the old world.
        BooleanSupplier unwanted = preview
                ? () -> !server.isRunning() || !Integer.valueOf(requestId).equals(LATEST_PREVIEW.get(playerId))
                : () -> !server.isRunning() || !BROWSING.contains(playerId);
        // A first view is usually saved already. It's read on a separate thread, so it never waits
        // behind a structure someone else is having made.
        Path saved = seed == StructureCapture.defaultSeed(structure) ? SavedPreviews.current() : null;
        Runnable build = () -> make(server, player, playerId, requestId, structure, seed, preview, key, generation, unwanted, queued, saved, kept);
        if (saved == null) {
            build.run();
            return;
        }
        SavedPreviews.load(saved, structure, !preview, payload -> {
            if (payload == null) {
                build.run();
                return;
            }
            if (!preview) {
                queued.decrementAndGet();
            }
            Ready ready = Ready.of(payload);
            cache(key, ready, generation);
            server.execute(() -> {
                ServerPlayer target = server.getPlayerList().getPlayer(playerId);
                if (target != null) {
                    sendCapture(target, requestId, structure, seed, ready, kept);
                }
            });
        });
    }

    /** What makes the capture a player asked for: a preview, or a picture nobody is waiting on. */
    public interface Capturer {
        CaptureResult capture(MinecraftServer server, ResourceLocation structure, long seed, boolean preview, BooleanSupplier unwanted);
    }

    private static CaptureResult capture(MinecraftServer server, ResourceLocation structure, long seed, boolean preview, BooleanSupplier unwanted) {
        return preview ? StructureCapture.capture(server, structure, seed, unwanted) : StructureCapture.captureInBackground(server, structure, seed, unwanted);
    }

    public static Capturer capturer() {
        return capturer;
    }

    /** Swaps what makes captures, which a test does for one that fails as another mod's structure can. */
    public static void setCapturer(Capturer to) {
        capturer = to;
    }

    /** Has a capture made on the thread for previews or the one for the list's pictures, and sends it. */
    private static void make(MinecraftServer server, ServerPlayer player, UUID playerId, int requestId, ResourceLocation structure, long seed,
                             boolean preview, String key, int generation, BooleanSupplier unwanted, AtomicInteger queued, Path saved, long kept) {
        (preview ? PREVIEWS : PICTURES).execute(() -> {
            Ready payload;
            try {
                CaptureResult result;
                if (unwanted.getAsBoolean()) {
                    result = null;
                } else if (Memory.low()) {
                    result = CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.low_memory"), List.of(), 0);
                } else {
                    result = capturer.capture(server, structure, seed, preview, unwanted);
                }
                // Nobody wants it any more. Only a player who's moved on to another preview is still
                // there to be told.
                CaptureResult reply = result != null ? result
                        : CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.superseded"), List.of(), 0);
                if (reply.succeeded()) {
                    // A first view is made into both the preview and the list picture, whichever was asked for.
                    boolean first = seed == StructureCapture.defaultSeed(structure);
                    Ready full = preview || first ? Ready.of(SavedPreviews.payloadOf(server, structure, seed, reply)) : null;
                    Ready picture = !preview || first ? Ready.of(SavedPreviews.pictureOf(server, structure, seed, reply)) : null;
                    if (full != null) {
                        cache(cacheKey(structure, seed, false), full, generation);
                    }
                    if (picture != null) {
                        cache(cacheKey(structure, seed, true), picture, generation);
                    }
                    // Not into a folder that's no longer in use, as what's sent may have changed meanwhile.
                    if (saved != null && first && saved.equals(SavedPreviews.current())) {
                        SavedPreviews.save(saved, structure, false, full.payload());
                        SavedPreviews.save(saved, structure, true, picture.payload());
                    }
                    payload = preview ? full : picture;
                } else {
                    payload = Ready.of(Codecs.packCapture(player.level().registryAccess(), structure, seed, reply));
                }
            } catch (OutOfMemoryError e) {
                // Everything the capture held is garbage once this returns, so the server can carry on.
                JustEnoughStructures.LOGGER.error("Ran out of memory previewing {}; it's too big for this server's memory", structure);
                CaptureResult failed = CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.out_of_memory"), List.of(), 0);
                payload = Ready.of(Codecs.packCapture(player.level().registryAccess(), structure, seed, failed));
            } catch (Throwable e) {
                // Catch everything, including other mods' errors. Otherwise the player would never get
                // an answer, and would see "Generating" forever.
                JesLog.errorOnce("preview:" + structure, "Previewing {} failed", structure, e);
                CaptureResult failed = CaptureResult.failure(Component.translatable("screen.justenoughstructures.error.went_wrong", String.valueOf(e)), List.of(), 0);
                payload = Ready.of(Codecs.packCapture(player.level().registryAccess(), structure, seed, failed));
            } finally {
                if (!preview) {
                    queued.decrementAndGet();
                }
            }
            Ready done = payload;
            server.execute(() -> {
                ServerPlayer target = server.getPlayerList().getPlayer(playerId);
                if (target == null) {
                    return;
                }
                if (done.hash() == kept) {
                    sendBlob(target, JesNetwork.KIND_SAME, requestId, new byte[0]);
                } else {
                    sendBlob(target, JesNetwork.KIND_CAPTURE, requestId, done.payload());
                }
            });
        });
    }

    /** What a capture is kept under in memory: its structure and seed, and whether it's the version for a list picture. */
    private static String cacheKey(ResourceLocation structure, long seed, boolean picture) {
        return structure + "@" + seed + (picture ? "#picture" : "");
    }

    /**
     * A capture ready to send, with its {@link Blobs#hash} to tell whether a player's game kept the
     * same one. Computed once, off the server thread, as a big structure takes a few milliseconds.
     */
    private record Ready(byte[] payload, long hash) {
        static Ready of(byte[] payload) {
            return new Ready(payload, Blobs.hash(payload));
        }
    }

    /**
     * Sends a capture that's ready, unless the player's game kept the same one from before, which it's
     * told to use instead, or the player is asking for them far faster than the browser does.
     */
    private static void sendCapture(ServerPlayer player, int requestId, ResourceLocation structure, long seed, Ready ready, long kept) {
        if (ready.hash() == kept) {
            sendBlob(player, JesNetwork.KIND_SAME, requestId, new byte[0]);
        } else if (maySend(player, ready.payload())) {
            sendBlob(player, JesNetwork.KIND_CAPTURE, requestId, ready.payload());
        } else {
            CaptureResult busy = CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.too_many"), List.of(), 0);
            sendBlob(player, JesNetwork.KIND_CAPTURE, requestId,
                    Codecs.packCapture(player.level().registryAccess(), structure, seed, busy));
        }
    }

    /**
     * Keeps a capture to send again, dropping the least recently sent ones once there are too many
     * or they take too much room. One bigger than the whole limit isn't kept, nor one started before
     * the kept ones were last dropped, as it may be from before a /reload.
     */
    private static void cache(String key, Ready ready, int generation) {
        if (ready.payload().length > CACHE_BYTES) {
            return;
        }
        synchronized (CAPTURE_CACHE) {
            if (generation != captureGeneration) {
                return;
            }
            Ready old = CAPTURE_CACHE.put(key, ready);
            cachedBytes += ready.payload().length - (old == null ? 0 : old.payload().length);
            Iterator<Map.Entry<String, Ready>> eldest = CAPTURE_CACHE.entrySet().iterator();
            while ((cachedBytes > CACHE_BYTES || CAPTURE_CACHE.size() > CACHED_CAPTURES) && eldest.hasNext()) {
                Map.Entry<String, Ready> entry = eldest.next();
                if (entry.getKey().equals(key)) {
                    break;
                }
                cachedBytes -= entry.getValue().payload().length;
                eldest.remove();
            }
        }
    }

    public static void onRequestLoot(ServerPlayer player, int requestId, ResourceLocation table, long seed, int size) {
        answerLoot(player, requestId, table, LootRolls.table(Players.server(player), table), seed, size);
    }

    /** Answers with a roll of {@code loot}, which is handed in so that a test's needn't be a loaded table. */
    public static void answerLoot(ServerPlayer player, int requestId, ResourceLocation table, LootTable loot, long seed, int size) {
        List<ItemStack> items = LootRolls.fill(LootRolls.level(Players.server(player)), table, loot, seed, Math.max(1, Math.min(size, MAX_CONTAINER_SLOTS)));
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        buf.writeVarInt(requestId);
        Codecs.writeItems(buf, items);
        JesNetwork.send(player, JesNetwork.LOOT, buf);
    }

    public static void onRequestOdds(ServerPlayer player, int requestId, ResourceLocation table) {
        Consumer<LootOdds> reply = odds -> {
            FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
            buf.writeVarInt(requestId);
            Codecs.writeOdds(buf, odds);
            JesNetwork.send(player, JesNetwork.ODDS, buf);
        };
        MinecraftServer server = Players.server(player);
        // Only tables that exist are kept, so made-up names from a client can't fill the cache. One
        // that doesn't exist would only ever roll nothing, so that's the answer, without rolling it.
        if (!LootOverrides.exists(server, table)) {
            reply.accept(new LootOdds(table, ODDS_ROLLS, ODDS_ROLLS, List.of()));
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
        LootRolls.Roller roller = new LootRolls.Roller(LootRolls.level(server), table, loot, ODDS_ROLLS, table.hashCode());
        rollInSlices(server, roller, ODDS_BUDGET_NANOS, () -> false, (rolled, keep) -> {
            LootOdds odds = loaded ? LootMath.withWorkedOutChances(server, rolled) : rolled;
            JesLog.debug("Answered the odds of {} with new rolls: {} rows from {} rolls{}", table, odds.rows().size(), odds.rolls(),
                    ROLLING.get(table) == these ? "" : ", from before a reload, so not kept");
            // After a /reload these are the old table's odds: still the answer to what was asked, but not kept.
            if (ROLLING.get(table) == these) {
                ROLLING.remove(table);
                if (keep) {
                    ODDS_CACHE.put(table, odds);
                    if (loaded) {
                        OddsStore.keep(server, odds, true);
                    }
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
    private static void rollInSlices(MinecraftServer server, LootRolls.Roller roller, long budget, BooleanSupplier stop,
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

    private static final String[] DIRECTIONS = {"north", "north_east", "east", "south_east", "south", "south_west", "west", "north_west"};

    /** How long a player below operator level waits between locates, as each is a full structure search. */
    private static final long LOCATE_COOLDOWN_MILLIS = 10_000L;
    /** The permission level operators have, who aren't kept waiting. */
    private static final int OPERATOR_LEVEL = 2;
    /** When each player below operator level last started a locate, while they still have to wait. Server thread only. */
    private static final Map<UUID, Long> LAST_LOCATE = new HashMap<>();

    /**
     * Queues a locate on the server thread, unless this player already has one waiting: each is a
     * full structure search, so repeated clicks mustn't pile them up. A player below operator level
     * also waits {@link #LOCATE_COOLDOWN_MILLIS} between them, so locating can't be used to slow the
     * server down.
     */
    public static void queueLocate(MinecraftServer server, ServerPlayer player, int requestId, ResourceLocation id, boolean teleport) {
        UUID uuid = player.getUUID();
        if (!LOCATING.add(uuid)) {
            FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
            Codecs.writeLocateReply(buf, new Codecs.LocateReply(requestId, Component.translatable("screen.justenoughstructures.locate_busy")));
            JesNetwork.send(player, JesNetwork.LOCATE, buf);
            return;
        }
        server.execute(() -> {
            try {
                Component wait = locateCooldown(player);
                if (wait != null) {
                    FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
                    Codecs.writeLocateReply(buf, new Codecs.LocateReply(requestId, wait));
                    JesNetwork.send(player, JesNetwork.LOCATE, buf);
                    return;
                }
                onRequestLocate(player, requestId, id, teleport);
            } finally {
                LOCATING.remove(uuid);
            }
        });
    }

    /**
     * What to tell a player below operator level who located less than {@link #LOCATE_COOLDOWN_MILLIS}
     * ago, or null when they can locate now, which starts their wait again. Players who can't locate
     * at all aren't counted, so they're told that instead. Server thread only.
     */
    private static Component locateCooldown(ServerPlayer player) {
        if (Players.hasPermission(player, OPERATOR_LEVEL) || !Players.hasPermission(player, ServerConfig.get().locatePermission())) {
            return null;
        }
        long now = Util.getMillis();
        // Waits that are over are dropped, so players who have left aren't kept.
        LAST_LOCATE.values().removeIf(started -> now - started >= LOCATE_COOLDOWN_MILLIS);
        Long last = LAST_LOCATE.get(player.getUUID());
        if (last != null && now - last < LOCATE_COOLDOWN_MILLIS) {
            long seconds = (LOCATE_COOLDOWN_MILLIS - (now - last) + 999) / 1000;
            // Newer than 1.2.0, whose players can join: their lang file hasn't the line, so it comes along.
            return Component.translatableWithFallback("screen.justenoughstructures.locate_cooldown", "You can find another structure in %s s", seconds);
        }
        LAST_LOCATE.put(player.getUUID(), now);
        return null;
    }

    /** Whether the player's wait between locates is kept. Test hook. */
    public static boolean keepsLocateWait(ServerPlayer player) {
        return LAST_LOCATE.containsKey(player.getUUID());
    }

    /** Moves the start of the player's wait between locates back by {@code millis}, as if it began that much earlier. Test hook. */
    public static void backdateLocateWait(ServerPlayer player, long millis) {
        LAST_LOCATE.computeIfPresent(player.getUUID(), (uuid, started) -> started - millis);
    }

    /** Forgets when players last located, so a test starts with none waiting. */
    public static void forgetLocateTimes() {
        LAST_LOCATE.clear();
    }

    /** Sets the player's compass searching for a structure, on the server thread, and answers like a locate. */
    public static void queueCompass(MinecraftServer server, ServerPlayer player, int requestId, ResourceLocation id) {
        server.execute(() -> {
            FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
            Codecs.writeLocateReply(buf, new Codecs.LocateReply(requestId, compassFor(player, id)));
            JesNetwork.send(player, JesNetwork.LOCATE, buf);
        });
    }

    /** What to tell the player after trying to set their compass searching. */
    public static Component compassFor(ServerPlayer player, ResourceLocation id) {
        if (compassSearch == null) {
            return Component.translatable("screen.justenoughstructures.compass_unsupported");
        }
        if (ServerConfig.hides(id)) {
            return Component.translatable("screen.justenoughstructures.locate_hidden");
        }
        try {
            return compassSearch.search(player, id);
        } catch (LinkageError e) {
            // A compass build that's missing something the search calls. Turn the search off instead
            // of letting the error stop the server.
            JesLog.warnOnce("compass-linkage", "Explorer's Compass is missing something the browser calls, so it won't set the compass searching any more: {}",
                    e.toString());
            compassSearch = null;
            return Component.translatable("screen.justenoughstructures.compass_unsupported");
        }
    }

    public static void onRequestLocate(ServerPlayer player, int requestId, ResourceLocation id, boolean teleport) {
        Component reply = locateFor(player, id, teleport);
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        Codecs.writeLocateReply(buf, new Codecs.LocateReply(requestId, reply));
        JesNetwork.send(player, JesNetwork.LOCATE, buf);
    }

    /**
     * Finds the nearest structure of this kind, like /locate, and with {@code teleport} takes the
     * player there, like /tp. It looks in the player's dimension, or for one that can't generate
     * there, in the dimension where it does, from where a portal would take them, and teleports them
     * across. Each needs the permission level the server settings give it; a player who can locate
     * but not teleport just gets told where it is. Returns what to tell the player. Runs on the
     * server thread because structure lookups load chunk data.
     */
    public static Component locateFor(ServerPlayer player, ResourceLocation id, boolean teleport) {
        ServerConfig.Settings settings = ServerConfig.get();
        if (!Players.hasPermission(player, settings.locatePermission())) {
            return Component.translatable("screen.justenoughstructures.locate_no_permission");
        }
        if (settings.hides(id)) {
            return Component.translatable("screen.justenoughstructures.locate_hidden");
        }
        ServerLevel level = Players.level(player);
        BlockPos from = player.blockPosition();
        ServerLevel searched = searchedIn(level, id);
        ServerLevel elsewhere = searched != null && searched != level ? searched : null;
        if (elsewhere != null) {
            double scale = DimensionType.getTeleportationScale(level.dimensionType(), elsewhere.dimensionType());
            from = BlockPos.containing(from.getX() * scale, from.getY(), from.getZ() * scale);
            level = elsewhere;
        }
        Located found = find(level, from, id, elsewhere == null ? null : dimensionName(elsewhere));
        if (!teleport || !Players.hasPermission(player, settings.teleportPermission()) || found.pos() == null) {
            return found.message();
        }
        Optional<BlockPos> spot = standingSpot(level, found.pos().getX(), found.pos().getZ());
        if (spot.isEmpty()) {
            return Component.translatable("screen.justenoughstructures.locate_no_ground", found.pos().getX(), found.pos().getZ());
        }
        BlockPos to = spot.get();
        Players.teleport(player, level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
        return elsewhere == null ? Component.translatable("screen.justenoughstructures.locate_teleported", to.getX(), to.getY(), to.getZ())
                : Component.translatable("screen.justenoughstructures.locate_teleported_to", dimensionName(elsewhere), to.getX(), to.getY(), to.getZ());
    }

    /** Whether this structure can generate in this dimension at all. */
    private static boolean canGenerate(ServerLevel level, ResourceLocation id) {
        Optional<Holder.Reference<Structure>> holder = Regs.holder(level.registryAccess().registryOrThrow(Registries.STRUCTURE),
                ResourceKey.create(Registries.STRUCTURE, id));
        return holder.isPresent() && !level.getChunkSource().getGeneratorState().getPlacementsForStructure(holder.get()).isEmpty();
    }

    /**
     * The dimension a structure is looked for in from {@code level}: that one if it can generate
     * there, otherwise the first where it can, the Overworld, the Nether and the End first, or null
     * if it can't generate anywhere.
     */
    public static ServerLevel searchedIn(ServerLevel level, ResourceLocation id) {
        if (canGenerate(level, id)) {
            return level;
        }
        for (ServerLevel other : level.getServer().getAllLevels()) {
            if (canGenerate(other, id)) {
                return other;
            }
        }
        return null;
    }

    /** "The End", or for a mod's dimension, its name if the mod gives one, otherwise its id tidied up. */
    private static Component dimensionName(ServerLevel level) {
        ResourceLocation id = Ids.of(level.dimension());
        String vanilla = switch (id.toString()) {
            case "minecraft:overworld" -> "overworld";
            case "minecraft:the_nether" -> "nether";
            case "minecraft:the_end" -> "end";
            default -> null;
        };
        return vanilla != null ? Component.translatable("screen.justenoughstructures.dimension." + vanilla)
                : Component.translatableWithFallback("dimension." + id.getNamespace() + "." + id.getPath().replace('/', '.'), Ids.pretty(id.getPath()));
    }

    /** Where a locate ended up, or a null position and the reason why not. */
    private record Located(BlockPos pos, Component message) {
    }

    /** The nearest structure of this kind to {@code from}, as a sentence for the player. */
    public static Component locate(ServerLevel level, BlockPos from, ResourceLocation id) {
        return find(level, from, id, null).message();
    }

    /** {@code elsewhere} names the dimension searched when it isn't the player's dimension, to say where it is. */
    private static Located find(ServerLevel level, BlockPos from, ResourceLocation id, Component elsewhere) {
        Optional<Holder.Reference<Structure>> holder = Regs.holder(level.registryAccess().registryOrThrow(Registries.STRUCTURE),
                ResourceKey.create(Registries.STRUCTURE, id));
        // Searching for something that can't generate here makes the game generate chunk after
        // chunk looking for it, which can stall the server for minutes, so rule that out first.
        //? if >=26.1 {
        /*boolean structures = level.getServer().getWorldGenSettings().options().generateStructures();
        *///?} else {
        boolean structures = level.getServer().getWorldData().worldGenOptions().generateStructures();
        //?}
        if (!structures) {
            return new Located(null, Component.translatable("screen.justenoughstructures.locate_structures_off"));
        }
        if (holder.isEmpty() || level.getChunkSource().getGeneratorState().getPlacementsForStructure(holder.get()).isEmpty()) {
            return new Located(null, Component.translatable("screen.justenoughstructures.locate_wrong_dimension"));
        }
        Pair<BlockPos, Holder<Structure>> found = level.getChunkSource().getGenerator()
                .findNearestMapStructure(level, HolderSet.direct(holder.get()), from, 100, false);
        if (found == null) {
            return new Located(null, Component.translatable("screen.justenoughstructures.locate_none"));
        }
        BlockPos at = found.getFirst();
        int dx = at.getX() - from.getX();
        int dz = at.getZ() - from.getZ();
        double angle = Math.toDegrees(Math.atan2(dx, -dz));
        String direction = DIRECTIONS[Math.floorMod((int) Math.round(angle / 45.0), 8)];
        String distance = String.format(Locale.ROOT, "%,d", (int) Math.sqrt((double) dx * dx + (double) dz * dz));
        Component way = Component.translatable("screen.justenoughstructures.direction." + direction);
        return new Located(at, elsewhere == null ? Component.translatable("screen.justenoughstructures.locate_found", distance, way, at.getX(), at.getZ())
                : Component.translatable("screen.justenoughstructures.locate_found_in", elsewhere, distance, way, at.getX(), at.getZ()));
    }

    /**
     * Somewhere safe to stand at this x and z: on the top block (water counts), or in
     * a dimension with a roof like the Nether, on the highest floor beneath it. Empty if there's
     * only lava or nothing at all, like over the End's void. Loads or generates the chunk, as /tp would.
     */
    public static Optional<BlockPos> standingSpot(ServerLevel level, int x, int z) {
        level.getChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        int bottom = Levels.minY(level);
        if (!level.dimensionType().hasCeiling()) {
            BlockPos feet = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
            boolean safe = feet.getY() > bottom && !level.getFluidState(feet.below()).is(FluidTags.LAVA);
            return safe ? Optional.of(feet) : Optional.empty();
        }
        int top = bottom + level.dimensionType().logicalHeight() - 1;
        for (int y = top - 2; y > bottom; y--) {
            BlockPos feet = new BlockPos(x, y, z);
            if (solid(level, feet.below()) && open(level, feet) && open(level, feet.above())) {
                return Optional.of(feet);
            }
        }
        return Optional.empty();
    }

    private static boolean solid(ServerLevel level, BlockPos pos) {
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        return !solid(level, pos) && !level.getFluidState(pos).is(FluidTags.LAVA);
    }

    /**
     * Whether the player may be sent this big answer now, as each player is only sent so much so
     * quickly. A client that asks for more than it could be reading is the only one that's refused.
     */
    private static boolean maySend(ServerPlayer player, byte[] compressed) {
        if (RequestLimits.send(player.getUUID(), compressed.length)) {
            return true;
        }
        JesLog.warnOnce("sent:" + player.getUUID(), "{} is asking for structures and lists far faster than the browser does, so some aren't being sent",
                player.getName().getString());
        return false;
    }

    private static void sendBlob(ServerPlayer player, int kind, int requestId, byte[] compressed) {
        List<byte[]> parts = Blobs.split(compressed);
        int transferId = TRANSFER_IDS.incrementAndGet();
        for (int i = 0; i < parts.size(); i++) {
            FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
            new Blobs.Part(transferId, kind, requestId, i, parts.size(), parts.get(i)).write(buf);
            JesNetwork.send(player, JesNetwork.TRANSFER, buf);
        }
    }
}
