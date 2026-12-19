package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.compat.foundin.FoundInRecipe;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.lootintegrations.loot.GlobalLootModifierIntegration;
import com.lootintegrations.loot.LootModifierManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Found in leaves a structure out for an item its loot gives at most 0.1% of the time, never included,
 * as most players don't need to know of it: the loot index leaves the item out of the tables that give
 * it that rarely, going by the odds the structure's own loot list shows. An item one of the
 * structure's tables gives more often stays.
 */
public final class NeverRolledTests {
    private static final ResourceLocation STRUCTURE = Ids.of("justenoughstructures_gametest", "never_rolled_tower");
    /** Gives a stick, and names an eye of ender that a chance of nothing keeps out of every roll. */
    private static final ResourceLocation NEVER = Ids.of("justenoughstructures_gametest", "chests/never_rolled");
    /** A diamond once in 5,000 rolls. */
    private static final ResourceLocation RARE = Ids.of("justenoughstructures_gametest", "chests/rare_loot");
    /** A diamond once in 1,000 rolls, 0.1% itself, and an emerald twice in 1,000. */
    private static final ResourceLocation CUT = Ids.of("justenoughstructures_gametest", "chests/found_in_cut");
    /**
     * A stick, with what Loot Integrations picks from {@link #SOURCE} listed, as Integrated Villages'
     * Pirate Village chests get End Remastered's eyes through its categories. The stand-in for Loot
     * Integrations adds none, so the rolls never give them, and they're left out as any item is that
     * rolls never give. The real mod's picks are checked in RealLootIntegrationsTests.
     */
    private static final ResourceLocation INTEGRATED = Ids.of("justenoughstructures_gametest", "chests/integrated_chest");
    /** An eye of ender 30% of the time, as End Remastered adds its eyes to vanilla chests. */
    private static final ResourceLocation SOURCE = Ids.of("justenoughstructures_gametest", "chests/integrated_source");
    private static final ResourceLocation EYE = Ids.parse("ender_eye");
    private static final ResourceLocation STICK = Ids.parse("stick");
    private static final ResourceLocation DIAMOND = Ids.parse("diamond");
    private static final ResourceLocation EMERALD = Ids.parse("emerald");

    private NeverRolledTests() {
    }

    /**
     * After the loot index's rolls, the eyes and both diamonds are out of the index and its Found in
     * rows, and kept out with the scan, so a later start's index leaves them out too. The stick and
     * the emerald stay.
     */
    public static void indexLeavesOutRareLoot(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureScan scan = StructureScan.of(Map.of(STRUCTURE, Set.of(NEVER, RARE, CUT, INTEGRATED)), Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), "", Map.of());
        Map<ResourceLocation, List<GlobalLootModifierIntegration>> map = LootModifierManager.lootOptionsMap;
        map.put(INTEGRATED, List.of(new GlobalLootModifierIntegration(SOURCE, Map.of(INTEGRATED, 2))));
        AtomicReference<LootIndexStore.Rolls> done = new AtomicReference<>();
        try {
            LootIndex before = LootIndex.of(server, scan);
            helper.assertTrue(before.itemsByTable().getOrDefault(NEVER, Set.of()).containsAll(Set.of(EYE, STICK))
                            && before.itemsByTable().getOrDefault(INTEGRATED, Set.of()).containsAll(Set.of(EYE, STICK)),
                    "reading lists " + before.itemsByTable() + ", without the eyes and sticks, so this test shows nothing");
            LootIndexStore.rollAsTheIndexDoes(server, scan, done::set);
        } finally {
            // Only while the index is read and its rolls set out, so other tests' indexes don't see it.
            map.remove(INTEGRATED);
        }
        helper.succeedWhen(() -> {
            LootIndexStore.Rolls rolls = done.get();
            helper.assertTrue(rolls != null, "the tables haven't all been rolled yet");
            check(helper, "the loot index after its rolls, which kept " + rolls.scan().rolled() + " from them,", rolls.index());
            // As a later start reads it, from the scan saved after the rolls.
            check(helper, "the loot index read from the scan saved after its rolls", LootIndex.of(server, rolls.scan()));
            List<FoundInRecipe> rows = FoundInRecipe.fromIndex(rolls.index(), ResourceLocation::toString).stream()
                    .filter(r -> STRUCTURE.equals(r.structure())).toList();
            List<String> items = rows.stream().map(r -> r.item().getItem().toString()).toList();
            helper.assertTrue(rows.stream().noneMatch(r -> r.item().is(Items.ENDER_EYE) || r.item().is(Items.DIAMOND)),
                    "Found in lists the structure for " + items + ", with the eye of ender or the diamond");
            helper.assertTrue(rows.stream().anyMatch(r -> r.item().is(Items.STICK)) && rows.stream().anyMatch(r -> r.item().is(Items.EMERALD)),
                    "Found in lists the structure for " + items + ", not the stick and the emerald");
        });
    }

    private static void check(GameTestHelper helper, String what, LootIndex index) {
        Set<ResourceLocation> never = index.itemsByTable().getOrDefault(NEVER, Set.of());
        helper.assertTrue(!never.contains(EYE) && never.contains(STICK), what + " lists " + NEVER + " as giving " + never);
        Set<ResourceLocation> rare = index.itemsByTable().getOrDefault(RARE, Set.of());
        helper.assertTrue(!rare.contains(DIAMOND) && rare.contains(STICK), what + " lists " + RARE + " as giving " + rare);
        Set<ResourceLocation> cut = index.itemsByTable().getOrDefault(CUT, Set.of());
        helper.assertTrue(cut.equals(Set.of(EMERALD)), what + " lists " + CUT + " as giving " + cut + ", not only the emerald");
        Set<ResourceLocation> integrated = index.itemsByTable().getOrDefault(INTEGRATED, Set.of());
        helper.assertTrue(integrated.equals(Set.of(STICK)), what + " lists " + INTEGRATED + " as giving " + integrated + ", not only the stick");
    }

    /**
     * Odds from a player's full 2,000 rolls or more that give an item more than 0.1% of the time keep it;
     * at 0.1% itself, under it or never, it's taken out. Odds from fewer rolls, as a table slow to roll
     * gets, take nothing out, as an item near 1% can miss all of them. Nor do odds none of whose rolls
     * worked, as they say nothing about the table.
     */
    public static void onlyRollsThatWorkedTakeItemsOut(GameTestHelper helper) {
        Set<ResourceLocation> read = Set.of(EYE, STICK);
        LootOdds more = odds(2000, 3);
        helper.assertTrue(LootIndex.tooRare(read, more).isEmpty(), "an eye 3 times in 2,000 is taken out: " + LootIndex.tooRare(read, more));
        // 0.1% exactly, as 2 in 2,000, under it, and never.
        for (LootOdds rare : List.of(odds(2000, 2), odds(5000, 1), odds(2000, 0))) {
            helper.assertTrue(LootIndex.tooRare(read, rare).equals(Set.of(EYE)),
                    "an eye " + hits(rare) + " times in " + rare.rolls() + " takes out " + LootIndex.tooRare(read, rare));
        }
        // Rolls cut short, as Loot Integrations' tables are at about 360: never, and 0.1% exactly.
        for (LootOdds cutShort : List.of(odds(360, 0), odds(1999, 0), odds(1000, 1))) {
            helper.assertTrue(LootIndex.tooRare(read, cutShort).isEmpty(),
                    "an eye " + hits(cutShort) + " times in only " + cutShort.rolls() + " rolls takes out " + LootIndex.tooRare(read, cutShort));
        }
        LootOdds failed = new LootOdds(NEVER, 0, 0, List.of(), 500);
        helper.assertTrue(failed.unrollable() && LootIndex.tooRare(read, failed).isEmpty(),
                "rolls that all failed take out " + LootIndex.tooRare(read, failed));
        helper.succeed();
    }

    private static int hits(LootOdds odds) {
        return odds.rows().size() > 1 ? odds.rows().get(1).hits() : 0;
    }

    /** {@code rolls} rolls, each giving a stick, and an eye of ender in {@code eyes} of them, if any. */
    private static LootOdds odds(int rolls, int eyes) {
        List<LootOdds.Row> rows = new ArrayList<>(List.of(new LootOdds.Row(new ItemStack(Items.STICK), rolls, rolls, 1, 1, Map.of())));
        if (eyes > 0) {
            rows.add(new LootOdds.Row(new ItemStack(Items.ENDER_EYE), eyes, eyes, 1, 1, Map.of()));
        }
        return new LootOdds(NEVER, rolls, 0, rows);
    }
}
