package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.LootCodecs;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The loot index as this client has it from the server: asking for it, its progress, and who
 * listens for it. Client thread only unless a method says otherwise.
 */
public final class ClientIndex {
    private static boolean indexWanted;
    private static boolean viewersLookedFor;
    /** The loot index as it arrives, readable from other threads such as EMI's loader. */
    private static final IndexArrival ARRIVAL = new IndexArrival();
    private static final List<Consumer<LootIndex>> INDEX_LISTENERS = new ArrayList<>();
    private static final List<Runnable> STOPPED_LISTENERS = new ArrayList<>();
    private static CompletableFuture<LootIndex> index;
    private static int indexDone;
    private static int indexTotal;
    // The server's index build failed, so nothing more comes until it reloads.
    private static boolean indexFailed;
    private static long lastIndexPoll;
    // Whether the server has been asked for the index on this connection. Read by the scripted scenarios.
    private static boolean indexAsked;
    // Whether the latest index is an early one, with the finished one to follow. Read from recipe viewers' threads too.
    private static volatile boolean indexEarly;
    // The first index received on this connection, and whether it was early. Read by the scripted scenarios.
    private static volatile LootIndex firstIndex;
    private static volatile boolean firstIndexEarly;
    // What the server's chest loot can give, sent with the index's progress. Read from recipe viewers' threads too.
    private static volatile Set<ResourceLocation> chestItems = Set.of();
    private static final List<Runnable> CHEST_ITEMS_LISTENERS = new ArrayList<>();

    private ClientIndex() {
    }

    /** Forgets the index and everything about it, as on leaving a server. */
    static void reset() {
        if (index != null) {
            index.cancel(false);
        }
        index = null;
        ARRIVAL.forget();
        clearProgress();
        indexAsked = false;
        indexEarly = false;
        firstIndex = null;
        firstIndexEarly = false;
        chestItems = Set.of();
        FoundIn.clear();
    }

    /**
     * After the server reloads: forgets an index that has arrived, which is out of date now, and asks
     * for the new one at once if something listens for each index. One still on its way is left.
     */
    static void forgetAfterReload() {
        if (index != null && index.isDone()) {
            index = null;
            ARRIVAL.forget();
            clearProgress();
            FoundIn.clear();
            if (!INDEX_LISTENERS.isEmpty()) {
                index();
            }
        }
    }

    /** The server's progress described the build of an index that's gone or arrived. */
    private static void clearProgress() {
        indexDone = 0;
        indexTotal = 0;
        indexFailed = false;
    }

    /**
     * Returns the loot index, requesting it if needed. Until it arrives, {@link ClientRequests#tick()}
     * asks again every 1.5 s so the progress stays current.
     */
    public static CompletableFuture<LootIndex> index() {
        if (index == null || index.isCancelled()) {
            index = new CompletableFuture<>();
            ARRIVAL.asked();
            pollIndex();
        }
        return index;
    }

    /**
     * Calls {@code listener} with every loot index that arrives, including the new one after a
     * /reload, which is then requested at once instead of when the browser next wants it.
     */
    public static void onEachIndex(Consumer<LootIndex> listener) {
        INDEX_LISTENERS.add(listener);
    }

    /** Runs {@code listener} when the server reports that its index build failed, so nothing more is coming. */
    public static void onIndexStopped(Runnable listener) {
        STOPPED_LISTENERS.add(listener);
    }

    public static boolean indexReady() {
        return index != null && index.isDone() && !index.isCompletedExceptionally() && !index.isCancelled();
    }

    /** This server's loot index if it has arrived, or null. Safe from any thread. */
    public static LootIndex latestIndex() {
        return ARRIVAL.now();
    }

    /**
     * For a recipe viewer loading on another thread: returns the loot index, waiting up to
     * {@code millis} for one that's been requested and is on its way, or {@code makingMillis} once the
     * server has said it's making the first. On the client thread, where the index arrives, it never waits.
     */
    public static LootIndex awaitIndex(long millis, long makingMillis) {
        return Minecraft.getInstance().isSameThread() ? ARRIVAL.now() : ARRIVAL.await(millis, makingMillis);
    }

    /** Whether the latest index is an early one, with the finished one still to come. False with a server too old to say. */
    public static boolean indexEarly() {
        return indexEarly;
    }

    /** The first loot index received since joining, or null. Test hook for the scripted scenarios. */
    public static LootIndex firstIndex() {
        return firstIndex;
    }

    /** Whether the first loot index received since joining was an early one, sent before the server rolled any table. Test hook for the scripted scenarios. */
    public static boolean firstIndexEarly() {
        return firstIndexEarly;
    }

    /** How much of the index is built, from 0 to 1, or -1 before the server has said. */
    public static float indexProgress() {
        return indexTotal <= 0 ? -1f : (float) indexDone / indexTotal;
    }

    /**
     * Whether the current index is an early one, with the server still building the rest. It has
     * most of the loot, and the finished index replaces it when done. The server signals this by
     * sending progress after the index, which it never does after a finished one.
     */
    public static boolean indexFilling() {
        return indexReady() && !indexFailed && indexTotal > 0 && indexDone < indexTotal;
    }

    /** Whether the server reported that its index build failed. It then has no index to send, or nothing after the early one, until it reloads. */
    public static boolean indexFailed() {
        return indexFailed;
    }

    /** Whether the current index is an early one the server couldn't finish, so some structures' loot is missing from it. */
    public static boolean indexCutShort() {
        return indexReady() && indexFailed;
    }

    /**
     * The items the server's chest loot can give, which recipe viewers show a waiting row on until
     * the index arrives. Empty from servers too old to send them. Safe from any thread.
     */
    public static Set<ResourceLocation> chestItems() {
        return chestItems;
    }

    /** Runs {@code listener} on the client thread whenever the items chest loot can give change. */
    public static void onChestItems(Runnable listener) {
        CHEST_ITEMS_LISTENERS.add(listener);
    }

    /** A recipe viewer's waiting row: how many structures the server has looked through, or that its build failed. */
    public static Component viewerWaitText() {
        if (indexFailed) {
            return Component.translatable("screen.justenoughstructures.index_failed");
        }
        return indexTotal <= 0 ? Component.translatable("screen.justenoughstructures.indexing")
                : Component.translatable("viewer.justenoughstructures.indexing_count", indexDone, indexTotal);
    }

    /** Text to show while there's no index: the server's progress, or that its build failed. */
    public static Component indexWaitText() {
        if (indexFailed) {
            return Component.translatable("screen.justenoughstructures.index_failed");
        }
        float progress = indexProgress();
        return progress < 0 ? Component.translatable("screen.justenoughstructures.indexing")
                : Component.translatable("screen.justenoughstructures.indexing_progress", Math.round(progress * 100));
    }

    /** Asks again for an index that hasn't arrived, every 1.5 s, so its progress stays current. */
    static void pollIfWaiting() {
        if (index != null && !index.isDone() && System.currentTimeMillis() - lastIndexPoll > 1500) {
            pollIndex();
        }
    }

    /**
     * Asks for the loot index, and the structure list with it, if a recipe viewer wants it and the
     * server runs JES. The loaders call this as the server is joined, and on Fabric before 1.20.2 when
     * the server's channels arrive, so the ask goes out before the recipes and tags that start EMI's
     * load are handled and EMI's load waits for the index. On a busy client the next tick can come
     * after EMI has passed JES, so each tick only catches what these missed. Client thread only.
     */
    public static void askIfWanted() {
        // Set to Command only, nothing is asked for until the browser opens, which asks for itself.
        if (ClientState.isCommandOnly()) {
            return;
        }
        if (!viewersLookedFor) {
            viewersLookedFor = true;
            indexWanted |= loadsWithTheIndex();
        }
        if (indexWanted && index == null && ClientRequests.serverSupported()) {
            index();
            // Also fetch the structure list, which saved thumbnails are checked against, so rows can show pictures.
            ClientRequests.catalog();
        }
    }

    /**
     * For recipe viewers, which load before it's known whether the server runs JES: requests the loot
     * index as soon as that's known, and on every server joined after.
     */
    public static void wantIndex() {
        indexWanted = true;
    }

    /**
     * True when EMI is installed. EMI only reads recipes while it loads, which happens as the server
     * is joined, so the index is requested at join, not after its plugin has run. An index the server
     * has saved then arrives in time, and EMI needn't reload.
     */
    private static boolean loadsWithTheIndex() {
        //? if emi {
        return JustEnoughStructures.modVersions().containsKey("emi");
        //?} else {
        /*return false;
        *///?}
    }

    private static void pollIndex() {
        lastIndexPoll = System.currentTimeMillis();
        indexAsked = true;
        ClientRequests.send(JesNetwork.REQUEST_INDEX, buf -> {
        });
    }

    /** {@code firstComing}: the server has no index out yet and is making its first, so a recipe viewer's load waits for it. */
    public static void onIndexProgress(int done, int total, boolean failed, Set<ResourceLocation> items, boolean firstComing) {
        indexDone = done;
        indexTotal = total;
        // Before EMI's load is told the index is still being built, so it finds these.
        boolean itemsChanged = !items.equals(chestItems);
        chestItems = items;
        boolean stopped = failed && !indexFailed;
        indexFailed = failed;
        if (failed) {
            ARRIVAL.failed();
        } else if (firstComing) {
            ARRIVAL.making();
        } else if (total > 0 && done < total) {
            ARRIVAL.building();
        }
        if (stopped) {
            STOPPED_LISTENERS.forEach(Runnable::run);
        }
        if (itemsChanged) {
            CHEST_ITEMS_LISTENERS.forEach(Runnable::run);
        }
    }

    /**
     * Whether the client has asked the server for the loot index since joining it, by anything: a
     * recipe viewer, the browser or Pack tools. Test hook for the scripted scenarios.
     */
    public static boolean indexAsked() {
        return indexAsked;
    }

    /** A loot index from the server, the first or a new one after a change. */
    static void onIndex(FriendlyByteBuf buf) {
        LootIndex read = LootCodecs.readIndex(buf);
        // Newer servers mark an early index, with the finished one to follow.
        boolean early = LootCodecs.readIndexEarly(buf);
        // Then what structures place themselves, and the kinds of potion and book each table gives. Older servers send none.
        Map<ResourceLocation, Set<ResourceLocation>> placed = LootCodecs.readIndexPlaced(buf);
        LootIndex built = new LootIndex(read.tablesByStructure(), read.itemsByTable(), placed, LootCodecs.readIndexKinds(buf));
        JesLog.debug("The loot index came with {} structures{}", built.tablesByStructure().size(), early ? ", an early one" : "");
        // Progress so far described the build of this index, so reset it.
        clearProgress();
        indexEarly = early;
        if (firstIndex == null) {
            firstIndex = built;
            firstIndexEarly = early;
        }
        ARRIVAL.arrived(built);
        FoundIn.rebuild(built);
        // The server sends a new one when it changes, after a /reload for instance.
        if (index == null || index.isDone()) {
            index = new CompletableFuture<>();
        }
        index.complete(built);
        INDEX_LISTENERS.forEach(listener -> listener.accept(built));
    }
}
