package com.finndog.justenoughstructures.gametest;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerPlayer;

/**
 * Refuses a player's moves to another dimension, as a mod that cancels Forge's travel event or wraps
 * the teleport does, for the tests of what JES does then.
 */
public final class RefusedTeleports {
    private static final Set<UUID> REFUSED = ConcurrentHashMap.newKeySet();

    private RefusedTeleports() {
    }

    public static void refuse(ServerPlayer player, boolean refused) {
        if (refused) {
            REFUSED.add(player.getUUID());
        } else {
            REFUSED.remove(player.getUUID());
        }
    }

    /** Whether this move is refused: one of a refused player's into another level. */
    public static boolean refuses(ServerPlayer player, Object level) {
        return REFUSED.contains(player.getUUID()) && player.level() != level;
    }
}
