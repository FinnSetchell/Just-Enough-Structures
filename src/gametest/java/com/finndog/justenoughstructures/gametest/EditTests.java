package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.mojang.serialization.Lifecycle;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.FlatLevelSource;

/**
 * The structure edit dimension: it loads from JES's data pack as a flat void with the overworld's
 * dimension type; editing puts a player in their structure's plot in creative with nothing in their
 * inventory or ender chest, and leaving puts them back where they were, facing the same way, in their
 * game mode, with exactly what they had and nothing they picked up inside. Players editing the same
 * structure share a plot and other structures get their own; a plot is emptied when the last player
 * leaves. Players are sent back when the server stops, when they join with something still saved
 * (after a crash or a restart), when they lose Pack tools access, and when they leave the dimension
 * another way; a move another mod refuses is told to the player and loses nothing.
 */
public final class EditTests {
    private static final ResourceLocation IGLOO = Ids.parse("igloo");
    private static final ResourceLocation PYRAMID = Ids.parse("desert_pyramid");

    private EditTests() {
    }

    public static void editDimensionLoads(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = EditPlots.level(server);
        helper.assertTrue(level != null, "the structure edit dimension didn't load from JES's data pack");
        helper.assertTrue(level.dimensionType() == server.overworld().dimensionType(), "the edit dimension doesn't use the overworld's dimension type");
        helper.assertTrue(level.getChunkSource().getGenerator() instanceof FlatLevelSource, "the edit dimension isn't flat");
        BlockPos below = EditPlots.middle(0).atY(Levels.minY(level) + 1);
        helper.assertTrue(level.getBlockState(below).isAir(), "the edit dimension isn't empty at the bottom");
        helper.succeed();
    }

    /**
     * A world with JES opens without the game's experimental settings warning, as the edit dimension
     * counts as stable, while any other added dimension still makes a world experimental. Each world
     * here is baked the way the game bakes a world's dimensions when it opens it, from the test
     * server's edit dimension (see DataPackDimensionsMixin) and a default world's dimensions.
     */
    public static void onlyTheEditDimensionCountsAsStable(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Registry<LevelStem> stems = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM);
        // A default world's dimensions. The test server's own world is flat in all three, which isn't stable from 26.1.
        Registry<WorldPreset> presets = server.registryAccess().registryOrThrow(Registries.WORLD_PRESET);
        //? if >=26.1 {
        /*WorldDimensions normal = presets.getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions();
        *///?} else {
        WorldDimensions normal = presets.getHolderOrThrow(WorldPresets.NORMAL).value().createWorldDimensions();
        //?}
        Map<ResourceKey<LevelStem>, LevelStem> vanilla = new LinkedHashMap<>();
        //? if >=1.21 {
        /*vanilla.putAll(normal.dimensions());
        *///?} else {
        normal.dimensions().entrySet().forEach(entry -> vanilla.put(entry.getKey(), entry.getValue()));
        //?}
        LevelStem edit = stems.getOptional(EditPlots.STEM).orElse(null);
        helper.assertTrue(edit != null, "the test server's world has no structure edit dimension");
        Lifecycle plain = baked(vanilla);
        // Kept in the log, for comparing with a stub without the fix: the test server's own world counts as stable only before 26.1.
        JustEnoughStructures.LOGGER.info("In the test of stable worlds: the test server's world is {}, its dimensions {}, and vanilla's alone bake {}",
                server.getWorldData().worldGenSettingsLifecycle(), stems.registryKeySet(), plain);
        helper.assertTrue(plain == Lifecycle.stable(), "vanilla's dimensions alone count as experimental here (" + plain + "), so the rest can't be told");

        Map<ResourceKey<LevelStem>, LevelStem> withEdit = new LinkedHashMap<>(vanilla);
        withEdit.put(EditPlots.STEM, edit);
        Lifecycle editLifecycle = baked(withEdit);
        helper.assertTrue(editLifecycle == Lifecycle.stable(), "a world with the structure edit dimension counts as experimental (" + editLifecycle + ")");

        Map<ResourceKey<LevelStem>, LevelStem> withOther = new LinkedHashMap<>(withEdit);
        // The same dimension under another name, as another mod's or data pack's would be.
        withOther.put(ResourceKey.create(Registries.LEVEL_STEM, Ids.of("justenoughstructures_gametest", "other_dimension")), new LevelStem(edit.type(), edit.generator()));
        helper.assertTrue(baked(withOther) != Lifecycle.stable(), "a world with another added dimension doesn't count as experimental");
        helper.succeed();
    }

    /** How stable a world with these dimensions counts as. */
    private static Lifecycle baked(Map<ResourceKey<LevelStem>, LevelStem> stems) {
        Registry<LevelStem> none = new MappedRegistry<>(Registries.LEVEL_STEM, Lifecycle.stable()).freeze();
        //? if >=1.21 {
        /*WorldDimensions dimensions = new WorldDimensions(stems);
        *///?} else {
        MappedRegistry<LevelStem> registry = new MappedRegistry<>(Registries.LEVEL_STEM, Lifecycle.stable());
        stems.forEach((key, stem) -> registry.register(key, stem, Lifecycle.stable()));
        WorldDimensions dimensions = new WorldDimensions(registry.freeze());
        //?}
        return dimensions.bake(none).lifecycle();
    }

    /** What a player had, slot by slot, to compare with later. */
    private record Had(BlockPos pos, double x, double y, double z, float yRot, float xRot, List<ItemStack> inventory, List<ItemStack> ender) {
    }

    /** A survival player in the test's level with things in their inventory, armour, off hand and ender chest. */
    private static ServerPlayer survivor(GameTestHelper helper, int at) {
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos pos = helper.absolutePos(new BlockPos(1 + at, 2, 1));
        Players.teleport(player, helper.getLevel(), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 37.0F + at, 12.0F);
        player.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 5));
        player.getInventory().setItem(8, new ItemStack(Items.STICK, 3));
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        helmet.setDamageValue(17);
        player.getInventory().setItem(39, helmet);
        player.getInventory().setItem(40, new ItemStack(Items.SHIELD));
        player.getEnderChestInventory().setItem(3, new ItemStack(Items.EMERALD, 7));
        setSelected(player, 8);
        return player;
    }

    private static Had had(ServerPlayer player) {
        return new Had(player.blockPosition(), player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot(),
                copy(player.getInventory()), copy(player.getEnderChestInventory()));
    }

    private static List<ItemStack> copy(Container container) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            stacks.add(container.getItem(slot).copy());
        }
        return stacks;
    }

    private static boolean isEmpty(Container container) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            if (!container.getItem(slot).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** What's wrong with the player's things against what they had, or null. */
    private static String difference(List<ItemStack> had, Container now, String what) {
        if (had.size() != now.getContainerSize()) {
            return what + " has " + now.getContainerSize() + " slots, not " + had.size();
        }
        for (int slot = 0; slot < had.size(); slot++) {
            if (!ItemStack.matches(had.get(slot), now.getItem(slot))) {
                return what + " slot " + slot + " holds " + now.getItem(slot) + ", not " + had.get(slot);
            }
        }
        return null;
    }

    /** Checks the player is back where they were with exactly what they had, in survival. */
    private static void assertBack(GameTestHelper helper, ServerPlayer player, Had had, boolean samePlace) {
        helper.assertTrue(Players.level(player) == helper.getLevel(), "the player isn't back in the level they left");
        if (samePlace) {
            helper.assertTrue(Math.abs(player.getX() - had.x()) < 0.01 && Math.abs(player.getY() - had.y()) < 0.01
                    && Math.abs(player.getZ() - had.z()) < 0.01, "the player is at " + player.position() + ", not where they were");
            helper.assertTrue(Math.abs(player.getYRot() - had.yRot()) < 0.01 && Math.abs(player.getXRot() - had.xRot()) < 0.01,
                    "the player doesn't face the way they did");
        }
        helper.assertTrue(player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                "the player is in " + player.gameMode.getGameModeForPlayer() + ", not survival again");
        String wrong = difference(had.inventory(), player.getInventory(), "the inventory");
        helper.assertTrue(wrong == null, String.valueOf(wrong));
        wrong = difference(had.ender(), player.getEnderChestInventory(), "the ender chest");
        helper.assertTrue(wrong == null, String.valueOf(wrong));
        helper.assertTrue(selected(player) == 8, "the selected hotbar slot is " + selected(player) + ", not 8 again");
        helper.assertTrue(!EditSessions.editing(player), "the player still counts as editing");
    }

    /** Checks the player is in their structure's plot in creative with nothing on them. */
    private static void assertInside(GameTestHelper helper, ServerPlayer player, ResourceLocation structure, EditSessions.Result entered) {
        helper.assertTrue(entered.done(), "editing was refused: " + entered.message().getString());
        ServerLevel edit = EditPlots.level(Players.server(player));
        helper.assertTrue(Players.level(player) == edit, "the player isn't in the edit dimension");
        helper.assertTrue(EditPlots.plotAt(player.getX()) == EditSessions.plot(structure),
                "the player is in plot " + EditPlots.plotAt(player.getX()) + ", not their structure's plot " + EditSessions.plot(structure));
        helper.assertTrue(player.gameMode.getGameModeForPlayer() == GameType.CREATIVE, "the player isn't in creative inside");
        helper.assertTrue(player.getAbilities().flying, "the player isn't flying inside, with nothing yet to stand on");
        helper.assertTrue(isEmpty(player.getInventory()), "the player's inventory isn't empty inside");
        helper.assertTrue(isEmpty(player.getEnderChestInventory()), "the player's ender chest isn't empty inside");
        helper.assertTrue(EditSessions.editing(player), "the player doesn't count as editing");
    }

    private static int selected(ServerPlayer player) {
        //? if >=1.21.5 {
        /*return player.getInventory().getSelectedSlot();
        *///?} else {
        return player.getInventory().selected;
        //?}
    }

    private static void setSelected(ServerPlayer player, int slot) {
        //? if >=1.21.5 {
        /*player.getInventory().setSelectedSlot(slot);
        *///?} else {
        player.getInventory().selected = slot;
        //?}
    }

    public static void editingSavesAndRestoresThePlayer(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            ServerPlayer player = survivor(helper, 0);
            Had had = had(player);
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO));
            helper.assertTrue(Files.exists(EditSessions.file(server)), "what the player had wasn't written to the world's folder");
            int plot = EditSessions.plot(IGLOO);
            ServerLevel edit = EditPlots.level(server);

            // Things picked up and built inside stay inside.
            player.getInventory().setItem(0, new ItemStack(Items.BEDROCK, 64));
            BlockPos built = EditPlots.middle(plot).below(2);
            edit.setBlock(built, Blocks.CHEST.defaultBlockState(), 3);
            helper.assertTrue(EditSessions.enter(player, IGLOO).done() == false, "editing again while editing wasn't refused");

            EditSessions.Result left = EditSessions.leave(player);
            helper.assertTrue(left.done(), "leaving was refused: " + left.message().getString());
            assertBack(helper, player, had, true);
            helper.assertTrue(EditSessions.plot(IGLOO) == -1, "the plot is still in use with nobody in it");
            helper.assertTrue(edit.getBlockState(built).isAir(), "what was built in the plot is still there after the last player left");
            helper.assertTrue(!EditSessions.leave(player).done(), "leaving when not editing wasn't refused");
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    public static void sameStructureSharesAPlot(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            ServerPlayer a = survivor(helper, 0);
            ServerPlayer b = survivor(helper, 1);
            ServerPlayer c = survivor(helper, 2);
            assertInside(helper, a, IGLOO, EditSessions.enter(a, IGLOO));
            assertInside(helper, b, IGLOO, EditSessions.enter(b, IGLOO));
            assertInside(helper, c, PYRAMID, EditSessions.enter(c, PYRAMID));
            int igloo = EditSessions.plot(IGLOO);
            helper.assertTrue(EditPlots.plotAt(a.getX()) == EditPlots.plotAt(b.getX()), "two players editing the igloo are in different plots");
            helper.assertTrue(EditSessions.plot(PYRAMID) != igloo, "the igloo and the desert pyramid share a plot");
            helper.assertTrue(EditPlots.plotAt(c.getX()) != igloo, "the desert pyramid's editor is in the igloo's plot");

            helper.assertTrue(EditSessions.leave(a).done(), "the first igloo editor couldn't leave");
            helper.assertTrue(EditSessions.plot(IGLOO) == igloo, "the igloo's plot closed while someone was still in it");
            helper.assertTrue(EditSessions.leave(b).done(), "the second igloo editor couldn't leave");
            helper.assertTrue(EditSessions.plot(IGLOO) == -1, "the igloo's plot is still in use with nobody in it");
            helper.assertTrue(EditSessions.leave(c).done(), "the desert pyramid's editor couldn't leave");
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /**
     * A server that stops while players are editing sends them back first; one that stopped without
     * doing so (a crash) sends them back when they join, from what's saved in the world's folder. A
     * player found inside with nothing saved goes to the world spawn in the server's game mode.
     */
    public static void restartsSendPlayersBack(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            // Stopping.
            ServerPlayer stopped = survivor(helper, 0);
            Had stoppedHad = had(stopped);
            assertInside(helper, stopped, IGLOO, EditSessions.enter(stopped, IGLOO));
            EditSessions.stopping(server);
            assertBack(helper, stopped, stoppedHad, true);

            // A crash: everything but the file forgotten, then the server starting and the player joining.
            ServerPlayer crashed = survivor(helper, 1);
            Had crashedHad = had(crashed);
            assertInside(helper, crashed, PYRAMID, EditSessions.enter(crashed, PYRAMID));
            int plot = EditSessions.plot(PYRAMID);
            ServerLevel edit = EditPlots.level(server);
            BlockPos built = EditPlots.middle(plot).below(2);
            edit.setBlock(built, Blocks.STONE.defaultBlockState(), 3);
            EditSessions.forget();
            EditSessions.started(server);
            helper.assertTrue(edit.getBlockState(built).isAir(), "a plot left in use by a crash wasn't emptied when the server started");
            EditSessions.joined(crashed);
            assertBack(helper, crashed, crashedHad, true);

            // Inside with nothing saved.
            ServerPlayer stranded = survivor(helper, 2);
            stranded.setGameMode(GameType.CREATIVE);
            BlockPos middle = EditPlots.middle(5);
            Players.teleport(stranded, edit, middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5);
            EditSessions.joined(stranded);
            helper.assertTrue(Players.level(stranded) != edit, "a player stranded in the edit dimension wasn't sent out");
            helper.assertTrue(stranded.gameMode.getGameModeForPlayer() == server.getDefaultGameType(),
                    "a player stranded in the edit dimension kept creative");
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /** Losing Pack tools access sends a player back within a second, through the server tick hook. */
    public static void losingAccessSendsPlayersBack(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = survivor(helper, 0);
        Had had = had(player);
        try {
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO));
        } catch (RuntimeException e) {
            // Put the setting back for the tests after, which the delayed check below would otherwise do.
            ServerConfig.set(before);
            throw e;
        }
        // Level 5 matches no one.
        ServerConfig.set(packToolsFor(5));
        helper.runAfterDelay(30, () -> {
            ServerConfig.set(before);
            assertBack(helper, player, had, true);
            helper.succeed();
        });
    }

    /** Leaving the dimension another way, as /tp does, puts the player's things back where they land, through the dimension change hook. */
    public static void leavingAnotherWayGivesThingsBack(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            ServerPlayer player = survivor(helper, 0);
            Had had = had(player);
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO));
            BlockPos away = helper.absolutePos(new BlockPos(4, 2, 4));
            Players.teleport(player, helper.getLevel(), away.getX() + 0.5, away.getY(), away.getZ() + 0.5);
            assertBack(helper, player, had, false);
            helper.assertTrue(EditSessions.plot(IGLOO) == -1, "the plot is still in use after its only player left");
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /** A move into or out of the dimension that another mod refuses is told to the player, and nothing is lost. */
    public static void refusedMovesLoseNothing(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = survivor(helper, 0);
        try {
            Had had = had(player);
            RefusedTeleports.refuse(player, true);
            EditSessions.Result refused = EditSessions.enter(player, IGLOO);
            helper.assertTrue(!refused.done() && TestSupport.key(refused.message()).endsWith("edit.refused_enter"),
                    "a refused move in said " + refused.message().getString());
            assertBack(helper, player, had, true);
            helper.assertTrue(EditSessions.plot(IGLOO) == -1, "a plot was kept for a move that was refused");

            RefusedTeleports.refuse(player, false);
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO));
            RefusedTeleports.refuse(player, true);
            refused = EditSessions.leave(player);
            helper.assertTrue(!refused.done() && TestSupport.key(refused.message()).endsWith("edit.refused_leave"),
                    "a refused move out said " + refused.message().getString());
            assertInside(helper, player, IGLOO, new EditSessions.Result(true, refused.message()));

            RefusedTeleports.refuse(player, false);
            helper.assertTrue(EditSessions.leave(player).done(), "leaving failed once the other mod allowed it");
            assertBack(helper, player, had, true);
        } finally {
            RefusedTeleports.refuse(player, false);
            ServerConfig.set(before);
        }
        helper.succeed();
    }
}
