package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.loot.LootIndex;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** The loot index as this client has it from the server: asking for it, its progress, and who listens for it. */
public final class ClientIndex {
    private ClientIndex() {
    }

    /**
     * Returns the loot index, requesting it if needed. Until it arrives, {@link #tick()} asks again
     * every 1.5 s so the progress stays current.
     */
    public static CompletableFuture<LootIndex> index() {
        return ClientRequests.index();
    }

    /**
     * Calls {@code listener} with every loot index that arrives, including the new one after a
     * /reload, which is then requested at once instead of when the browser next wants it.
     */
    public static void onEachIndex(Consumer<LootIndex> listener) {
        ClientRequests.onEachIndex(listener);
    }

    /** Runs {@code listener} when the server reports that its index build failed, so nothing more is coming. */
    public static void onIndexStopped(Runnable listener) {
        ClientRequests.onIndexStopped(listener);
    }

    public static boolean indexReady() {
        return ClientRequests.indexReady();
    }

    /** This server's loot index if it has arrived, or null. Safe from any thread. */
    public static LootIndex latestIndex() {
        return ClientRequests.latestIndex();
    }

    /**
     * For a recipe viewer loading on another thread: returns the loot index, waiting up to
     * {@code millis} for one that's been requested and is on its way, or {@code makingMillis} once the
     * server has said it's making the first. On the client thread, where the index arrives, it never waits.
     */
    public static LootIndex awaitIndex(long millis, long makingMillis) {
        return ClientRequests.awaitIndex(millis, makingMillis);
    }

    /** Whether the latest index is an early one, with the finished one still to come. False with a server too old to say. */
    public static boolean indexEarly() {
        return ClientRequests.indexEarly();
    }

    /** The first loot index received since joining, or null. Test hook for the scripted scenarios. */
    public static LootIndex firstIndex() {
        return ClientRequests.firstIndex();
    }

    /** Whether the first loot index received since joining was an early one, sent before the server rolled any table. Test hook for the scripted scenarios. */
    public static boolean firstIndexEarly() {
        return ClientRequests.firstIndexEarly();
    }

    /** How much of the index is built, from 0 to 1, or -1 before the server has said. */
    public static float indexProgress() {
        return ClientRequests.indexProgress();
    }

    /**
     * Whether the current index is an early one, with the server still building the rest. It has
     * most of the loot, and the finished index replaces it when done. The server signals this by
     * sending progress after the index, which it never does after a finished one.
     */
    public static boolean indexFilling() {
        return ClientRequests.indexFilling();
    }

    /** Whether the server reported that its index build failed. It then has no index to send, or nothing after the early one, until it reloads. */
    public static boolean indexFailed() {
        return ClientRequests.indexFailed();
    }

    /** Whether the current index is an early one the server couldn't finish, so some structures' loot is missing from it. */
    public static boolean indexCutShort() {
        return ClientRequests.indexCutShort();
    }

    /**
     * The items the server's chest loot can give, which recipe viewers show a waiting row on until
     * the index arrives. Empty from servers too old to send them. Safe from any thread.
     */
    public static Set<ResourceLocation> chestItems() {
        return ClientRequests.chestItems();
    }

    /** Runs {@code listener} on the client thread whenever the items chest loot can give change. */
    public static void onChestItems(Runnable listener) {
        ClientRequests.onChestItems(listener);
    }

    /** A recipe viewer's waiting row: how many structures the server has looked through, or that its build failed. */
    public static Component viewerWaitText() {
        return ClientRequests.viewerWaitText();
    }

    /** Text to show while there's no index: the server's progress, or that its build failed. */
    public static Component indexWaitText() {
        return ClientRequests.indexWaitText();
    }

    /**
     * Asks for the loot index, and the structure list with it, if a recipe viewer wants it and the
     * server runs JES. The loaders call this as the server is joined, and on Fabric before 1.20.2 when
     * the server's channels arrive, so the ask goes out before the recipes and tags that start EMI's
     * load are handled and EMI's load waits for the index. On a busy client the next tick can come
     * after EMI has passed JES, so each tick only catches what these missed. Client thread only.
     */
    public static void askIfWanted() {
        ClientRequests.askIfWanted();
    }

    /**
     * For recipe viewers, which load before it's known whether the server runs JES: requests the loot
     * index as soon as that's known, and on every server joined after.
     */
    public static void wantIndex() {
        ClientRequests.wantIndex();
    }

    /** {@code firstComing}: the server has no index out yet and is making its first, so a recipe viewer's load waits for it. */
    public static void onIndexProgress(int done, int total, boolean failed, Set<ResourceLocation> items, boolean firstComing) {
        ClientRequests.onIndexProgress(done, total, failed, items, firstComing);
    }

    /**
     * Whether the client has asked the server for the loot index since joining it, by anything: a
     * recipe viewer, the browser or Pack tools. Test hook for the scripted scenarios.
     */
    public static boolean indexAsked() {
        return ClientRequests.indexAsked();
    }
}
