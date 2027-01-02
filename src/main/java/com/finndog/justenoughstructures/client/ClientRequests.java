package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.client.render.EditBar;
import com.finndog.justenoughstructures.client.render.EditOutlines;
import com.finndog.justenoughstructures.client.screen.ChangesScreen;
import com.finndog.justenoughstructures.client.screen.Nav;
import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.CatalogCodecs;
import com.finndog.justenoughstructures.network.EditCodecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.network.Requests;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Client side of the protocol: the connection to the server, and the structure list, loot, odds and
 * locates the browser asks for. The loot index is {@link ClientIndex}, structures {@link Captures}
 * and Pack tools {@link PackToolsRequests}, which send through this. Requests return futures that
 * complete when the reply arrives. Runs on the client thread unless a method says otherwise, and every
 * future completes on it.
 */
public final class ClientRequests {
    private static ClientSender sender;
    private static int nextRequestId = 1;
    private static CompletableFuture<List<StructureCatalog.Entry>> catalog;
    /** Each structure tag with the listed structures in it, from the last list. Null when the server sent none. */
    private static Map<ResourceLocation, List<ResourceLocation>> structureTags;
    private static int reloads;
    private static final Map<Integer, CompletableFuture<List<ItemStack>>> LOOT = new HashMap<>();
    private static final Map<Integer, CompletableFuture<LootOdds>> ODDS = new HashMap<>();
    private static final Map<ResourceLocation, CompletableFuture<LootOdds>> ODDS_BY_TABLE = new HashMap<>();
    private static final ArrayDeque<Map.Entry<ResourceLocation, CompletableFuture<LootOdds>>> ODDS_WAITING = new ArrayDeque<>();
    private static final int ODDS_IN_FLIGHT = 2;
    private static final Map<Integer, CompletableFuture<Component>> LOCATES = new HashMap<>();
    private static final Map<Integer, Transfer> TRANSFERS = new HashMap<>();
    private static final List<Runnable> RESET_LISTENERS = new ArrayList<>();
    // Permission levels the server requires to locate and teleport. Until it says, those of /locate and /tp.
    private static int locatePermission = 2;
    private static int teleportPermission = 2;
    private static boolean compassSearch;
    private static int structureChanges;

    private ClientRequests() {
    }

    public static void setSender(ClientSender clientSender) {
        sender = clientSender;
    }

    /** False when the server doesn't run JES, or runs a version with another protocol. */
    public static boolean serverSupported() {
        return sender != null && sender.canSend(JesNetwork.REQUEST_CATALOG);
    }

    /** True when the server runs JES, but with a different protocol version. */
    public static boolean serverOnOtherVersion() {
        return sender != null && !serverSupported() && sender.sendable().stream().anyMatch(JesNetwork::isJesChannel);
    }

    /** The connection what's kept here is for, or null after a reset. Client thread only. */
    private static ClientPacketListener keptFor;
    /** Whether the loaders' disconnect hooks are kept from JES, as another mod's failing listener can. Test hook. */
    private static volatile boolean missDisconnects;

    /** Keeps the loaders' disconnect hooks from JES, or lets them through again. Test hook. */
    public static void missDisconnects(boolean miss) {
        missDisconnects = miss;
    }

    /** Whether the client tick's check of the connection is left out, so only the hook can reset. Test hook. */
    private static volatile boolean missConnectionChanges;

    /** Leaves out the client tick's check of the connection, or puts it back. Test hook. */
    public static void missConnectionChanges(boolean miss) {
        missConnectionChanges = miss;
    }

    // Set when a server is left off the client's thread, and acted on by the next client tick.
    private static volatile boolean leftServer;

    /**
     * The loaders' hook for leaving a server, on any thread. On Fabric it comes on the connection's own
     * thread, and a task queued from there for the client's thread can be dropped by the game as it
     * clears the world, so the next client tick forgets what was kept instead.
     */
    public static void disconnected() {
        if (missDisconnects) {
            return;
        }
        if (Minecraft.getInstance().isSameThread()) {
            reset();
        } else {
            leftServer = true;
        }
    }

    /** Forgets everything tied to the current connection. */
    public static void reset() {
        keptFor = null;
        catalog = null;
        structureTags = null;
        StructureNames.useGiven(null);
        Captures.reset();
        cancelAll(LOOT);
        cancelAll(ODDS);
        ODDS_WAITING.forEach(e -> e.getValue().cancel(false));
        ODDS_WAITING.clear();
        ODDS_BY_TABLE.clear();
        cancelAll(LOCATES);
        TRANSFERS.clear();
        Thumbnails.clear();
        KeptPreviews.use(null, false);
        Nav.forget();
        ClientIndex.reset();
        locatePermission = 2;
        teleportPermission = 2;
        compassSearch = false;
        PackToolsRequests.reset();
        // What the server sends as a player stops editing, so the edit dimension's level isn't kept after leaving.
        Minecraft minecraft = Minecraft.getInstance();
        EditOutlines.set(minecraft, List.of());
        EditOutlines.setVoids(minecraft, Messages.EditVoids.NONE);
        EditBar.set(minecraft, Messages.EditBar.NONE);
        RESET_LISTENERS.forEach(Runnable::run);
    }

    /**
     * Runs {@code listener} each time what's tied to the connection is forgotten, as on leaving a world,
     * so a viewer can drop what it shows from it. Not in a game test: this class needs the client, which
     * the game test server hasn't.
     */
    public static void onReset(Runnable listener) {
        RESET_LISTENERS.add(listener);
    }

    /** How many times the structure list has changed since joining, after a /reload or Pack tools, so the browser knows to fetch it again. */
    public static int structureChanges() {
        return structureChanges;
    }

    /** Whether the server can set a held structure compass searching. */
    public static boolean canPointCompass() {
        return compassSearch;
    }

    /** Asks the server to set the held compass searching for the structure. Answers like a locate. */
    public static CompletableFuture<Component> pointCompass(ResourceLocation structure) {
        return ask(LOCATES, id -> send(new Requests.Compass(id, structure)));
    }

    public static boolean canLocate() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && Players.hasPermission(mc.player, locatePermission);
    }

    public static boolean canTeleport() {
        Minecraft mc = Minecraft.getInstance();
        return canLocate() && Players.hasPermission(mc.player, teleportPermission);
    }

    public static void tick() {
        // A server left, as the hook said off this thread, or as the game's connection being another
        // says when the hook didn't reach JES.
        ClientPacketListener now = Minecraft.getInstance().getConnection();
        boolean left = leftServer;
        leftServer = false;
        if (left || !missConnectionChanges && keptFor != null && now != keptFor) {
            if (!left) {
                JesLog.debug("The game's connection changed without JES hearing that the server was left, so what was kept for it is forgotten now");
            }
            // On a tick, where a throw would stop the game, not in a task as the hook was.
            try {
                reset();
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                JustEnoughStructures.LOGGER.error("Couldn't forget what was kept for the server left", e);
            }
        }
        keptFor = now;
        ClientIndex.askIfWanted();
        ClientIndex.pollIfWaiting();
    }

    /** Fetches the structure list again when it's next wanted. Test hook for the scripted scenarios. */
    public static void forgetCatalog() {
        if (catalog != null && catalog.isDone()) {
            catalog = null;
        }
    }

    /** Each structure tag with the listed structures in it, from the last list. Null when the server sent none, as servers did before tag searches. */
    public static Map<ResourceLocation, List<ResourceLocation>> structureTags() {
        return structureTags;
    }

    public static CompletableFuture<List<StructureCatalog.Entry>> catalog() {
        if (catalog == null || catalog.isCompletedExceptionally() || catalog.isCancelled()) {
            catalog = new CompletableFuture<>();
            send(JesNetwork.REQUEST_CATALOG, buf -> {
            });
        }
        return catalog;
    }

    public static CompletableFuture<List<ItemStack>> loot(ResourceLocation table, long seed, int size) {
        return ask(LOOT, id -> send(new Requests.Loot(id, table, seed, size)));
    }

    /** Starts a request answered like {@link #loot}, with {@code send} sending it under the id given. */
    static CompletableFuture<List<ItemStack>> askLoot(IntConsumer send) {
        return ask(LOOT, send);
    }

    /** Locates the nearest such structure, and with {@code teleport} also moves the player there. */
    public static CompletableFuture<Component> locate(ResourceLocation structure, boolean teleport) {
        return ask(LOCATES, id -> send(new Requests.Locate(id, structure, teleport)));
    }

    public static void onLocate(int requestId, Component reply) {
        answer(LOCATES, requestId, reply);
    }

    /** Odds for a loot table, asked for once per connection and shared by everything that wants them. */
    public static CompletableFuture<LootOdds> odds(ResourceLocation table) {
        CompletableFuture<LootOdds> cached = ODDS_BY_TABLE.get(table);
        if (cached != null && !cached.isCancelled()) {
            return cached;
        }
        CompletableFuture<LootOdds> future = requestOdds(table);
        ODDS_BY_TABLE.put(table, future);
        return future;
    }

    /**
     * Odds cost the server a couple of thousand loot rolls each, and the found-in list can want a
     * hundred tables at once, so only {@link #ODDS_IN_FLIGHT} are requested at a time and the rest queue.
     */
    private static CompletableFuture<LootOdds> requestOdds(ResourceLocation table) {
        JesLog.debug("Asking the server for the odds of {}", table);
        CompletableFuture<LootOdds> future = new CompletableFuture<>();
        ODDS_WAITING.add(Map.entry(table, future));
        sendWaitingOdds();
        return future;
    }

    private static void sendWaitingOdds() {
        while (ODDS.size() < ODDS_IN_FLIGHT && !ODDS_WAITING.isEmpty()) {
            Map.Entry<ResourceLocation, CompletableFuture<LootOdds>> next = ODDS_WAITING.poll();
            if (next.getValue().isCancelled()) {
                continue;
            }
            int id = nextRequestId++;
            ODDS.put(id, next.getValue());
            send(new Requests.Odds(id, next.getKey()));
        }
    }

    // ------------------------------------------------------------------ incoming, already on the client thread

    public static void onTransferPart(Blobs.Part part) {
        Transfer transfer = TRANSFERS.computeIfAbsent(part.transferId(), id -> new Transfer(part.count()));
        transfer.accept(part);
        if (!transfer.complete()) {
            return;
        }
        TRANSFERS.remove(part.transferId());
        if (part.kind() == JesNetwork.KIND_CAPTURE) {
            Captures.onCapture(part.requestId(), transfer.bytes(), false);
            return;
        }
        if (part.kind() == JesNetwork.KIND_SAME) {
            Captures.onSame(part.requestId());
            return;
        }
        FriendlyByteBuf buf = Blobs.fromBytes(registries(), Blobs.inflate(transfer.bytes()));
        if (part.kind() == JesNetwork.KIND_CATALOG) {
            String fingerprint = CatalogCodecs.readFingerprint(buf);
            List<StructureCatalog.Entry> entries = CatalogCodecs.readCatalog(buf);
            // Names saved in Pack tools follow the list. Older servers don't send them.
            Map<String, Map<String, String>> names = buf.isReadable() ? CatalogCodecs.readNames(buf) : null;
            StructureNames.useGiven(names);
            // Then the structure tags, for searching by tag. Older servers send none.
            structureTags = buf.isReadable() ? CatalogCodecs.readTags(buf) : null;
            JesLog.debug("The structure list came with {} structures, names given in {} languages and {} tags", entries.size(),
                    names == null ? "no" : names.size(), structureTags == null ? "no" : structureTags.size());
            Thumbnails.onCatalog(fingerprint, entries);
            // A world hosted in this game saves first views on its integrated server, so the client only keeps them for other servers.
            KeptPreviews.use(fingerprint, !Minecraft.getInstance().hasSingleplayerServer());
            KeptPreviews.structures(entries);
            if (catalog == null) {
                catalog = new CompletableFuture<>();
            }
            catalog.complete(entries);
        } else if (part.kind() == JesNetwork.KIND_INDEX) {
            ClientIndex.onIndex(buf);
        } else if (part.kind() == JesNetwork.KIND_TOOLS) {
            PackToolsRequests.onTools(buf);
        } else if (part.kind() == JesNetwork.KIND_TABLE) {
            PackToolsRequests.onTable(part.requestId(), buf);
        } else if (part.kind() == JesNetwork.KIND_PIECE) {
            PackToolsRequests.onPiece(part.requestId(), buf);
        } else if (part.kind() == JesNetwork.KIND_SPOTS) {
            PackToolsRequests.onSpots(part.requestId(), buf);
        } else if (part.kind() == JesNetwork.KIND_FILES) {
            PackToolsRequests.onFiles(part.requestId(), buf);
        } else if (part.kind() == JesNetwork.KIND_FILE) {
            PackToolsRequests.onFile(part.requestId(), buf);
        } else if (part.kind() == JesNetwork.KIND_EDIT_CHANGES) {
            EditCodecs.Changes changes = EditCodecs.read(buf);
            // An open list is brought up to date where it is. One sent as an update, after an undo or a
            // save by anyone editing the structure, doesn't open the list if it isn't open.
            if (Minecraft.getInstance().screen instanceof ChangesScreen open) {
                open.update(changes);
            } else if (!changes.update()) {
                Minecraft.getInstance().setScreen(new ChangesScreen(changes));
            }
        }
    }

    /**
     * The server's browser settings: locate and teleport levels, compass search and Pack tools access.
     * When Pack tools changed the structures, the structure list is dropped. After a /reload the list
     * and odds are dropped too, and the loot index is asked for again at once if a recipe viewer
     * listens, otherwise when next wanted.
     */
    public static void onSettings(Messages.BrowserSettings settings) {
        locatePermission = settings.locatePermission();
        teleportPermission = settings.teleportPermission();
        compassSearch = settings.compassSearch();
        PackToolsRequests.allow(settings.packTools(), settings.features());
        // The browser asks for edited tables when it opens, the first time before the server has said
        // this player may see them, and a /reload can change them, so ask now.
        PackToolsRequests.requestOverrides();
        if (settings.structuresChanged()) {
            structureChanges++;
            if (catalog != null && catalog.isDone()) {
                catalog = null;
            }
        }
        if (!settings.reloaded()) {
            return;
        }
        reloads++;
        PackToolsRequests.forgetFileNames();
        JesLog.debug("The server reloaded, so the {} loot tables' odds kept here are asked for again when wanted", ODDS_BY_TABLE.size());
        if (catalog != null && catalog.isDone()) {
            catalog = null;
        }
        ClientIndex.forgetAfterReload();
        ODDS_BY_TABLE.clear();
    }

    /** How many times the server has reloaded since joining, so screens can tell when to fetch again. */
    public static int reloads() {
        return reloads;
    }

    public static void onLoot(int requestId, List<ItemStack> items) {
        answer(LOOT, requestId, items);
    }

    public static void onOdds(int requestId, LootOdds odds) {
        JesLog.debug("The server sent the odds of {}: {} rows from {} rolls", odds.tableId(), odds.rows().size(), odds.rolls());
        answer(ODDS, requestId, odds.shown());
        sendWaitingOdds();
    }

    // ------------------------------------------------------------------ shared with the other request groups

    /** The registries the server sent, needed to read items and text from 1.20.5. */
    static RegistryAccess registries() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection != null ? connection.registryAccess() : RegistryAccess.EMPTY;
    }

    /** A request id no other request on this connection has. */
    static int nextRequestId() {
        return nextRequestId++;
    }

    /**
     * Stores a new future in {@code waiting} under a fresh request id, then calls {@code send} with
     * that id. The reply carrying the id completes it.
     */
    static <T> CompletableFuture<T> ask(Map<Integer, CompletableFuture<T>> waiting, IntConsumer send) {
        int requestId = nextRequestId++;
        CompletableFuture<T> future = new CompletableFuture<>();
        waiting.put(requestId, future);
        send.accept(requestId);
        return future;
    }

    /** Completes the request with this id, if it's still waiting. */
    static <T> void answer(Map<Integer, CompletableFuture<T>> waiting, int requestId, T reply) {
        CompletableFuture<T> future = waiting.remove(requestId);
        if (future != null) {
            future.complete(reply);
        }
    }

    /** Cancels every request still waiting in {@code waiting}. */
    static void cancelAll(Map<Integer, ? extends CompletableFuture<?>> waiting) {
        waiting.values().forEach(future -> future.cancel(false));
        waiting.clear();
    }

    static void send(Requests.Request request) {
        send(request.channel(), request::write);
    }

    static void send(ResourceLocation channel, Consumer<FriendlyByteBuf> writer) {
        // NeoForge throws on a payload the server never agreed to, which would crash the game.
        if (sender == null || !sender.canSend(channel)) {
            return;
        }
        FriendlyByteBuf buf = Blobs.buffer(registries());
        writer.accept(buf);
        sender.send(channel, buf);
    }

    public interface ClientSender {
        boolean canSend(ResourceLocation channel);

        /** Every channel the server listens on. */
        Collection<ResourceLocation> sendable();

        void send(ResourceLocation channel, FriendlyByteBuf buf);
    }

    private static final class Transfer {
        private final byte[][] parts;
        private int received;

        Transfer(int count) {
            this.parts = new byte[count][];
        }

        void accept(Blobs.Part part) {
            if (part.index() < parts.length && parts[part.index()] == null) {
                parts[part.index()] = part.data();
                received++;
            }
        }

        boolean complete() {
            return received == parts.length;
        }

        byte[] bytes() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (byte[] part : parts) {
                out.writeBytes(part);
            }
            return out.toByteArray();
        }
    }
}
