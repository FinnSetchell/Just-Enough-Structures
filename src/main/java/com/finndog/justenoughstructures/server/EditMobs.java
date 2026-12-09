package com.finndog.justenoughstructures.server;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;

/**
 * Mobs in the structure edit dimension stand still: each one the structure brings, as JES places it,
 * and each one a player adds with a spawn egg or /summon, is given no AI, can't be hurt and makes no
 * sound, so a pack maker can build around it. A mob that joins while the dimension itself ticks, as
 * a spawner's mobs and a slime's young do, is turned away, so spawners in the structure never fill the
 * plot; the dimension's void biome spawns nothing by itself. A mob already frozen is let in, as one
 * placed earlier is when its chunk loads again. Called from each loader's entity join event, on the
 * server thread. Fabric's comes only once the mob's chunk is ticking, so plots are placed only when
 * their chunks are.
 */
public final class EditMobs {
    /** Set while JES places a structure in a plot, so the mobs it brings are let in. */
    private static boolean placing;
    /** Set while the edit dimension ticks its blocks and entities, from EditTicksMixin. */
    private static boolean ticking;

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

    /** Whether the edit dimension is in its own tick. */
    public static void ticking(boolean now) {
        ticking = now;
    }

    /**
     * An entity joining a level. Says whether it may: false only for a mob joining the edit dimension
     * while it ticks that isn't frozen already, other than as JES places a structure. A mob that may is frozen.
     */
    public static boolean joining(Entity entity, Level level) {
        if (!(entity instanceof Mob mob) || !level.dimension().equals(EditPlots.LEVEL)) {
            return true;
        }
        if (ticking && !placing && !(mob.isNoAi() && mob.isInvulnerable())) {
            return false;
        }
        freeze(mob);
        return true;
    }

    public static void freeze(Mob mob) {
        mob.setNoAi(true);
        //? if >=26.3 {
        /*mob.setPermanentlyInvulnerable(true);
        *///?} else {
        mob.setInvulnerable(true);
        //?}
        mob.setSilent(true);
        mob.setPersistenceRequired();
    }
}
