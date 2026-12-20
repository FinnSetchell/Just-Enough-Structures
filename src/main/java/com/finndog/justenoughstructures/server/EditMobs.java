package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JustEnoughStructures;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;

/**
 * Mobs in the structure edit dimension stand still: each one the structure brings, as JES places it,
 * and each one a player adds with a spawn egg or /summon, is given no AI, can't be hurt and makes no
 * sound, so a pack maker can build around it. A mob that joins while the dimension itself ticks, as
 * a spawner's mobs and a slime's young do, is turned away, so spawners in the structure never fill the
 * plot; the dimension's void biome spawns nothing by itself. So are the items and experience that fall
 * out of a block JES itself replaces, as the loot of a chest another piece is placed over does. Called
 * from EditMobsMixin as an entity is added, on the server thread.
 *
 * <p>Every other entity a structure brings, as a painting, an item frame, an armour stand or a cart, is
 * frozen harder: it doesn't tick at all (EditTicksMixin), so it neither falls, drops off a wall a void
 * leaves bare, nor lets another mod change it in its tick. A mob still ticks, so one a player kills goes.
 */
public final class EditMobs {
    /** The tag on a frozen mob, and the start of the tags noting the flags it had of its own. */
    private static final String FROZEN = JustEnoughStructures.MOD_ID + ".frozen";
    private static final String OWN = JustEnoughStructures.MOD_ID + ".own.";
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
    /** The mobs the edit dimension took while JES placed something, while it notes them ({@link #joinedDuring}). */
    private static List<Mob> joined;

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

    /** Runs {@code place}, inside {@link #placing}, and gives back the mobs the edit dimension took meanwhile. */
    static List<Mob> joinedDuring(Runnable place) {
        List<Mob> was = joined;
        List<Mob> now = new ArrayList<>();
        joined = now;
        try {
            place.run();
        } finally {
            joined = was;
        }
        return now;
    }

    /** The level took an entity, as EditMobsMixin sees addEntity give back true: noted for {@link #joinedDuring} if it's a mob JES placed in the edit dimension. */
    public static void joined(Entity entity, Level level) {
        if (joined != null && placing && entity instanceof Mob mob && level.dimension().equals(EditPlots.LEVEL)) {
            joined.add(mob);
        }
    }

    /** Whether the edit dimension is in its own tick. */
    public static void ticking(boolean now) {
        ticking = now;
    }

    static boolean ticking() {
        return ticking;
    }

    /**
     * An entity being added to a level. Says whether it may be: in the edit dimension, not a mob added
     * while it ticks, other than as JES places a structure, nor what a block JES replaces drops. A mob
     * that may is frozen, and so is any other entity JES places with a structure.
     */
    public static boolean joining(Entity entity, Level level) {
        if (!level.dimension().equals(EditPlots.LEVEL)) {
            return true;
        }
        if ((entity instanceof ItemEntity || entity instanceof ExperienceOrb) && EditCopies.quiet()) {
            return false;
        }
        if (!(entity instanceof Mob mob)) {
            if (placing) {
                entity.addTag(FROZEN);
            }
            return true;
        }
        if (ticking && !placing) {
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

    private static Set<String> tags(Entity entity) {
        //? if >=26.1 {
        /*return entity.entityTags();
        *///?} else {
        return entity.getTags();
        //?}
    }

    /** Whether the edit dimension skips the entity's tick: one a structure brought that isn't a mob. Called for every entity ticked in it. */
    public static boolean still(Entity entity) {
        return !(entity instanceof Mob) && tags(entity).contains(FROZEN);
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
