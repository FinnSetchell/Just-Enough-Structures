package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.network.CaptureCodecs;
import com.finndog.justenoughstructures.network.Requests;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;

/**
 * Structures asked of the server, and the kept copies that save asking again. Client thread only,
 * though structures are unpacked on a background thread before their futures complete.
 */
public final class Captures {
    private static final Map<Integer, CompletableFuture<CaptureCodecs.CaptureReply>> CAPTURES = new HashMap<>();
    /** Requests whose replies go into the kept-previews cache, replacing any older copy. */
    private static final Map<Integer, Keeping> KEEPING = new HashMap<>();

    private Captures() {
    }

    /** Cancels every structure still asked for, as on leaving a server. */
    static void reset() {
        ClientRequests.cancelAll(CAPTURES);
        KEEPING.clear();
    }

    /**
     * Requests a structure from the server. A preview, the structure the player is looking at, is
     * served ahead of list pictures. If its first view is in the kept-previews cache, the server only
     * sends it again if it has changed.
     */
    public static CompletableFuture<CaptureCodecs.CaptureReply> capture(ResourceLocation structure, long seed, boolean preview) {
        return ClientRequests.ask(CAPTURES, id -> {
            long kept = 0;
            if (seed == StructureCapture.defaultSeed(structure) && KeptPreviews.inUse()) {
                KEEPING.put(id, new Keeping(structure, KeptPreviews.version(structure), !preview));
                if (preview) {
                    kept = KeptPreviews.kept(structure);
                }
            }
            requestCapture(id, structure, seed, preview, kept);
        });
    }

    /**
     * Gets a structure's picture copy, the lighter copy its list picture is drawn from. A kept copy
     * that matches the server's current version is used without asking the server.
     */
    public static CompletableFuture<CaptureCodecs.CaptureReply> picture(ResourceLocation structure) {
        String version = KeptPreviews.version(structure);
        if (!KeptPreviews.hasPicture(structure, version)) {
            JesLog.debug("The picture of {} is asked for from the server", structure);
            return capture(structure, StructureCapture.defaultSeed(structure), false);
        }
        int id = ClientRequests.nextRequestId();
        CompletableFuture<CaptureCodecs.CaptureReply> future = new CompletableFuture<>();
        CAPTURES.put(id, future);
        KEEPING.put(id, new Keeping(structure, version, true));
        KeptPreviews.readPicture(structure, version, payload -> Minecraft.getInstance().execute(() -> {
            // The player may have left while it was read.
            if (CAPTURES.get(id) != future || future.isDone()) {
                CAPTURES.remove(id, future);
                KEEPING.remove(id);
                return;
            }
            if (payload != null) {
                JesLog.debug("The picture of {} is drawn from the copy kept from before", structure);
                onCapture(id, payload, true);
            } else {
                requestCapture(id, structure, StructureCapture.defaultSeed(structure), false, 0);
            }
        }));
        return future;
    }

    private static void requestCapture(int id, ResourceLocation structure, long seed, boolean preview, long kept) {
        ClientRequests.send(new Requests.Capture(id, structure, seed, preview, kept));
    }

    /**
     * Unpacks a structure reply. A big structure takes a good part of a second, so it's unpacked on a
     * background thread, and skipped when nothing waits for it, like a preview the player has already
     * left. A first view that unpacks is kept for next time. {@code wasKept} is true for a kept copy,
     * which is deleted if it won't unpack.
     */
    static void onCapture(int requestId, byte[] compressed, boolean wasKept) {
        RegistryAccess registries = ClientRequests.registries();
        CompletableFuture<CaptureCodecs.CaptureReply> future = CAPTURES.remove(requestId);
        Keeping keeping = KEEPING.remove(requestId);
        if (future == null || future.isDone()) {
            return;
        }
        CompletableFuture.supplyAsync(() -> {
                    CaptureCodecs.CaptureReply reply = CaptureCodecs.unpackCapture(registries, compressed);
                    if (keeping != null && reply.result().succeeded() && keeping.structure().equals(reply.id())) {
                        keep(keeping, compressed, wasKept, reply, registries);
                    }
                    return reply;
                }, Util.backgroundExecutor())
                .whenCompleteAsync((reply, error) -> {
                    if (error != null) {
                        JesLog.errorOnce("capture-read", "Couldn't read a structure from the server", error);
                        if (wasKept && keeping != null && keeping.picture()) {
                            KeptPreviews.forgetPicture(keeping.structure());
                        } else if (wasKept && keeping != null) {
                            KeptPreviews.forget(keeping.structure());
                        }
                        future.completeExceptionally(error);
                    } else {
                        future.complete(reply);
                    }
                }, Minecraft.getInstance());
    }

    /**
     * Saves the reply to the kept-previews cache. A first view also yields the picture copy, so that
     * never needs its own request. The copy is made in a background task, since it takes a moment for
     * big structures.
     */
    private static void keep(Keeping keeping, byte[] compressed, boolean wasKept, CaptureCodecs.CaptureReply reply, RegistryAccess registries) {
        ResourceLocation structure = keeping.structure();
        if (keeping.picture()) {
            if (!wasKept) {
                KeptPreviews.keepPicture(structure, keeping.version(), compressed);
            }
            return;
        }
        if (!wasKept) {
            KeptPreviews.keep(structure, compressed);
        }
        if (keeping.version() == null || KeptPreviews.hasPicture(structure, keeping.version())) {
            return;
        }
        Util.backgroundExecutor().execute(() -> {
            try {
                CaptureResult result = reply.result();
                CaptureResult picture = CaptureResult.success(result.snapshot().forPicture(), result.attempts(), result.millis());
                KeptPreviews.keepPicture(structure, keeping.version(),
                        CaptureCodecs.packCapture(registries, structure, reply.seed(), picture));
            } catch (RuntimeException e) {
                JesLog.debug("Couldn't make the picture's copy of {}", structure, e);
            }
        });
    }

    /**
     * The server says the kept first view matches what it would send, so the kept copy is shown. If
     * the file is gone, the structure is requested again.
     */
    static void onSame(int requestId) {
        Keeping keeping = KEEPING.get(requestId);
        CompletableFuture<CaptureCodecs.CaptureReply> future = CAPTURES.get(requestId);
        if (keeping == null || keeping.picture() || future == null || future.isDone()) {
            CAPTURES.remove(requestId);
            KEEPING.remove(requestId);
            return;
        }
        ResourceLocation structure = keeping.structure();
        KeptPreviews.read(structure, payload -> Minecraft.getInstance().execute(() -> {
            // The player may have left, or moved to another structure, while it was read.
            if (CAPTURES.get(requestId) != future || future.isDone()) {
                CAPTURES.remove(requestId, future);
                KEEPING.remove(requestId);
                return;
            }
            if (payload != null) {
                JesLog.debug("{} hasn't changed on the server, so the kept preview is shown", structure);
                onCapture(requestId, payload, true);
            } else {
                JesLog.debug("The kept preview of {} has gone, so it's asked for again", structure);
                requestCapture(requestId, structure, StructureCapture.defaultSeed(structure), true, 0);
            }
        }));
    }

    /**
     * A request whose reply goes into the kept-previews cache: the structure's first view, or with
     * {@code picture} its picture copy, plus the structure's version when it was requested.
     */
    private record Keeping(ResourceLocation structure, String version, boolean picture) {
    }
}
