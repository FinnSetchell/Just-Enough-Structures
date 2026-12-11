package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Memory;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.Threads;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.CaptureCodecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The structures players look at in the browser: previews and the list's pictures, made one at a time
 * off the server thread, kept a while in memory to send again, and read from the saved first views
 * where they can be. ServerPackets calls {@link #onRequestCapture} on the server thread.
 */
public final class Captures {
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
    private static volatile Capturer capturer = Captures::capture;

    /** Captures already sent, newest use last, kept to {@link #CACHED_CAPTURES} and {@link #CACHE_BYTES}. */
    private static final Map<String, Ready> CAPTURE_CACHE = new LinkedHashMap<>(16, 0.75f, true);
    /** Goes up whenever the kept captures are dropped, so one started before isn't kept after. */
    private static int captureGeneration;
    /** A few big structures can be megabytes each, so the cache is limited by size as well as count. */
    private static final long CACHE_BYTES = 48L << 20;
    private static long cachedBytes;
    private static final Map<UUID, AtomicInteger> QUEUED = new ConcurrentHashMap<>();

    private Captures() {
    }

    /** Drops the captures kept to send again, along with any still being made from before. */
    static void clear() {
        synchronized (CAPTURE_CACHE) {
            captureGeneration++;
            CAPTURE_CACHE.clear();
            cachedBytes = 0;
        }
    }

    /** When a player leaves: their previews and pictures stop. */
    static void left(UUID player) {
        LATEST_PREVIEW.remove(player);
        QUEUED.remove(player);
    }

    /** When the server stops. */
    static void stop() {
        LATEST_PREVIEW.clear();
        QUEUED.clear();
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
            JesServer.sendBlob(player, JesNetwork.KIND_CAPTURE, requestId,
                    CaptureCodecs.packCapture(player.level().registryAccess(), structure, seed, hidden));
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
            JesServer.sendBlob(player, JesNetwork.KIND_CAPTURE, requestId,
                    CaptureCodecs.packCapture(player.level().registryAccess(), structure, seed, busy));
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
                : () -> !server.isRunning() || !JesServer.browsing(playerId);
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
                    payload = Ready.of(CaptureCodecs.packCapture(player.level().registryAccess(), structure, seed, reply));
                }
            } catch (OutOfMemoryError e) {
                // Everything the capture held is garbage once this returns, so the server can carry on.
                JustEnoughStructures.LOGGER.error("Ran out of memory previewing {}; it's too big for this server's memory", structure);
                CaptureResult failed = CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.out_of_memory"), List.of(), 0);
                payload = Ready.of(CaptureCodecs.packCapture(player.level().registryAccess(), structure, seed, failed));
            } catch (Throwable e) {
                // Catch everything, including other mods' errors. Otherwise the player would never get
                // an answer, and would see "Generating" forever.
                JesLog.errorOnce("preview:" + structure, "Previewing {} failed", structure, e);
                CaptureResult failed = CaptureResult.failure(Component.translatable("screen.justenoughstructures.error.went_wrong", String.valueOf(e)), List.of(), 0);
                payload = Ready.of(CaptureCodecs.packCapture(player.level().registryAccess(), structure, seed, failed));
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
                    JesServer.sendBlob(target, JesNetwork.KIND_SAME, requestId, new byte[0]);
                } else {
                    JesServer.sendBlob(target, JesNetwork.KIND_CAPTURE, requestId, done.payload());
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
            JesServer.sendBlob(player, JesNetwork.KIND_SAME, requestId, new byte[0]);
        } else if (JesServer.maySend(player, ready.payload())) {
            JesServer.sendBlob(player, JesNetwork.KIND_CAPTURE, requestId, ready.payload());
        } else {
            CaptureResult busy = CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.too_many"), List.of(), 0);
            JesServer.sendBlob(player, JesNetwork.KIND_CAPTURE, requestId,
                    CaptureCodecs.packCapture(player.level().registryAccess(), structure, seed, busy));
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
}
