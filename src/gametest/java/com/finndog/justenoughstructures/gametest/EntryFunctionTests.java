package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.loot.ItemKinds;
import com.finndog.justenoughstructures.loot.LootMath;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import com.finndog.justenoughstructures.loot.LootTables;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/**
 * Functions on entries that give other items: a group's, which from 26.3 run on every item its
 * children give and before it don't run at all, and an expanded tag entry's, which run on each item
 * of the tag only from 26.3. Worked-out counts and the potions the loot index lists follow what the
 * game's own rolls of the same tables give, on every build, so the tests don't say which way each
 * version goes.
 */
public final class EntryFunctionTests {
    /** An iron ingot in a group that sets the count to 3, and a potion in a group that makes it Swiftness. */
    private static final ResourceLocation GROUP = Ids.parse("justenoughstructures_gametest:chests/group_functions");
    /** The coals tag, expanded, with a function that sets the count to 4. */
    private static final ResourceLocation TAG = Ids.parse("justenoughstructures_gametest:chests/tag_functions");
    /** A book enchanted half the time, and a tag entry: the coals, or from 26.3 a bone by name. */
    private static final ResourceLocation SOMETIMES = Ids.parse("justenoughstructures_gametest:chests/sometimes_enchanted");
    private static final int ROLLS = 2000;

    private EntryFunctionTests() {
    }

    /** A group's functions count in the worked-out numbers of an item exactly where the game runs them. */
    public static void groupFunctionsCountWhereTheGameRunsThem(GameTestHelper helper) {
        List<String> wrong = countsAgainstRolls(helper, GROUP);
        helper.assertTrue(wrong.isEmpty(), "a group's set_count: " + wrong);
        helper.succeed();
    }

    /** An expanded tag entry's functions count in the worked-out numbers exactly where the game runs them. */
    public static void expandedTagFunctionsCountWhereTheGameRunsThem(GameTestHelper helper) {
        List<String> wrong = countsAgainstRolls(helper, TAG);
        helper.assertTrue(wrong.isEmpty(), "an expanded tag's set_count: " + wrong);
        helper.succeed();
    }

    /** The loot index lists a group's potion as Swiftness exactly where the game's rolls give Swiftness. */
    public static void groupPotionsListedWhereTheGameGivesThem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = LootRolls.level(server);
        helper.assertTrue(LootRolls.exists(level, GROUP), GROUP + " isn't loaded");
        String swiftness = ItemKinds.POTION + "minecraft:swiftness";
        boolean rolled = false;
        for (int i = 0; i < 50 && !rolled; i++) {
            for (ItemStack stack : LootRolls.countedRoll(level, LootRolls.table(server, GROUP), i)) {
                rolled |= !stack.isEmpty() && ItemKinds.of(stack).containsKey(swiftness);
            }
        }
        Set<String> listed = LootTables.kindsIn(server, GROUP).getOrDefault(Ids.parse("potion"), Set.of());
        helper.assertTrue(rolled == listed.contains(swiftness),
                "the game's rolls " + (rolled ? "give" : "never give") + " Swiftness, but the loot index lists " + listed);
        helper.succeed();
    }

    /**
     * A book that's only sometimes enchanted is listed both as it is and enchanted, and a tag entry that
     * lists an item by name, as it can from 26.3, lists that item.
     */
    public static void aBookSometimesEnchantedIsListedBothWays(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        helper.assertTrue(LootRolls.exists(LootRolls.level(server), SOMETIMES), SOMETIMES + " isn't loaded");
        Set<ResourceLocation> listed = LootTables.itemsIn(server, SOMETIMES, new HashSet<>());
        //? if >=26.3 {
        /*Set<ResourceLocation> given = Set.of(Ids.parse("book"), Ids.parse("enchanted_book"), Ids.parse("bone"));
        *///?} else {
        Set<ResourceLocation> given = Set.of(Ids.parse("book"), Ids.parse("enchanted_book"), Ids.parse("coal"), Ids.parse("charcoal"));
        //?}
        helper.assertTrue(listed.equals(given), "the table is listed as giving " + listed + ", not " + given);
        helper.succeed();
    }

    /** Each item's worked-out mean count against the game's own rolls, with room for the rolls' spread. */
    private static List<String> countsAgainstRolls(GameTestHelper helper, ResourceLocation table) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = LootRolls.level(server);
        helper.assertTrue(LootRolls.exists(level, table), table + " isn't loaded");
        LootMath.Result math = LootMath.of(server, table);
        LootOdds odds = LootRolls.odds(level, table, ROLLS, table.hashCode());
        List<String> wrong = new ArrayList<>();
        if (!math.exact()) {
            wrong.add(table + " has parts that can't be worked out: " + math.unknown());
        }
        for (LootOdds.Row row : odds.rows()) {
            ResourceLocation item = BuiltInRegistries.ITEM.getKey(row.example().getItem());
            double rolledMean = (double) row.total() / odds.rolls();
            LootMath.Stat stat = math.items().get(item);
            double workedOut = stat == null ? 0 : stat.mean();
            if (Math.abs(workedOut - rolledMean) > 0.1 * rolledMean + 0.05) {
                wrong.add(String.format("%s: %s comes %.2f a chest in the rolls, worked out as %.2f", table, item, rolledMean, workedOut));
            }
        }
        if (odds.rows().isEmpty()) {
            wrong.add(table + " gave nothing in " + odds.rolls() + " rolls");
        }
        for (Map.Entry<ResourceLocation, LootMath.Stat> e : math.items().entrySet()) {
            if (odds.rows().stream().noneMatch(r -> BuiltInRegistries.ITEM.getKey(r.example().getItem()).equals(e.getKey()))) {
                wrong.add(table + " never rolled " + e.getKey() + ", worked out at " + e.getValue().mean() + " a chest");
            }
        }
        return wrong;
    }
}
