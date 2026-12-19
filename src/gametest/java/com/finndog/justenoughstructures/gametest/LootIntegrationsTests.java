package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootIntegrations;
import com.finndog.justenoughstructures.loot.LootTables;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.server.LootHooks;
import com.lootintegrations.LootintegrationsMod;
import com.lootintegrations.loot.GlobalLootModifierIntegration;
import com.lootintegrations.loot.LootModifierManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The loot index lists what Loot Integrations adds to a table, read from its map, instead of what a
 * few rolls of the table happen to pick. The game tests have a stand-in for its map, shaped as in its
 * real jars ({@code com.lootintegrations.loot}); nothing is listed until a test lists it.
 */
public final class LootIntegrationsTests {
    private LootIntegrationsTests() {
    }

    /**
     * Laid out as Loot Integrations' own files are: a structure's chest (here the big underwater ruin's)
     * gets stacks from a category, a table that gives nothing itself, and the category gets them from
     * vanilla chest tables, one of which is the chest again. The chest then lists what those give, and
     * their named books and potions, less the items in the ignored tag (bones, in the game tests' data)
     * and exploration maps; what rolls of a vanilla table find later reaches the chest too. On Fabric
     * before 26.1, where other mods' loot code is listed, the chest isn't named as changed by mod code,
     * and a table it only takes stacks out of is rolled in full; elsewhere every table is rolled in full.
     * Every check runs in one go on the server thread, and the map is emptied at the end, so no other
     * test sees it.
     */
    public static void listsWhatLootIntegrationsAdds(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation ruin = Ids.parse("chests/underwater_ruin_big");
        ResourceLocation category = Ids.of("justenoughstructures_gametest", "chests/category");
        ResourceLocation trimmed = Ids.of("justenoughstructures_gametest", "chests/trimmed");
        ResourceLocation empty = Ids.of("justenoughstructures_gametest", "chests/empty");
        ResourceLocation dungeon = Ids.parse("chests/simple_dungeon");
        ResourceLocation ancient = Ids.parse("chests/ancient_city");
        ResourceLocation shipwreck = Ids.parse("chests/shipwreck_map");
        ResourceLocation bone = Ids.parse("bone");
        ResourceLocation star = Ids.parse("nether_star");
        StructureScan scan = StructureScan.of(Map.of(Ids.parse("ocean_ruin_warm"), Set.of(ruin), Ids.parse("monster_room"), Set.of(dungeon)),
                Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), "", Map.of());
        Set<ResourceLocation> own = LootIndex.of(server, scan).itemsByTable().get(ruin);

        Map<ResourceLocation, List<GlobalLootModifierIntegration>> map = LootModifierManager.lootOptionsMap;
        map.put(ruin, List.of(new GlobalLootModifierIntegration(category, Map.of(ruin, 2))));
        map.put(category, List.of(new GlobalLootModifierIntegration(dungeon, Map.of(category, 9)),
                new GlobalLootModifierIntegration(ancient, Map.of(category, 4)),
                new GlobalLootModifierIntegration(shipwreck, Map.of(category, 3)),
                new GlobalLootModifierIntegration(ruin, Map.of(category, 1))));
        map.put(trimmed, List.of(new GlobalLootModifierIntegration(empty, Map.of(trimmed, 0))));
        try {
            LootIntegrations.Listing listing = LootIntegrations.read();
            helper.assertTrue(listing.sourcesOf(ruin).equals(Set.of(category, dungeon, ancient, shipwreck)),
                    "Loot Integrations rolls into the ruin's chest " + listing.sourcesOf(ruin));
            helper.assertTrue(listing.leftOut().contains(bone) && listing.leftOut().contains(Ids.parse("filled_map")),
                    "Loot Integrations is said to leave out only " + listing.leftOut());

            LootIndex index = LootIndex.of(server, scan);
            Set<ResourceLocation> listed = index.itemsByTable().get(ruin);
            Set<ResourceLocation> expected = new TreeSet<>(own);
            for (ResourceLocation source : List.of(dungeon, ancient, shipwreck)) {
                Set<ResourceLocation> given = LootTables.itemsIn(server, source, new HashSet<>());
                given.removeAll(listing.leftOut());
                expected.addAll(given);
            }
            helper.assertTrue(LootTables.itemsIn(server, dungeon, new HashSet<>()).contains(bone) && !own.contains(bone),
                    "the dungeon doesn't give bones, or the ruin does, so the test shows nothing");
            helper.assertTrue(expected.equals(listed), "the loot index lists the ruin's chest as " + listed + ", not " + expected);
            Map<ResourceLocation, Set<String>> kinds = index.kindsByTable().getOrDefault(ruin, Map.of());
            helper.assertTrue(kinds.getOrDefault(Ids.parse("enchanted_book"), Set.of()).contains("enchantment:minecraft:swift_sneak")
                            && kinds.getOrDefault(Ids.parse("potion"), Set.of()).contains("potion:minecraft:strong_regeneration"),
                    "the ruin's chest doesn't list the ancient city's named book and potion: " + kinds);

            // What the dungeon's rolls find, which reading it doesn't show, reaches the chest it's rolled into.
            LootIndex rolled = index.withItems(Map.of(dungeon, Set.of(star)), Map.of(), listing);
            helper.assertTrue(rolled.itemsByTable().get(dungeon).contains(star) && rolled.itemsByTable().get(ruin).contains(star),
                    "what the dungeon's rolls found didn't reach the ruin's chest: " + rolled.itemsByTable().get(ruin));

            LootHooks.Found found = LootHooks.find(server);
            //? if fabric && >=1.21.11 {
            /*// From 26.1 the test mod listens to Fabric's drops event, which can change any table, so every table is rolled in full.
            helper.assertTrue(found.anyTable() && found.touches(ruin), "the ruin's chest isn't rolled in full, though the drops event may change any table");
            *///?} else if fabric {
            helper.assertTrue(!found.touches(ruin), "the ruin's chest is rolled in full from the start, though Loot Integrations only adds to it");
            helper.assertTrue(found.touches(trimmed), "a table Loot Integrations may take stacks out of isn't rolled in full");
            //?} else {
            /*// The test mod's ice-box loot modifier names its table only in its code, so every table is rolled in full there.
            helper.assertTrue(found.anyTable() && found.touches(ruin), "the ruin's chest isn't rolled in full, though the ice-box loot modifier may change any table");
            *///?}
        } finally {
            map.clear();
        }
        helper.assertTrue(own.equals(LootIndex.of(server, scan).itemsByTable().get(ruin)), "the ruin's chest still lists more once nothing is added to it");
        helper.succeed();
    }

    /**
     * Items that rolls never gave are taken out of what a table lists, and out of its kinds; a table
     * whose only named kinds were for those items has none left.
     */
    public static void neverRolledItemsLeaveTheirKinds(GameTestHelper helper) {
        ResourceLocation table = Ids.of("justenoughstructures_gametest", "chests/kinds");
        ResourceLocation book = Ids.parse("enchanted_book");
        ResourceLocation map = Ids.parse("map");
        Map<ResourceLocation, Map<ResourceLocation, Set<String>>> kinds = Map.of(table, Map.of(book, Set.of("minecraft:mending")));
        LootIndex index = new LootIndex(Map.of(), Map.of(table, Set.of(book, map)), Map.of(), kinds);
        LootIndex rolled = index.withItems(Map.of(), Map.of(table, Set.of(book)), LootIntegrations.Listing.NONE);
        helper.assertTrue(rolled.itemsByTable().get(table).equals(Set.of(map)), "the table lists " + rolled.itemsByTable().get(table));
        helper.assertTrue(!rolled.kindsByTable().containsKey(table), "the table kept kinds for items rolls never gave: " + rolled.kindsByTable());
        helper.assertTrue(index.kindsByTable().containsKey(table), "the index rolls started from lost its kinds");
        helper.succeed();
    }

    /**
     * In a JES roll each modifier that runs gets its count of rolls set to 0, however often it runs,
     * and Loot Integrations' random is swapped for JES's own; when the roll ends, the time of its last
     * roll, the count and the very list of stacks it kept are put back, and so is its random. Between
     * rolls nothing is left to put back. What the real mod does with them is checked with the real mod
     * (RealLootIntegrationsTests), in runs given it.
     */
    public static void jesRollsPutLootIntegrationsBack(GameTestHelper helper) {
        GlobalLootModifierIntegration modifier = new GlobalLootModifierIntegration(Ids.parse("chests/simple_dungeon"), Map.of());
        List<ItemStack> kept = new ArrayList<>(List.of(new ItemStack(Items.ENDER_EYE)));
        modifier.keep(40L, 2, kept);
        Random random = LootintegrationsMod.rand;
        LootIntegrations.beforeApply(modifier);
        helper.assertTrue(modifier.lootCounter() == 0, "the count of rolls is " + modifier.lootCounter() + " in a JES roll, not 0");
        helper.assertTrue(LootintegrationsMod.rand != random, "Loot Integrations' own random is used in a JES roll");
        // As its own roll leaves it, then it runs again in the same JES roll.
        modifier.keep(41L, 1, new ArrayList<>());
        LootIntegrations.beforeApply(modifier);
        helper.assertTrue(modifier.lootCounter() == 0, "the count of rolls is " + modifier.lootCounter() + " the second time in a JES roll");
        LootIntegrations.afterRoll();
        helper.assertTrue(modifier.lastLootCreation() == 40L && modifier.lootCounter() == 2 && modifier.extraItems() == kept,
                "after the roll it keeps " + modifier.lastLootCreation() + ", " + modifier.lootCounter() + " and " + modifier.extraItems()
                        + ", not what it kept before");
        helper.assertTrue(LootintegrationsMod.rand == random, "its random wasn't put back");
        modifier.keep(50L, 1, kept);
        LootIntegrations.afterRoll();
        helper.assertTrue(modifier.lastLootCreation() == 50L && modifier.lootCounter() == 1, "a second end of the roll put old values back");
        helper.succeed();
    }

    /** What LootIntegrations warns under when it can't put back what Loot Integrations keeps. */
    private static final String CACHE_WARNING = "loot-integrations-cache";

    /** As in 4.7, which keeps nothing between rolls. */
    static final class KeepsNothing {
        int fillSize = 27;
    }

    /** Fields by the names 4.9 uses but of other types, as a later version might have them. */
    static final class OtherTypes {
        int lastLootCreation = 3;
        long lootCounter = 2;
        List<ItemStack> extraItems = List.of();
    }

    /**
     * A modifier without the fields, as in 4.7, or with them changed, is left alone in JES's rolls, and
     * so is Loot Integrations' random, and rolls go on as they would without this. Only fields that
     * changed are worth a warning in the game's log, and only once: 4.7 keeps nothing, so it needs none.
     */
    public static void otherLootIntegrationsAreLeftAlone(GameTestHelper helper) {
        Random random = LootintegrationsMod.rand;
        KeepsNothing nothing = new KeepsNothing();
        OtherTypes other = new OtherTypes();
        LootIntegrations.beforeApply(nothing);
        helper.assertFalse(JesLog.reportedToGameLog(CACHE_WARNING), "a modifier that keeps nothing between rolls was warned about in the game's log");
        LootIntegrations.beforeApply(other);
        helper.assertTrue(JesLog.reportedToGameLog(CACHE_WARNING), "fields of other types weren't warned about in the game's log");
        // Looked up once per class, so a second roll doesn't look or warn again.
        LootIntegrations.beforeApply(new OtherTypes());
        helper.assertTrue(LootintegrationsMod.rand == random, "Loot Integrations' random was swapped without the fields to put back");
        helper.assertTrue(other.lootCounter == 2 && other.lastLootCreation == 3, "fields of other types were changed");
        LootIntegrations.afterRoll();
        helper.assertTrue(LootintegrationsMod.rand == random && nothing.fillSize == 27, "the end of the roll changed something");
        helper.succeed();
    }
}
