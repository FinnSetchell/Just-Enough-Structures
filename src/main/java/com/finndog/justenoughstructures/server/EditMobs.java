package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JustEnoughStructures;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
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
    /** The tag on a frozen mob, and the start of the tags noting the flags it had of its own. */
    private static final String FROZEN = JustEnoughStructures.MOD_ID + ".frozen";
    private static final String OWN = JustEnoughStructures.MOD_ID + ".own.";
    /** The tag on a mob turned away that is still there until the next tick, where a loader can't refuse it outright. */
    private static final String TURNED_AWAY = JustEnoughStructures.MOD_ID + ".turned_away";
    //? if >=26.3 {
    /*private static final List<Flag> FLAGS = List.of(new Flag("NoAI", Mob::isNoAi), new Flag("Invulnerable", Mob::isPermanentlyInvulnerable),
            new Flag("Silent", Mob::isSilent), new Flag("PersistenceRequired", Mob::isPersistenceRequired));
    *///?} else {
    private static final List<Flag> FLAGS = List.of(new Flag("NoAI", Mob::isNoAi), new Flag("Invulnerable", Mob::isInvulnerable),
            new Flag("Silent", Mob::isSilent), new Flag("PersistenceRequired", Mob::isPersistenceRequired));
    //?}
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

    /**
     * Freezes a mob in the edit dimension: no AI, can't be hurt, silent and never despawning. The first
     * time, the mob's own values are noted in its tags, so a save can give them back ({@link #ownFlags}).
     */
    public static void freeze(Mob mob) {
        if (mob.addTag(FROZEN)) {
            for (Flag flag : FLAGS) {
                if (flag.has().test(mob)) {
                    mob.addTag(OWN + flag.key());
                }
            }
        }
        mob.setNoAi(true);
        //? if >=26.3 {
        /*mob.setPermanentlyInvulnerable(true);
        *///?} else {
        mob.setInvulnerable(true);
        //?}
        mob.setSilent(true);
        mob.setPersistenceRequired();
    }

    /**
     * Stops a mob that may not stay, for a loader whose join event can't refuse it and that takes it
     * out on the next tick instead: until then it stands still and isn't one of the plot's mobs.
     */
    public static void turnAway(Mob mob) {
        mob.setNoAi(true);
        mob.addTag(TURNED_AWAY);
    }

    /** Whether the mob was turned away and is only waiting to be taken out. */
    public static boolean turnedAway(Mob mob) {
        return tags(mob).contains(TURNED_AWAY);
    }

    private static Set<String> tags(Mob mob) {
        //? if >=26.1 {
        /*return mob.entityTags();
        *///?} else {
        return mob.getTags();
        //?}
    }

    /**
     * Gives a frozen mob's saved data back the NoAI, Invulnerable, Silent and PersistenceRequired it had
     * before it was frozen, and leaves JES's tags out of it. Data of a mob never frozen is left alone.
     */
    public static void ownFlags(Mob mob, CompoundTag data) {
        Set<String> tags = tags(mob);
        if (!tags.contains(FROZEN)) {
            return;
        }
        for (Flag flag : FLAGS) {
            if (tags.contains(OWN + flag.key())) {
                data.putBoolean(flag.key(), true);
            } else {
                data.remove(flag.key());
            }
        }
        ListTag kept = new ListTag();
        for (String tag : tags) {
            if (!tag.startsWith(JustEnoughStructures.MOD_ID + ".")) {
                kept.add(StringTag.valueOf(tag));
            }
        }
        if (kept.isEmpty()) {
            data.remove("Tags");
        } else {
            data.put("Tags", kept);
        }
    }

    /** A flag freezing sets, by its key in a mob's saved data, and how to read the mob's own value. */
    private record Flag(String key, Predicate<Mob> has) {
    }
}
