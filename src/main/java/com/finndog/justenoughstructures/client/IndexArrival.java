package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.loot.LootIndex;

/**
 * The last loot index received from the server, and whether one is on its way, readable from any
 * thread. EMI reads recipes only while it loads, on a separate thread, as the server is joined. Its
 * load waits here briefly for an index on its way instead of reloading once it arrives.
 *
 * <p>Uses no game classes, so game tests can run it on a server.
 */
public final class IndexArrival {
    private volatile LootIndex index;
    private volatile boolean coming;
    /** Whether the server has said it's making its first index, which in a big modpack takes a minute or more. */
    private volatile boolean making;

    /** Called when the index is requested. */
    public void asked() {
        if (index == null) {
            coming = true;
        }
    }

    /**
     * Called when the server reports it's still building the index, with its first index already out.
     * The rest takes minutes, so {@link #await} stops waiting. While the first is being made it waits on.
     */
    public void building() {
        coming = false;
        making = false;
    }

    /** Called when the server's build failed, so nothing more comes until it reloads. */
    public void failed() {
        coming = false;
        making = false;
    }

    /**
     * Called when the server reports it's making its first index, with none out yet. A load waiting
     * for it then waits longer, as the server has answered and the index will come.
     */
    public void making() {
        if (index == null) {
            coming = true;
            making = true;
        }
    }

    /** Called when an index arrives, early or finished. */
    public void arrived(LootIndex arrived) {
        index = arrived;
        coming = false;
        making = false;
    }

    /** Clears the index on leaving a server, or when the server reloads and the old index is out of date. */
    public void forget() {
        index = null;
        coming = false;
        making = false;
    }

    /** The index if it's here, or null. */
    public LootIndex now() {
        return index;
    }

    /**
     * Returns the index, waiting up to {@code millis} for one that's on its way: requested, and not
     * still being built. Returns at once if none is on its way. Not for the client thread, which the
     * index arrives on.
     */
    public LootIndex await(long millis) {
        return await(millis, millis);
    }

    /**
     * The same, but waiting up to {@code makingMillis} instead while the server says it's making its
     * first index. {@code millis} still bounds the wait for a server that hasn't said so, which may be
     * one that never answers.
     */
    public LootIndex await(long millis, long makingMillis) {
        long started = System.nanoTime();
        while (index == null && coming && System.nanoTime() - started < (making ? makingMillis : millis) * 1_000_000L) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return index;
    }
}
