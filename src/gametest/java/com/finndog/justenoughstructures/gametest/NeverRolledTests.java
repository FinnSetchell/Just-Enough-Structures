package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.compat.foundin.FoundInRecipe;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.server.LootIndexStore;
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
 * An item a loot table names but rolling it never gives, like one a loot modifier adds only where the
 * rolls can't reach, isn't in the loot index, so Found in leaves the structure out, as the structure's
 * own loot list does. An item rolling gave at all stays, however rare.
 */
public final class NeverRolledTests {
    private static final ResourceLocation STRUCTURE = Ids.of("justenoughstructures_gametest", "never_rolled_tower");
    /** Gives a stick, and names an eye of ender that a chance of nothing keeps out of every roll. */
    private static final ResourceLocation NEVER = Ids.of("justenoughstructures_gametest", "chests/never_rolled");
    /** A diamond once in 5,000 rolls. */
    private static final ResourceLocation RARE = Ids.of("justenoughstructures_gametest", "chests/rare_loot");
    private static final ResourceLocation EYE = Ids.parse("ender_eye");
    private static final ResourceLocation STICK = Ids.parse("stick");
    private static final ResourceLocation DIAMOND = Ids.parse("diamond");

    private NeverRolledTests() {
    }

    /**
     * After the loot index's rolls, the eye is out of the index and its Found in rows, and kept with
     * the scan, so a later start's index leaves it out too. The stick and the rare diamond stay.
     */
    public static void indexLeavesOutWhatRollsNeverGive(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureScan scan = StructureScan.of(Map.of(STRUCTURE, Set.of(NEVER, RARE)), Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), "", Map.of());
        LootIndex before = LootIndex.of(server, scan);
        helper.assertTrue(before.itemsByTable().getOrDefault(NEVER, Set.of()).containsAll(Set.of(EYE, STICK)),
                "reading " + NEVER + " lists " + before.itemsByTable().get(NEVER) + ", not the eye and the stick, so this test shows nothing");
        AtomicReference<LootIndexStore.Rolls> done = new AtomicReference<>();
        LootIndexStore.rollAsTheIndexDoes(server, scan, done::set);
        helper.succeedWhen(() -> {
            LootIndexStore.Rolls rolls = done.get();
            helper.assertTrue(rolls != null, "the tables haven't all been rolled yet");
            StructureScan.Rolled kept = rolls.scan().rolled().get(NEVER);
            check(helper, "the loot index after its rolls, which kept " + kept + " from them,", rolls.index());
            helper.assertTrue(kept != null && kept.never().contains(EYE) && !kept.never().contains(STICK),
                    "the scan keeps what rolling " + NEVER + " never gave as " + (kept == null ? null : kept.never()));
            // As a later start reads it, from the scan saved after the rolls.
            check(helper, "the loot index read from the scan saved after its rolls", LootIndex.of(server, rolls.scan()));
            List<FoundInRecipe> rows = FoundInRecipe.fromIndex(rolls.index(), ResourceLocation::toString).stream()
                    .filter(r -> STRUCTURE.equals(r.structure())).toList();
            helper.assertTrue(rows.stream().noneMatch(r -> r.item().is(Items.ENDER_EYE)), "Found in lists the structure for the eye of ender");
            helper.assertTrue(rows.stream().anyMatch(r -> r.item().is(Items.STICK)) && rows.stream().anyMatch(r -> r.item().is(Items.DIAMOND)),
                    "Found in lists the structure for " + rows.stream().map(r -> r.item().getItem().toString()).toList() + ", not the stick and the diamond");
        });
    }

    private static void check(GameTestHelper helper, String what, LootIndex index) {
        Set<ResourceLocation> never = index.itemsByTable().getOrDefault(NEVER, Set.of());
        helper.assertTrue(!never.contains(EYE) && never.contains(STICK), what + " lists " + NEVER + " as giving " + never);
        Set<ResourceLocation> rare = index.itemsByTable().getOrDefault(RARE, Set.of());
        helper.assertTrue(rare.contains(DIAMOND), what + " lists " + RARE + " as giving " + rare + ", without its rare diamond");
    }

    /**
     * Odds whose rolls gave an item once keep it, and odds none of whose rolls worked take nothing out,
     * as they say nothing about what the table gives.
     */
    public static void onlyRollsThatWorkedTakeItemsOut(GameTestHelper helper) {
        Set<ResourceLocation> read = Set.of(EYE, STICK);
        LootOdds once = new LootOdds(NEVER, 5000, 0, List.of(new LootOdds.Row(new ItemStack(Items.STICK), 4999, 4999, 1, 1, Map.of()),
                new LootOdds.Row(new ItemStack(Items.ENDER_EYE), 1, 1, 1, 1, Map.of())));
        helper.assertTrue(LootIndex.neverRolled(read, once).isEmpty(), "an eye rolled once is taken out: " + LootIndex.neverRolled(read, once));
        LootOdds never = new LootOdds(NEVER, 500, 0, List.of(new LootOdds.Row(new ItemStack(Items.STICK), 500, 500, 1, 1, Map.of())));
        helper.assertTrue(LootIndex.neverRolled(read, never).equals(Set.of(EYE)), "500 rolls without an eye take out " + LootIndex.neverRolled(read, never));
        LootOdds failed = new LootOdds(NEVER, 0, 0, List.of(), 500);
        helper.assertTrue(failed.unrollable() && LootIndex.neverRolled(read, failed).isEmpty(),
                "rolls that all failed take out " + LootIndex.neverRolled(read, failed));
        helper.succeed();
    }
}
