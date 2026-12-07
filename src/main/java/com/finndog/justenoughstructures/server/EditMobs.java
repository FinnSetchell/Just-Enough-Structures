package com.finndog.justenoughstructures.server;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;

/**
 * Mobs in the structure edit dimension stand still: each one the structure brings, as JES places it,
 * is given no AI, can't be hurt and makes no sound, so a pack maker can build around it. Nothing else
 * brings mobs in: one that a spawner, a spawn egg or a command adds there is turned away, so spawners
 * in the structure never fill the plot. Mobs loaded with their chunk are frozen as well. Called from
 * each loader's entity join event, on the server thread.
 */
public final class EditMobs {
    /** Set while JES places a structure in a plot, so the mobs it brings are let in. */
    private static boolean placing;

    private EditMobs() {
    }

    /** Runs {@code place}, letting in and freezing the mobs it adds to the edit dimension. Public for the game tests. */
    public static void placing(Runnable place) {
        placing = true;
        try {
            place.run();
        } finally {
            placing = false;
        }
    }

    /**
     * An entity joining a level. Says whether it may: false only for a mob joining the edit dimension
     * other than as JES places a structure or as its chunk loads. A mob that may is frozen.
     */
    public static boolean joining(Entity entity, Level level, boolean fromDisk) {
        if (!(entity instanceof Mob mob) || !level.dimension().equals(EditPlots.LEVEL)) {
            return true;
        }
        if (!placing && !fromDisk) {
            return false;
        }
        freeze(mob);
        return true;
    }

    public static void freeze(Mob mob) {
        mob.setNoAi(true);
        mob.setInvulnerable(true);
        mob.setSilent(true);
        mob.setPersistenceRequired();
    }
}
