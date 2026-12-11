package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.network.CaptureCodecs;
import com.finndog.justenoughstructures.network.Requests;
import java.util.concurrent.CompletableFuture;
import net.minecraft.resources.ResourceLocation;

/** Structures asked of the server, and the kept copies that save asking again. */
public final class Captures {
    private Captures() {
    }

    /**
     * Requests a structure from the server. A preview, the structure the player is looking at, is
     * served ahead of list pictures. If its first view is in the kept-previews cache, the server only
     * sends it again if it has changed.
     */
    public static CompletableFuture<CaptureCodecs.CaptureReply> capture(ResourceLocation structure, long seed, boolean preview) {
        return ClientRequests.capture(structure, seed, preview);
    }

    /**
     * Gets a structure's picture copy, the lighter copy its list picture is drawn from. A kept copy
     * that matches the server's current version is used without asking the server.
     */
    public static CompletableFuture<CaptureCodecs.CaptureReply> picture(ResourceLocation structure) {
        return ClientRequests.picture(structure);
    }
}
