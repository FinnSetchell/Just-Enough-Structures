package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootMath;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * Rolls loot tables on the server thread in the time its ticks leave over ({@link SpareTime}),
 * then hands {@code done} the items each one gave, and what the index lists each one gives that its
 * rolls give at most 0.1% of the time, never included ({@link LootIndex#tooRare}). The odds that
 * decides by are the ones the table's loot list then shows, so Found in and the loot list agree, even
 * for a table Loot Integrations adds to, whose picks no seed reaches. Loot modifiers and other mods' loot code run in
 * the rolls as they do when a chest is filled, and some of them touch the world, so the rolls can't
 * run on the index's thread. Stops once {@code stale} is true, without calling {@code done}.
 */
public final class IndexRolls implements SpareTime.Job {
    /**
     * The server's time one table's rolls take. A table some mod makes slow to roll stops there with
     * fewer, once it has {@link #LEAST_ROLLS}.
     */
    private static final long TABLE_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    /**
     * How many rolls a slow table gets though they take longer than that, up to {@link #SLOW_TABLE_NANOS}:
     * enough that an item of 1% is as good as never missed, so what they don't give can be left out as
     * too rare ({@link LootIndex#tooRare}).
     */
    private static final int LEAST_ROLLS = 1000;
    /** The most of the server's time a table gets for {@link #LEAST_ROLLS}. In a big modpack on a busy computer some take 11 seconds. */
    private static final long SLOW_TABLE_NANOS = TimeUnit.SECONDS.toNanos(15);
    /**
     * How many times each table is rolled first. A table whose first rolls fit what it gives worked out
     * ({@link LootMath#check}) has nothing changing it as it's rolled, so it's rolled no further: what it
     * can give is read from it, and its chances are worked out. The rest are rolled as many times as a
     * player's odds are ({@link LootOdds#FULL_ROLLS}), and those rolls are the odds players get.
     */
    private static final int FIRST_ROLLS = 32;

    private final MinecraftServer server;
    private final Iterator<ResourceLocation> tables;
    private final int count;
    private final BooleanSupplier stale;
    private final BiConsumer<Map<ResourceLocation, Set<ResourceLocation>>, Map<ResourceLocation, Set<ResourceLocation>>> done;
    private final Map<ResourceLocation, Set<ResourceLocation>> seen = new TreeMap<>();
    /** Each table's odds as its loot list shows them, which decide what the index leaves out. */
    private final Map<ResourceLocation, LootOdds> shown = new TreeMap<>();
    /** The tables other mods' code changes as they're rolled, which are rolled in full. */
    private final LootHooks.Found hooks;
    /** What the index lists each table gives before these rolls. */
    private final Map<ResourceLocation, Set<ResourceLocation>> read;
    private final long started = System.nanoTime();
    /** Whether odds kept for players from an earlier start are used instead of rolling. */
    private final boolean reuseKept;
    /** Each table rolled, and whether it was rolled in full rather than stopped after its first rolls. */
    private final Map<ResourceLocation, Boolean> inFull = new TreeMap<>();
    private int stoppedEarly;
    private int reused;
    private ResourceLocation table;
    private LootRolls.Roller roller;
    /** Whether {@link #roller} is the table's first {@link #FIRST_ROLLS}. */
    private boolean first;
    private long tableNanos;
    private long rollingNanos;
    private int rolls;

    IndexRolls(MinecraftServer server, Set<ResourceLocation> tables, LootIndex read, BooleanSupplier stale,
               BiConsumer<Map<ResourceLocation, Set<ResourceLocation>>, Map<ResourceLocation, Set<ResourceLocation>>> done) {
        this(server, tables, read, LootHooks.find(server), true, stale, done);
    }

    IndexRolls(MinecraftServer server, Set<ResourceLocation> tables, LootIndex read, LootHooks.Found hooks, boolean reuseKept,
               BooleanSupplier stale, BiConsumer<Map<ResourceLocation, Set<ResourceLocation>>, Map<ResourceLocation, Set<ResourceLocation>>> done) {
        this.server = server;
        this.hooks = hooks;
        this.reuseKept = reuseKept;
        this.read = read.itemsByTable();
        this.tables = new ArrayList<>(tables).iterator();
        this.count = tables.size();
        this.stale = stale;
        this.done = done;
    }

    @Override
    public boolean work(long nanos) {
        if (stale.getAsBoolean()) {
            return true;
        }
        long sliceStarted = System.nanoTime();
        long left;
        while ((left = nanos - (System.nanoTime() - sliceStarted)) > 0) {
            if (table == null) {
                if (!tables.hasNext()) {
                    rollingNanos += System.nanoTime() - sliceStarted;
                    JesLog.debug("Rolled {} loot tables {} times in all for the loot index, in {} ms of the server's time over {} ms; "
                                    + "{} stopped after their first {} rolls fit what they give, {} named by other mods' loot code{}; "
                                    + "{} kept from an earlier start",
                            count, rolls, rollingNanos / 1_000_000L, (System.nanoTime() - started) / 1_000_000L, stoppedEarly, FIRST_ROLLS,
                            hooks.tables().size(), hooks.anyTable() ? ", which may change any table" : "", reused);
                    done.accept(seen, tooRare());
                    return true;
                }
                table = tables.next();
                roller = null;
                tableNanos = 0;
            }
            long before = System.nanoTime();
            boolean finished;
            boolean broke = false;
            try {
                if (roller == null) {
                    LootOdds kept = reuseKept ? OddsStore.forPlayers(server, table) : null;
                    if (kept != null) {
                        // Rolled before, as it is now, on an earlier start, as the odds players get: those
                        // rolls are used again, as a player asking for its odds gets them from OddsStore too.
                        reused++;
                        seen.put(table, itemsOf(kept));
                        shown.put(table, kept);
                        table = null;
                        continue;
                    }
                    // From the seed and in the level the odds are rolled with. A table other mods' code
                    // changes as it's rolled is rolled in full from the start.
                    first = !hooks.touches(table);
                    roller = new LootRolls.Roller(LootRolls.level(server), table, first ? FIRST_ROLLS : LootOdds.FULL_ROLLS, table.hashCode());
                }
                finished = roller.rollFor(Math.min(left, limit(roller.done()) - tableNanos));
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                // The roller leaves out a roll that throws and goes on, so this is JES's own code failing.
                // What it found so far stops short, so it isn't kept, and the table is rolled again next time.
                JesLog.warnOnce("index-roll:" + table, "Rolling the loot table {} for the loot index broke off, so it's rolled again next time", table, e);
                finished = true;
                broke = true;
            }
            tableNanos += System.nanoTime() - before;
            if (first && finished && !broke) {
                if (!LootMath.check(server, roller.odds()).fits()) {
                    // Something may change the table as it's rolled: rolled in full, from the same
                    // seed, so the first rolls are among them.
                    roller = new LootRolls.Roller(LootRolls.level(server), table, LootOdds.FULL_ROLLS, table.hashCode());
                    first = false;
                    continue;
                }
                stoppedEarly++;
            }
            if (finished || tableNanos >= limit(roller.done())) {
                if (!broke) {
                    LootOdds odds = roller.odds();
                    // Where the rolls fit what the table gives, its chances are worked out from it, and
                    // players get those without the table being rolled again for them. Not where the odds
                    // show items as these few rolls gave them, like the kinds of potion and book: a player's
                    // odds roll the table in full, which lists every kind and each named item as it comes,
                    // with the same chances worked out. Where they don't fit, these full rolls are what a
                    // player's odds would be, so players get them: something may change the table at random
                    // as it's rolled, and its loot list then shows what Found in went by.
                    LootMath.Checked checked = LootMath.check(server, odds);
                    LootOdds players = checked.fits() ? checked.odds() : odds;
                    boolean forPlayers = !checked.fits() || !checked.variants();
                    if (forPlayers) {
                        JesServer.keepOdds(players);
                    }
                    OddsStore.keep(server, forPlayers ? players : odds, forPlayers);
                    inFull.put(table, !first);
                    rolls += odds.rolls();
                    seen.put(table, itemsOf(odds));
                    shown.put(table, players);
                }
                table = null;
            }
        }
        rollingNanos += System.nanoTime() - sliceStarted;
        return false;
    }

    /** The most of the server's time a table's rolls take, once it has had this many. */
    public static long limit(int rolls) {
        return rolls < LEAST_ROLLS ? SLOW_TABLE_NANOS : TABLE_NANOS;
    }

    /**
     * Rolls these tables as the loot index does, in the server's spare time, with {@code hooks} for what
     * other mods' code changes as tables are rolled and without odds kept from before, then hands
     * {@code done} each table rolled and whether it was rolled in full rather than stopped after its
     * first rolls. Test hook. Server thread only.
     */
    public static void rollAsTheIndexDoes(MinecraftServer server, Set<ResourceLocation> tables, LootHooks.Found hooks,
                                          Consumer<Map<ResourceLocation, Boolean>> done) {
        IndexRolls[] job = new IndexRolls[1];
        job[0] = new IndexRolls(server, tables, new LootIndex(Map.of(), Map.of()), hooks, false, () -> !server.isRunning(),
                (seen, never) -> done.accept(job[0].inFull));
        SpareTime.add(server, job[0]);
    }

    /**
     * For each table rolled, what the index will list it gives that its odds give at most 0.1% of the
     * time, where that's anything: what reading it shows, what its rolls gave, and what Loot
     * Integrations rolls into it from tables whose rolls here gave more ({@link LootIndex#withItems}).
     */
    private Map<ResourceLocation, Set<ResourceLocation>> tooRare() {
        Map<ResourceLocation, Set<ResourceLocation>> out = new TreeMap<>();
        shown.forEach((table, odds) -> {
            Set<ResourceLocation> listed = new HashSet<>(read.getOrDefault(table, Set.of()));
            listed.addAll(seen.getOrDefault(table, Set.of()));
            hooks.integrations().addFrom(table, source -> seen.getOrDefault(source, Set.of()), listed);
            Set<ResourceLocation> left = LootIndex.tooRare(listed, odds);
            if (!left.isEmpty()) {
                out.put(table, left);
            }
        });
        return out;
    }

    /** The items a table's odds list. */
    private static Set<ResourceLocation> itemsOf(LootOdds odds) {
        Set<ResourceLocation> items = new TreeSet<>();
        for (LootOdds.Row row : odds.rows()) {
            items.add(BuiltInRegistries.ITEM.getKey(row.example().getItem()));
        }
        return items;
    }
}
