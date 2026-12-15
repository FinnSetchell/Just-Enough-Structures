package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootMath;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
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
 * rolls never gave ({@link LootIndex#neverRolled}). Loot modifiers and other mods' loot code run in
 * the rolls as they do when a chest is filled, and some of them touch the world, so the rolls can't
 * run on the index's thread. Stops once {@code stale} is true, without calling {@code done}.
 */
public final class IndexRolls implements SpareTime.Job {
    /**
     * How many times each loot table is rolled for the index. The odds players see are rolled more
     * times from the same seed in the same level, so whatever these rolls find has a chance there too,
     * unless the table reads something that changed in between, like the weather.
     */
    private static final int ROLLS = 500;
    /** The most of the server's time one table's rolls take. A table some mod makes slow to roll gets fewer. */
    private static final long TABLE_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    /**
     * How many times each table is rolled first. A table whose first rolls fit what it gives worked out
     * ({@link LootMath#check}) has nothing changing it as it's rolled, so it's rolled no further: what it
     * can give is read from it, and its chances are worked out. The rest are rolled {@link #ROLLS} times.
     */
    private static final int FIRST_ROLLS = 32;

    private final MinecraftServer server;
    private final Iterator<ResourceLocation> tables;
    private final int count;
    private final BooleanSupplier stale;
    private final BiConsumer<Map<ResourceLocation, Set<ResourceLocation>>, Map<ResourceLocation, Set<ResourceLocation>>> done;
    private final Map<ResourceLocation, Set<ResourceLocation>> seen = new TreeMap<>();
    /** What the index lists each table gives that its rolls never gave, where that's anything. */
    private final Map<ResourceLocation, Set<ResourceLocation>> never = new TreeMap<>();
    /** The tables other mods' code changes as they're rolled, which are rolled in full. */
    private final LootHooks.Found hooks;
    /** What the index lists each table gives before these rolls. */
    private final Map<ResourceLocation, Set<ResourceLocation>> read;
    private final long started = System.nanoTime();
    /** Whether odds kept from an earlier start are used instead of rolling. */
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
        // Tables Loot Integrations adds to go last, after the tables it rolls into them (givesOnlyListed).
        List<ResourceLocation> ordered = new ArrayList<>(tables);
        ordered.sort(Comparator.comparing(hooks::listed));
        this.tables = ordered.iterator();
        this.count = tables.size();
        this.stale = stale;
        this.done = done;
    }

    /**
     * Whether a table Loot Integrations adds to gave nothing in its first rolls that the index
     * doesn't list already: what reading it shows, and what the tables Loot Integrations rolls into
     * it give, including what their own rolls here found, like loot modifiers' items.
     */
    private boolean givesOnlyListed(ResourceLocation table, LootOdds odds) {
        Set<ResourceLocation> listed = new HashSet<>(read.getOrDefault(table, Set.of()));
        hooks.integrations().addFrom(table, source -> seen.getOrDefault(source, Set.of()), listed);
        return listed.containsAll(itemsOf(odds));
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
                                    + "{} stopped after their first {} rolls fit what they give, {} named by other mods' loot code{}, {} with what "
                                    + "Loot Integrations adds listed; {} kept from an earlier start",
                            count, rolls, rollingNanos / 1_000_000L, (System.nanoTime() - started) / 1_000_000L, stoppedEarly, FIRST_ROLLS,
                            hooks.tables().size(), hooks.anyTable() ? ", which may change any table" : "",
                            hooks.integrations().map().keySet().stream().filter(hooks::listed).count(), reused);
                    done.accept(seen, never);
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
                    LootOdds kept = reuseKept ? OddsStore.any(server, table) : null;
                    if (kept != null) {
                        // Rolled before, as it is now, on an earlier start: those rolls are used again. A
                        // player asking for its odds gets them from OddsStore too, if they're good enough.
                        reused++;
                        seen.put(table, itemsOf(kept));
                        noteNever(table, kept);
                        table = null;
                        continue;
                    }
                    // From the seed and in the level the odds are rolled with. A table other mods' code
                    // changes as it's rolled is rolled in full from the start.
                    first = !hooks.touches(table);
                    roller = new LootRolls.Roller(LootRolls.level(server), table, first ? FIRST_ROLLS : ROLLS, table.hashCode());
                }
                finished = roller.rollFor(Math.min(left, TABLE_NANOS - tableNanos));
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                // The roller leaves out a roll that throws and goes on, so this is JES's own code failing.
                // What it found so far stops short, so it isn't kept, and the table is rolled again next time.
                JesLog.warnOnce("index-roll:" + table, "Rolling the loot table {} for the loot index broke off, so it's rolled again next time", table, e);
                finished = true;
                broke = true;
            }
            tableNanos += System.nanoTime() - before;
            if (first && finished && !broke) {
                if (hooks.listed(table) ? !givesOnlyListed(table, roller.odds()) : !LootMath.check(server, roller.odds()).fits()) {
                    // Something may change the table as it's rolled: rolled in full, from the same
                    // seed, so the first rolls are among them.
                    roller = new LootRolls.Roller(LootRolls.level(server), table, ROLLS, table.hashCode());
                    first = false;
                    continue;
                }
                stoppedEarly++;
            }
            if (finished || tableNanos >= TABLE_NANOS) {
                if (!broke) {
                    LootOdds odds = roller.odds();
                    // Where the rolls fit what the table gives, its chances are worked out from it, and
                    // players get those without the table being rolled again for them. Not where the odds
                    // show items as these few rolls gave them, like the kinds of potion and book: a player's
                    // odds roll the table in full, which lists every kind and each named item as it comes.
                    LootMath.Checked checked = LootMath.check(server, odds);
                    boolean forPlayers = checked.fits() && !checked.variants();
                    if (forPlayers) {
                        JesServer.keepOdds(checked.odds());
                    }
                    OddsStore.keep(server, forPlayers ? checked.odds() : odds, forPlayers);
                    inFull.put(table, !first);
                    rolls += odds.rolls();
                    seen.put(table, itemsOf(odds));
                    noteNever(table, odds, checked.fits() ? checked.odds() : odds);
                }
                table = null;
            }
        }
        rollingNanos += System.nanoTime() - sliceStarted;
        return false;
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
     * Notes what the index lists a table gives that these odds of it never gave. Not for a table Loot
     * Integrations adds to: it picks what to add at random each roll, and in the real chest's place,
     * so the index lists what it can add rather than what these rolls gave.
     */
    private void noteNever(ResourceLocation table, LootOdds... odds) {
        if (!hooks.integrations().sourcesOf(table).isEmpty()) {
            return;
        }
        Set<ResourceLocation> left = LootIndex.neverRolled(read.getOrDefault(table, Set.of()), odds);
        if (!left.isEmpty()) {
            never.put(table, left);
        }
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
