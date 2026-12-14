package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.loot.LootIntegrations;
import com.finndog.justenoughstructures.loot.LootMath;
import com.finndog.justenoughstructures.loot.LootModifiers;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import com.finndog.justenoughstructures.loot.LootTables;
import com.finndog.justenoughstructures.server.IndexRolls;
import com.finndog.justenoughstructures.server.LootHooks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Chances worked out from a loot table match the game's own rolls of it ({@link LootMath}), on every
 * build's shape of loot table: every vanilla chest table, and the test mod's table of alternatives,
 * groups, sequences, a table within a table, counts that can go below 0 and a pool that only sometimes
 * rolls. Each table is rolled as the odds roll it, and an item's count of rolls is binomial, so one is
 * wrong only when that count is less likely than {@link #UNLIKELY} given the worked-out chance: with a
 * thousand or so items checked, a right answer fails about once in a thousand runs of this test.
 */
public final class LootMathTests {
    private static final ResourceLocation WORKED_OUT = Ids.parse("justenoughstructures_gametest:chests/worked_out");
    /** The test mod's small tables whose chances are known exactly. */
    private static final ResourceLocation EXACT = Ids.parse("justenoughstructures_gametest:chests/exact");
    private static final ResourceLocation EXACT_FUNCTIONS = Ids.parse("justenoughstructures_gametest:chests/exact_functions");
    private static final ResourceLocation EXACT_REFERENCE = Ids.parse("justenoughstructures_gametest:chests/exact_reference");
    /** The test mod's table of a porkchop smelted, which can't be worked out, as nothing tells what smelting gives. */
    private static final ResourceLocation NOT_WORKED_OUT = Ids.parse("justenoughstructures_gametest:chests/not_worked_out");
    /**
     * The game keeps a chance such as 0.3 as a float, 0.300000012, and rolls with that, so answers are
     * exact to a float's precision.
     */
    private static final double EXACTLY = 1e-6;
    private static final int ROLLS = 3000;
    private static final double UNLIKELY = 1e-6;

    private LootMathTests() {
    }

    public static void workedOutChancesMatchRolls(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        // The test mod adds a nether star to every ice box as it's rolled (everywhere but Fabric before
        // 26.1), which the table can't show: such tables are what JES still rolls. So it's left out here.
        ResourceLocation changedByCode = Ids.parse("chests/ancient_city_ice_box");
        List<ResourceLocation> tables = new ArrayList<>();
        for (ResourceLocation id : LootTables.tableIds(server)) {
            if (id.getNamespace().equals("minecraft") && id.getPath().startsWith("chests/") && !id.equals(changedByCode)) {
                tables.add(id);
            }
        }
        helper.assertTrue(tables.size() > 30, "only " + tables.size() + " vanilla chest tables are loaded");
        helper.assertTrue(LootRolls.exists(LootRolls.level(server), WORKED_OUT), WORKED_OUT + " isn't loaded");
        tables.add(WORKED_OUT);
        // The exact tables' answers are the game's too.
        tables.add(EXACT);
        //? if >=26.1 {
        /*tables.add(EXACT_FUNCTIONS);
        *///?}
        List<String> wrong = new ArrayList<>();
        int checked = 0;
        // Its carrot only comes killed by a player, which a chest never is: listed, the table's conditions weren't read.
        helper.assertFalse(LootMath.of(server, WORKED_OUT).items().containsKey(Ids.parse("carrot")),
                WORKED_OUT + " gives a carrot worked out, so the game left its conditions out: it isn't in this build's shape");
        for (ResourceLocation table : tables) {
            LootMath.Result math = LootMath.of(server, table);
            if (!math.exact()) {
                wrong.add(table + " has parts that can't be worked out: " + math.unknown());
                continue;
            }
            LootOdds odds = LootRolls.odds(LootRolls.level(server), table, ROLLS, table.hashCode());
            Map<ResourceLocation, Integer> hits = new HashMap<>();
            for (LootOdds.Row row : odds.rows()) {
                hits.put(BuiltInRegistries.ITEM.getKey(row.example().getItem()), row.hits());
            }
            for (ResourceLocation item : hits.keySet()) {
                if (!math.items().containsKey(item)) {
                    wrong.add(table + " rolled " + item + " " + hits.get(item) + " times, which it can't give worked out");
                }
            }
            for (Map.Entry<ResourceLocation, LootMath.Stat> e : math.items().entrySet()) {
                checked++;
                int n = hits.getOrDefault(e.getKey(), 0);
                double tail = LootMath.tail(n, odds.rolls(), e.getValue().chance());
                if (tail < UNLIKELY) {
                    wrong.add(String.format("%s gives %s in %d of %d rolls, worked out as %.4f", table, e.getKey(), n, odds.rolls(),
                            e.getValue().chance()));
                }
            }
            double emptyTail = LootMath.tail(odds.emptyRolls(), odds.rolls(), math.empty());
            if (emptyTail < UNLIKELY) {
                wrong.add(String.format("%s gave nothing in %d of %d rolls, worked out as %.4f", table, odds.emptyRolls(), odds.rolls(), math.empty()));
            }
        }
        JustEnoughStructures.LOGGER.info("Worked out {} tables' chances and checked {} items against {} rolls each", tables.size(), checked, ROLLS);
        helper.assertTrue(wrong.isEmpty(), wrong.size() + " wrong: " + String.join("; ", wrong.subList(0, Math.min(8, wrong.size()))));
        helper.succeed();
    }

    /**
     * Chances worked out exactly, to {@link #EXACTLY}, from the test mod's small tables, each pool of
     * which gives its own items, so each answer can be worked out by hand: weights, alternatives with a
     * chance, a count from -1 to 2, binomial rolls, a count limited, tags given whole and expanded, any_of,
     * all_of, inverted, table_bonus without a tool, and a pool that only sometimes rolls. From 26.1 also
     * set_item, discard and sequence: 1.21.1 has no discard, so it can't load that table. Every build's shape of table is loaded, so a table the game reads
     * differently from how it's written, as 26.3 does, fails here too.
     */
    public static void workedOutChancesAreExact(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        List<String> wrong = new ArrayList<>();
        LootMath.Result exact = LootMath.of(server, EXACT);
        expect(wrong, EXACT, exact, "apple", 0.125, 0.125, 1, 1);
        expect(wrong, EXACT, exact, "carrot", 0.375, 0.375, 1, 1);
        expect(wrong, EXACT, exact, "diamond", 0.3, 0.3, 1, 1);
        expect(wrong, EXACT, exact, "emerald", 0.35, 0.35, 1, 1);
        // A count of -1 or 0 gives nothing, so 1 and 2 come a quarter of the time each.
        expect(wrong, EXACT, exact, "bread", 0.5, 0.75, 1, 2);
        // Rolled 0, 1 or 2 times, a quarter, a half and a quarter of the time.
        expect(wrong, EXACT, exact, "gold_ingot", 0.75, 1, 1, 2);
        expect(wrong, EXACT, exact, "iron_ingot", 0.5, 1.5, 3, 3);
        expect(wrong, EXACT, exact, "cookie", 0.25, 0.25, 1, 1);
        expect(wrong, EXACT, exact, "cake", 0.25, 0.25, 1, 1);
        expect(wrong, EXACT, exact, "stick", 0.5, 0.5, 1, 1);
        expect(wrong, EXACT, exact, "string", 0.5, 0.5, 1, 1);
        expect(wrong, EXACT, exact, "coal", 0.75, 0.75, 1, 1);
        expect(wrong, EXACT, exact, "charcoal", 0.2, 0.2, 1, 1);
        expect(wrong, EXACT, exact, "flint", 0.75, 0.75, 1, 1);
        expect(wrong, EXACT, exact, "feather", 0.3, 0.3, 1, 1);
        expectOnly(wrong, EXACT, exact, 15);
        // Each pool's chance of nothing: the weights' empty, the alternatives', the count's, the binomial's,
        // the pool's own chance (iron), the tag's empty, the pool's own chance (tag whole), any_of's,
        // all_of's, inverted's and table_bonus's.
        expectEmpty(wrong, EXACT, exact, 0.5 * 0.35 * 0.5 * 0.25 * 0.5 * 0.5 * 0.5 * 0.25 * 0.8 * 0.25 * 0.7);
        //? if >=26.1 {
        /*LootMath.Result functions = LootMath.of(server, EXACT_FUNCTIONS);
        expect(wrong, EXACT_FUNCTIONS, functions, "carrot", 1, 1, 1, 1);
        expect(wrong, EXACT_FUNCTIONS, functions, "bread", 0.6, 0.6, 1, 1);
        expect(wrong, EXACT_FUNCTIONS, functions, "emerald", 1, 2, 2, 2);
        expectOnly(wrong, EXACT_FUNCTIONS, functions, 3);
        expectEmpty(wrong, EXACT_FUNCTIONS, functions, 0);
        *///?}
        helper.assertTrue(wrong.isEmpty(), wrong.size() + " wrong: " + String.join("; ", wrong));
        helper.succeed();
    }

    //? if >=1.21 {
    /*/^*
     * A condition given as a predicate's id, as tables can on later versions, is worked out as the
     * predicate it names, or the table is left to rolls: never worked out as if it always passed. A
     * version that doesn't take an id there doesn't load the table, which then gives nothing.
     ^/
    public static void conditionsNamedByIdAreRightOrLeftToRolls(GameTestHelper helper) {
        LootMath.Result math = LootMath.of(helper.getLevel().getServer(), EXACT_REFERENCE);
        LootMath.Stat diamond = math.items().get(Ids.parse("diamond"));
        if (math.exact() && diamond == null && Math.abs(math.empty() - 1) <= EXACTLY) {
            JustEnoughStructures.LOGGER.info("In the test of conditions named by id: this version didn't load {}", EXACT_REFERENCE);
        } else {
            helper.assertTrue(!math.exact() || diamond != null && Math.abs(diamond.chance() - 0.5) <= EXACTLY, EXACT_REFERENCE
                    + "'s diamond, under a predicate named by its id that passes half the time, was worked out as coming "
                    + (diamond == null ? 0 : diamond.chance()) + " of the time");
        }
        helper.succeed();
    }
    *///?}

    private static void expect(List<String> wrong, ResourceLocation table, LootMath.Result math, String item, double chance, double mean, int min, int max) {
        if (!math.exact()) {
            wrong.add(table + " has parts that can't be worked out: " + math.unknown());
            return;
        }
        LootMath.Stat stat = math.items().get(Ids.parse(item));
        if (stat == null) {
            wrong.add(table + " gives no " + item + " worked out");
        } else if (Math.abs(stat.chance() - chance) > EXACTLY || Math.abs(stat.mean() - mean) > EXACTLY || stat.min() != min || stat.max() != max) {
            wrong.add(String.format("%s gives %s %.9f of the time, %.9f on average, %d to %d, not %.9f, %.9f, %d to %d", table, item,
                    stat.chance(), stat.mean(), stat.min(), stat.max(), chance, mean, min, max));
        }
    }

    private static void expectOnly(List<String> wrong, ResourceLocation table, LootMath.Result math, int items) {
        if (math.items().size() != items) {
            wrong.add(table + " gives " + math.items().keySet() + " worked out, not " + items + " items");
        }
    }

    private static void expectEmpty(List<String> wrong, ResourceLocation table, LootMath.Result math, double empty) {
        if (Math.abs(math.empty() - empty) > EXACTLY) {
            wrong.add(String.format("%s gives nothing %.9f of the time, not %.9f", table, math.empty(), empty));
        }
    }

    /**
     * Odds rolled for a table nothing changes as it's rolled come back with the worked-out chances, the
     * rolled examples and their enchantments. Odds with an item the table can't give, as a loot modifier
     * would add, stay as rolled.
     */
    public static void workedOutOddsReplaceRolledOnesOnlyWhenTheyFit(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation pyramid = Ids.parse("chests/desert_pyramid");
        LootOdds rolled = LootRolls.odds(LootRolls.level(server), pyramid, 2000, pyramid.hashCode());
        LootOdds worked = LootMath.withWorkedOutChances(server, rolled);
        helper.assertTrue(worked.workedOut(), pyramid + "'s odds weren't worked out");
        helper.assertTrue(worked.rolls() == LootMath.WORKED_OUT_ROLLS, pyramid + "'s worked-out odds are out of " + worked.rolls());
        LootOdds.Row book = worked.rows().stream().filter(r -> r.example().getItem() == Items.ENCHANTED_BOOK).findFirst().orElse(null);
        helper.assertTrue(book != null && !book.variants().isEmpty(), "the worked-out enchanted book lost the enchantments its rolls came with");
        List<LootOdds.Row> plusOne = new ArrayList<>(rolled.rows());
        plusOne.add(new LootOdds.Row(new ItemStack(Items.NETHER_STAR), 7, 7, 1, 1, new java.util.TreeMap<>()));
        LootOdds changed = new LootOdds(pyramid, rolled.rolls(), rolled.emptyRolls(), plusOne, 0);
        helper.assertFalse(LootMath.withWorkedOutChances(server, changed).workedOut(),
                "odds with an item the table can't give were worked out anyway");
        helper.succeed();
    }

    /**
     * The loot index's roll step, with no mod's code said to change a table but one: a table whose first
     * rolls fit what it gives worked out is rolled no further, one that can't be worked out is rolled in
     * full after its first rolls, and the one named is rolled in full from the start. Given its hooks, so
     * this runs on every build whatever the test game's mods do: from 26.1 the test mod listens to
     * Fabric's drops event, which makes every table count as changed.
     */
    public static void indexRollsInFullOnlyWhatItCantWorkOut(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        LootHooks.Found hooks = new LootHooks.Found(Set.of(WORKED_OUT), false, LootIntegrations.Listing.NONE, LootModifiers.Listing.NONE);
        AtomicReference<Map<ResourceLocation, Boolean>> inFull = new AtomicReference<>();
        IndexRolls.rollAsTheIndexDoes(server, Set.of(EXACT, NOT_WORKED_OUT, WORKED_OUT), hooks, inFull::set);
        helper.succeedWhen(() -> {
            Map<ResourceLocation, Boolean> rolled = inFull.get();
            helper.assertTrue(rolled != null, "the tables haven't all been rolled yet");
            helper.assertTrue(Boolean.FALSE.equals(rolled.get(EXACT)), EXACT + "'s first rolls fit what it gives, yet it was " + how(rolled.get(EXACT)));
            helper.assertTrue(Boolean.TRUE.equals(rolled.get(NOT_WORKED_OUT)), NOT_WORKED_OUT + " can't be worked out, yet it was " + how(rolled.get(NOT_WORKED_OUT)));
            helper.assertTrue(Boolean.TRUE.equals(rolled.get(WORKED_OUT)), WORKED_OUT + " is named as changed by mod code, yet it was " + how(rolled.get(WORKED_OUT)));
        });
    }

    /**
     * A table Loot Integrations adds to is rolled no further than its first rolls when they give only what
     * the index lists, and in full when they give more. Here the index lists nothing, so the first is a
     * table that gives nothing itself.
     */
    public static void indexRollsInFullWhatGivesMoreThanListed(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation empty = Ids.parse("justenoughstructures_gametest:chests/empty");
        LootIntegrations.Listing listing = new LootIntegrations.Listing(Map.of(EXACT, List.of(new LootIntegrations.Source(empty, 1)),
                empty, List.of(new LootIntegrations.Source(NOT_WORKED_OUT, 1))), Set.of());
        LootHooks.Found hooks = new LootHooks.Found(Set.of(), false, listing, LootModifiers.Listing.NONE);
        AtomicReference<Map<ResourceLocation, Boolean>> inFull = new AtomicReference<>();
        IndexRolls.rollAsTheIndexDoes(server, Set.of(EXACT, empty, NOT_WORKED_OUT), hooks, inFull::set);
        helper.succeedWhen(() -> {
            Map<ResourceLocation, Boolean> rolled = inFull.get();
            helper.assertTrue(rolled != null, "the tables haven't all been rolled yet");
            helper.assertTrue(Boolean.TRUE.equals(rolled.get(EXACT)), EXACT + " gives more than is listed, yet it was " + how(rolled.get(EXACT)));
            helper.assertTrue(Boolean.FALSE.equals(rolled.get(empty)), empty + " gives nothing that isn't listed, yet it was " + how(rolled.get(empty)));
        });
    }

    /** JES's own code failing on one table keeps no rolls of it, and the other tables are still rolled. */
    public static void indexRollsGoOnAfterOneThatBreaks(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        AtomicBoolean breaks = new AtomicBoolean();
        Set<ResourceLocation> named = new HashSet<>() {
            @Override
            public boolean contains(Object table) {
                if (breaks.get() && EXACT.equals(table)) {
                    throw new IllegalStateException("broken for the test");
                }
                return super.contains(table);
            }
        };
        LootHooks.Found hooks = new LootHooks.Found(named, false, LootIntegrations.Listing.NONE, LootModifiers.Listing.NONE);
        AtomicReference<Map<ResourceLocation, Boolean>> inFull = new AtomicReference<>();
        IndexRolls.rollAsTheIndexDoes(server, Set.of(EXACT, NOT_WORKED_OUT), hooks, inFull::set);
        // The tables are put in order first, which asks too; they're rolled from the next tick on.
        breaks.set(true);
        helper.succeedWhen(() -> {
            Map<ResourceLocation, Boolean> rolled = inFull.get();
            helper.assertTrue(rolled != null, "the tables haven't all been rolled yet");
            helper.assertTrue(rolled.keySet().equals(Set.of(NOT_WORKED_OUT)), "rolls were kept of " + rolled.keySet() + ", not only of the table that didn't break");
        });
    }

    private static String how(Boolean inFull) {
        return inFull == null ? "not rolled" : inFull ? "rolled in full" : "stopped after its first rolls";
    }

    /**
     * With no mod in the game that changes loot as it's rolled, nothing is named on Fabric, where Porting
     * Lib's and Loot Integrations' lists are read. From 26.1 the test mod listens to Fabric's drops event,
     * which can change any table; looked at again with no listener, no table is. On Forge and NeoForge the
     * test mod's ice-box loot modifier names its table only in its code, so any table may be changed, and
     * every table is rolled in full.
     */
    public static void lootHooksFoundInModsLists(GameTestHelper helper) {
        LootHooks.Found found = LootHooks.find(helper.getLevel().getServer());
        //? if fabric {
        helper.assertTrue(found.tables().isEmpty(), "with no loot-changing mod, these tables were said to be changed: " + found.tables());
        //?}
        //? if fabric && >=26.1 {
        /*helper.assertTrue(found.anyTable(), "the test mod listens to Fabric's drops event, yet no table was said to be changed as it's rolled");
        LootHooks.Found unheard = withoutDropsListeners(() -> LootHooks.find(helper.getLevel().getServer()));
        helper.assertFalse(unheard.anyTable(), "with nothing listening to Fabric's drops event, any table was said to be changed as it's rolled");
        *///?} else if fabric {
        helper.assertFalse(found.anyTable(), "with no loot-changing mod, any table was said to be changed as it's rolled");
        //?} else {
        /*helper.assertTrue(found.anyTable(), "the test mod's ice-box loot modifier names no table, yet no table was said to be changed");
        *///?}
        helper.succeed();
    }

    //? if fabric && >=26.1 {
    /*/^* Runs {@code then} with Fabric's drops event's listeners out of its list, as if none had listened, and puts them back. ^/
    private static <T> T withoutDropsListeners(java.util.function.Supplier<T> then) {
        Object event = net.fabricmc.fabric.api.loot.v3.LootTableEvents.MODIFY_DROPS;
        try {
            java.lang.reflect.Field handlers = null;
            for (Class<?> c = event.getClass(); c != null && handlers == null; c = c.getSuperclass()) {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    if (f.getName().equals("handlers")) {
                        handlers = f;
                    }
                }
            }
            if (handlers == null) {
                throw new AssertionError("Fabric's drops event has no list of listeners to empty");
            }
            handlers.setAccessible(true);
            Object listening = handlers.get(event);
            handlers.set(event, java.lang.reflect.Array.newInstance(listening.getClass().getComponentType(), 0));
            try {
                return then.get();
            } finally {
                handlers.set(event, listening);
            }
        } catch (IllegalAccessException e) {
            throw new AssertionError("couldn't empty the drops event's list of listeners", e);
        }
    }
    *///?}
}
