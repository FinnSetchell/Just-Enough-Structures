package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.loot.LootTables;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * A loot table's hash, which the loot index keeps each table's rolls under: the same whatever order
 * the game writes a table's maps out in, which can change from one start to the next, and rolls kept
 * under the hash JES 1.1.0 and earlier made are kept, not rolled again (card 353).
 */
public final class TableHashTests {
    /** The test mod's table, with six enchantments in one set_enchantments. */
    private static final ResourceLocation TABLE = Ids.parse("justenoughstructures_gametest:chests/many_enchantments");

    private TableHashTests() {
    }

    /**
     * Two tables that differ only in the order of their objects' keys, at any depth, hash the same.
     * Two whose arrays are in another order don't, as an array's order means something in a loot table.
     */
    public static void tableHashIgnoresKeyOrder(GameTestHelper helper) {
        JsonElement one = JsonParser.parseString("{\"type\":\"minecraft:chest\",\"pools\":[{\"rolls\":1,\"entries\":["
                + "{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond_sword\",\"functions\":[{\"function\":\"minecraft:set_enchantments\","
                + "\"enchantments\":{\"minecraft:sharpness\":5,\"minecraft:knockback\":2,\"minecraft:mending\":1}}]},"
                + "{\"type\":\"minecraft:item\",\"name\":\"minecraft:apple\"}]}]}");
        JsonElement keysTurned = JsonParser.parseString("{\"pools\":[{\"entries\":["
                + "{\"functions\":[{\"enchantments\":{\"minecraft:mending\":1,\"minecraft:knockback\":2,\"minecraft:sharpness\":5},"
                + "\"function\":\"minecraft:set_enchantments\"}],\"name\":\"minecraft:diamond_sword\",\"type\":\"minecraft:item\"},"
                + "{\"name\":\"minecraft:apple\",\"type\":\"minecraft:item\"}],\"rolls\":1}],\"type\":\"minecraft:chest\"}");
        JsonElement entriesTurned = JsonParser.parseString("{\"type\":\"minecraft:chest\",\"pools\":[{\"rolls\":1,\"entries\":["
                + "{\"type\":\"minecraft:item\",\"name\":\"minecraft:apple\"},"
                + "{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond_sword\",\"functions\":[{\"function\":\"minecraft:set_enchantments\","
                + "\"enchantments\":{\"minecraft:sharpness\":5,\"minecraft:knockback\":2,\"minecraft:mending\":1}}]}]}]}");
        helper.assertTrue(LootTables.hashOf(one).equals(LootTables.hashOf(keysTurned)), "a table with its keys in another order hashed differently");
        helper.assertFalse(LootTables.hashOf(one).equals(LootTables.hashOf(entriesTurned)), "a table with its entries in another order hashed the same");
        MinecraftServer server = helper.getLevel().getServer();
        String hash = LootTables.tableHash(server, TABLE);
        helper.assertFalse(hash.isEmpty(), TABLE + " isn't loaded");
        helper.assertTrue(hash.equals(LootTables.tableHash(server, TABLE)), TABLE + " hashed differently a second time");
        helper.succeed();
    }

    /**
     * A table that nests itself hashes, and the same each time, rather than going round for ever: the
     * game rolls such a nested table as nothing, so its name alone goes into the hash. Up to 26.2: from
     * 26.3 the game refuses to load such a table.
     */
    public static void tableNestingItselfHashes(GameTestHelper helper) {
        ResourceLocation table = Ids.parse("justenoughstructures_gametest:chests/nests_itself");
        MinecraftServer server = helper.getLevel().getServer();
        String hash = LootTables.tableHash(server, table);
        helper.assertFalse(hash.isEmpty(), table + " isn't loaded");
        helper.assertTrue(hash.equals(LootTables.tableHash(server, table)), table + " hashed differently a second time");
        helper.succeed();
    }

    /**
     * Every loot table the server has loaded hashes the same after a /reload that changes nothing, so
     * the index's check after it rolls nothing again.
     */
    public static void tableHashesSurviveAReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Map<ResourceLocation, String> before = allHashes(server);
        CompletableFuture<Void> reload = TestSupport.reload(server);
        List<String> changed = new ArrayList<>();
        boolean[] checked = new boolean[1];
        helper.succeedWhen(() -> {
            helper.assertTrue(reload.isDone(), "still reloading");
            if (!checked[0]) {
                checked[0] = true;
                Map<ResourceLocation, String> after = allHashes(server);
                before.forEach((table, hash) -> {
                    String now = after.get(table);
                    if (now == null) {
                        changed.add(table + " (gone)");
                    } else if (!hash.equals(now)) {
                        changed.add(table.toString());
                    }
                });
                JustEnoughStructures.LOGGER.info("In the test of hashes over a /reload: {} tables, {} hash differently now", before.size(), changed.size());
            }
            helper.assertTrue(changed.isEmpty(), changed.size() + " loot tables hash differently after a /reload: "
                    + (changed.size() <= 20 ? changed : changed.subList(0, 20) + " and more"));
        });
    }

    /** Each loaded table's hash. */
    private static Map<ResourceLocation, String> allHashes(MinecraftServer server) {
        Map<ResourceLocation, String> out = new TreeMap<>();
        for (ResourceLocation table : LootTables.tableIds(server)) {
            out.put(table, LootTables.tableHash(server, table));
        }
        return out;
    }
}
