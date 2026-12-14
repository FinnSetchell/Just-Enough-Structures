package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.loot.LootFormat;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.server.CacheKeys;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.finndog.justenoughstructures.server.OddsStore;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Items;

/**
 * The chances a chest's tooltip shows come from enough rolls to list what the chest really gives,
 * even where the loot index stopped rolling its table early because the first rolls fit it (card 412).
 */
public final class ChestKindsTests {
    /** The igloo's chest, which the loot index rolls, given the test's table for a while. */
    private static final ResourceLocation TABLE = Ids.parse("chests/igloo_chest");
    private static final List<String> POTIONS = List.of("healing", "strong_healing", "swiftness", "long_swiftness", "strong_swiftness",
            "fire_resistance", "long_fire_resistance", "water_breathing", "long_water_breathing", "night_vision", "long_night_vision",
            "invisibility", "long_invisibility", "leaping", "long_leaping", "strong_leaping", "regeneration", "long_regeneration",
            "strong_regeneration", "strength");
    private static final String APPLE_NAME = "Rare test apple";

    private ChestKindsTests() {
    }

    /**
     * A chest of one potion a time, each of 20 kinds as likely, its potion given in the item's data as
     * mods' tables do rather than by set_potion, and a golden apple with a name one time in a hundred.
     * The loot index's first 32 rolls fit what the table gives, but list only some of the kinds and
     * likely no apple. The chances a player is shown list all 20 kinds and the apple with its name.
     * Whatever happens the table is taken out again and the datapacks reloaded without it, and the
     * index that reload starts is let finish before the test ends.
     */
    public static void chestKindsComeFromEnoughRolls(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Path dir;
        try {
            dir = Files.createTempDirectory("jes-chest-kinds");
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        LootOverrides.setFolder(dir);
        // Kept odds from an earlier run of this test, under the same table's hash, aren't read.
        CacheKeys.saltOdds("chest-kinds-" + System.nanoTime());
        String[] failed = {null};
        int[] stage = {0};
        AtomicReference<CompletableFuture<Void>> reloading = new AtomicReference<>();
        AtomicReference<CompletableFuture<Void>> undone = new AtomicReference<>();
        AtomicReference<CompletableFuture<Void>> settled = new AtomicReference<>();
        int[] reloadsBefore = {0};
        AtomicReference<LootOdds> odds = new AtomicReference<>();
        boolean[] asked = {false};
        IndexStoreTests.Pace pace = new IndexStoreTests.Pace(server);
        helper.succeedWhen(() -> {
            if (failed[0] != null || stage[0] == 3) {
                if (undone.get() == null) {
                    LootOverrides.remove(TABLE);
                    CacheKeys.saltOdds("");
                    reloadsBefore[0] = JesServer.reloads();
                    undone.set(TestSupport.reload(server));
                }
                // The index the reload starts is let finish, saving included, so a test after that
                // deletes what's saved doesn't have it written back under it.
                boolean indexed = undone.get().isDone() && JesServer.reloads() > reloadsBefore[0] && LootIndexStore.ready();
                if (indexed && settled.get() == null) {
                    settled.set(LootIndexStore.workSoFarDone());
                }
                if (!indexed || !settled.get().isDone()) {
                    pace.keep();
                }
                helper.assertTrue(undone.get().isDone(), "still reloading without the test's table");
                helper.assertTrue(indexed, "the loot index isn't ready again without the test's table");
                helper.assertTrue(settled.get().isDone(), "the loot index is still saving without the test's table");
                LootOverrides.setFolder(null);
                if (failed[0] != null) {
                    helper.assertTrue(false, failed[0]);
                }
                return;
            }
            if (stage[0] == 0) {
                var said = LootOverrides.save(server.getResourceManager(), TABLE, LootFormat.forGame(JsonParser.parseString(table()).getAsJsonObject()).toString()).message();
                if (!(said.getContents() instanceof TranslatableContents saved) || !saved.getKey().equals("screen.justenoughstructures.override.saved")) {
                    failed[0] = "the test's table wasn't saved: " + said.getString();
                    helper.assertTrue(false, "taking the table out again after: " + failed[0]);
                }
                TestSupport.leaveOutUnusedPacks(server);
                reloading.set(TestSupport.reload(server));
                stage[0] = 1;
            }
            if (stage[0] == 1) {
                if (!reloading.get().isDone()) {
                    pace.keep();
                }
                helper.assertTrue(reloading.get().isDone(), "still reloading with the test's table");
                // As a start does, so the index rolls the igloo's chest as it now is, and nothing else is going on.
                LootIndexStore.stop();
                LootIndexStore.refresh(server);
                stage[0] = 2;
            }
            boolean ready = LootIndexStore.ready() && OddsStore.isReady();
            if (!ready) {
                pace.keep();
            }
            helper.assertTrue(ready, "the loot index hasn't rolled the test's table yet");
            if (!asked[0]) {
                asked[0] = true;
                JesServer.odds(server, TABLE, LootRolls.table(server, TABLE), odds::set);
            }
            if (odds.get() == null) {
                pace.keep();
            }
            helper.assertTrue(odds.get() != null, "the chances of the test's table haven't come");
            LootOdds got = odds.get();
            LootOdds.Row potion = got.rows().stream().filter(row -> row.example().is(Items.POTION)).findFirst().orElse(null);
            LootOdds.Row apple = got.rows().stream().filter(row -> row.example().is(Items.GOLDEN_APPLE)).findFirst().orElse(null);
            List<String> wrong = new ArrayList<>();
            if (potion == null) {
                wrong.add("no potion row");
            } else if (potion.kinds().size() != POTIONS.size()) {
                wrong.add("the potion row lists " + potion.kinds().size() + " kinds of " + POTIONS.size() + ": " + potion.kinds().keySet());
            }
            if (apple == null) {
                wrong.add("no golden apple row");
            } else if (!apple.example().getHoverName().getString().equals(APPLE_NAME)) {
                wrong.add("the golden apple is called " + apple.example().getHoverName().getString() + ", not " + APPLE_NAME);
            }
            JustEnoughStructures.LOGGER.info("In the test of a chest's kinds: chances from {} rolls{}, {}", got.rolls(), got.workedOut() ? ", worked out" : "",
                    wrong.isEmpty() ? "all kinds and the named apple listed" : wrong);
            if (!wrong.isEmpty()) {
                failed[0] = "the chances of a chest with 20 kinds of potion and a rare named apple, from " + got.rolls() + " rolls"
                        + (got.workedOut() ? " (worked out)" : "") + ": " + String.join("; ", wrong);
            }
            stage[0] = 3;
            helper.assertTrue(false, "taking the test's table out again");
        });
    }

    /** The test's table, as the loot editor writes it for this game. */
    private static String table() {
        List<String> potions = new ArrayList<>();
        for (String potion : POTIONS) {
            //? if >=1.20.5 {
            /*String data = "{\"function\": \"minecraft:set_components\", \"components\": {\"minecraft:potion_contents\": {\"potion\": \"minecraft:" + potion + "\"}}}";
            *///?} else {
            String data = "{\"function\": \"minecraft:set_nbt\", \"tag\": \"{Potion:\\\"minecraft:" + potion + "\\\"}\"}";
            //?}
            potions.add("{\"type\": \"minecraft:item\", \"name\": \"minecraft:potion\", \"functions\": [" + data + "]}");
        }
        String apple = "{\"type\": \"minecraft:item\", \"name\": \"minecraft:golden_apple\", \"functions\": [{\"function\": \"minecraft:set_name\", "
                + "\"name\": {\"text\": \"" + APPLE_NAME + "\"}}]}";
        return "{\"type\": \"minecraft:chest\", \"pools\": [{\"rolls\": 1, \"entries\": [" + String.join(", ", potions) + "]}, "
                + "{\"rolls\": 1, \"entries\": [" + apple + ", {\"type\": \"minecraft:empty\", \"weight\": 99}]}]}";
    }
}
