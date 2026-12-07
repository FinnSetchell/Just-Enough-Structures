package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.mojang.serialization.Lifecycle;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.storage.LevelResource;
//? if >=1.21 {
/*import net.minecraft.nbt.NbtAccounter;
*///?}

/**
 * The structure edit dimension: it loads from JES's data pack as a flat void with its own dimension
 * type, lit as at midday with no weather whatever the overworld's; editing puts a player in their structure's plot in creative with nothing in their
 * inventory or ender chest, and leaving puts them back where they were, facing the same way, in their
 * game mode, with exactly what they had and nothing they picked up inside, their experience, effects,
 * health, absorption, hunger and their own respawn point, with no effects carried inside. A copy of the
 * player's whole save is kept as a player file to give back by hand. Falling out of a plot brings them back up, and a file of what players had that
 * can't be read is kept aside, not written over. Players editing the same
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
        helper.assertTrue(level.dimensionTypeRegistration().is(ResourceKey.create(Registries.DIMENSION_TYPE, JustEnoughStructures.id("structure_edit"))),
                "the edit dimension doesn't use JES's own dimension type");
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

        // With JES's own dimension type, and with the overworld's, as worlds made before JES had its own have it.
        LevelStem withOverworldType = new LevelStem(vanilla.get(LevelStem.OVERWORLD).type(), edit.generator());
        for (LevelStem stem : List.of(edit, withOverworldType)) {
            String type = stem == edit ? "JES's own dimension type" : "the overworld's dimension type";
            Map<ResourceKey<LevelStem>, LevelStem> withEdit = new LinkedHashMap<>(vanilla);
            withEdit.put(EditPlots.STEM, stem);
            Lifecycle editLifecycle = baked(withEdit);
            helper.assertTrue(editLifecycle == Lifecycle.stable(), "a world with the structure edit dimension, with " + type + ", counts as experimental (" + editLifecycle + ")");

            Map<ResourceKey<LevelStem>, LevelStem> withOther = new LinkedHashMap<>(withEdit);
            // The same dimension under another name, as another mod's or data pack's would be.
            withOther.put(ResourceKey.create(Registries.LEVEL_STEM, Ids.of("justenoughstructures_gametest", "other_dimension")), new LevelStem(stem.type(), stem.generator()));
            helper.assertTrue(baked(withOther) != Lifecycle.stable(), "a world with another added dimension, with " + type + ", doesn't count as experimental");
        }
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
    private record Had(BlockPos pos, double x, double y, double z, float yRot, float xRot, List<ItemStack> inventory, List<ItemStack> ender,
                       int xpLevel, float xpProgress, int xpTotal, String respawn, Map<String, int[]> effects,
                       float health, float absorption, int food, float saturation) {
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
        player.setExperienceLevels(7);
        player.experienceProgress = 0.25F;
        player.totalExperience = 150;
        setRespawn(player, Level.OVERWORLD, pos.above(3), 33.0F);
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 2400, 1));
        // Absorption the player has partly used up, so adding the effect again alone would give more than they had.
        player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 2400, 0));
        player.setAbsorptionAmount(2.0F);
        player.setHealth(13.0F);
        player.getFoodData().setFoodLevel(9);
        player.getFoodData().setSaturation(2.5F);
        return player;
    }

    /** The player's respawn point, as text to compare. */
    private static String respawn(ServerPlayer player) {
        //? if >=26.1 {
        /*return String.valueOf(player.getRespawnConfig());
        *///?} else {
        return player.getRespawnDimension() + " " + player.getRespawnPosition() + " " + player.getRespawnAngle() + " " + player.isRespawnForced();
        //?}
    }

    /** Sets the player's respawn point, forced, as a respawn anchor or a bed does without the message. */
    private static void setRespawn(ServerPlayer player, ResourceKey<Level> dimension, BlockPos pos, float angle) {
        //? if >=26.1 {
        /*player.setRespawnPosition(new ServerPlayer.RespawnConfig(net.minecraft.world.level.storage.LevelData.RespawnData.of(dimension, pos, angle, 0.0F), true), false);
        *///?} else {
        player.setRespawnPosition(dimension, pos, angle, true, false);
        //?}
    }

    private static Had had(ServerPlayer player) {
        return new Had(player.blockPosition(), player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot(),
                copy(player.getInventory()), copy(player.getEnderChestInventory()),
                player.experienceLevel, player.experienceProgress, player.totalExperience, respawn(player), effects(player),
                player.getHealth(), player.getAbsorptionAmount(), player.getFoodData().getFoodLevel(), player.getFoodData().getSaturationLevel());
    }

    /** The player's effects: amplifier and ticks left, by effect. */
    private static Map<String, int[]> effects(ServerPlayer player) {
        Map<String, int[]> effects = new HashMap<>();
        for (MobEffectInstance effect : player.getActiveEffects()) {
            effects.put(effect.getDescriptionId(), new int[] {effect.getAmplifier(), effect.getDuration()});
        }
        return effects;
    }

    /** What's wrong with the player's effects against what they had, or null. Effects may have ticked a little since. */
    private static String effectsDifference(Map<String, int[]> had, Map<String, int[]> now) {
        if (!had.keySet().equals(now.keySet())) {
            return "the player has the effects " + now.keySet() + ", not " + had.keySet();
        }
        for (Map.Entry<String, int[]> effect : had.entrySet()) {
            int[] is = now.get(effect.getKey());
            int[] was = effect.getValue();
            if (is[0] != was[0] || is[1] > was[1] || is[1] < was[1] - 40) {
                return "the player's " + effect.getKey() + " is level " + is[0] + " for " + is[1] + " ticks, not level " + was[0] + " for " + was[1];
            }
        }
        return null;
    }

    /** Where the copy of the player's whole save is kept, as a player file. */
    private static Path backup(MinecraftServer server, ServerPlayer player) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(JustEnoughStructures.MOD_ID).resolve("edit_backups")
                .resolve(player.getStringUUID() + ".dat");
    }

    /** What's wrong with the copy of the player's save, or null: it should be there as a player file, with their things in it. */
    private static String backupProblem(MinecraftServer server, ServerPlayer player) {
        Path path = backup(server, player);
        if (!Files.exists(path)) {
            return "no copy of the player's save was kept in " + path;
        }
        CompoundTag tag;
        try (InputStream in = Files.newInputStream(path)) {
            //? if >=1.21 {
            /*tag = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            *///?} else {
            tag = NbtIo.readCompressed(in);
            //?}
        } catch (IOException e) {
            return "the copy of the player's save can't be read: " + e;
        }
        if (!Nbt.hasNumber(tag, "DataVersion") || Nbt.list(tag, "Inventory", Tag.TAG_COMPOUND).isEmpty()
                || Nbt.list(tag, "EnderItems", Tag.TAG_COMPOUND).size() != 1) {
            return "the copy of the player's save isn't their player file from before editing: " + Nbt.keys(tag);
        }
        return null;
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
        assertBack(helper, player, had, samePlace, List.of());
    }

    /** As above, telling also the problems already found, so none hides another. */
    private static void assertBack(GameTestHelper helper, ServerPlayer player, Had had, boolean samePlace, List<String> found) {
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
        // All told at once, so one doesn't hide another.
        List<String> wrongs = new ArrayList<>(found);
        if (player.experienceLevel != had.xpLevel() || player.experienceProgress != had.xpProgress() || player.totalExperience != had.xpTotal()) {
            wrongs.add("the player has experience level " + player.experienceLevel + " and " + player.experienceProgress + " of the next, not "
                    + had.xpLevel() + " and " + had.xpProgress());
        }
        if (!respawn(player).equals(had.respawn())) {
            wrongs.add("the player's respawn point is " + respawn(player) + ", not " + had.respawn() + " again");
        }
        String effects = effectsDifference(had.effects(), effects(player));
        if (effects != null) {
            wrongs.add(effects);
        }
        if (player.getHealth() != had.health() || Math.abs(player.getAbsorptionAmount() - had.absorption()) > 0.01F) {
            wrongs.add("the player has " + player.getHealth() + " health and " + player.getAbsorptionAmount() + " absorption, not "
                    + had.health() + " and " + had.absorption());
        }
        if (player.getFoodData().getFoodLevel() != had.food() || player.getFoodData().getSaturationLevel() != had.saturation()) {
            wrongs.add("the player has " + player.getFoodData().getFoodLevel() + " food and " + player.getFoodData().getSaturationLevel()
                    + " saturation, not " + had.food() + " and " + had.saturation());
        }
        helper.assertTrue(wrongs.isEmpty(), String.join("; ", wrongs));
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
            List<String> found = new ArrayList<>();
            if (!player.getActiveEffects().isEmpty()) {
                found.add("the player's effects " + effects(player).keySet() + " came inside with them");
            }
            String backup = backupProblem(server, player);
            if (backup != null) {
                found.add(backup);
            }

            // Things picked up and built inside stay inside.
            player.getInventory().setItem(0, new ItemStack(Items.BEDROCK, 64));
            // Experience lost inside, as dying does, comes back, and a bed slept in inside doesn't replace their own respawn point.
            player.setExperienceLevels(0);
            player.experienceProgress = 0.0F;
            player.totalExperience = 0;
            setRespawn(player, EditPlots.LEVEL, EditPlots.middle(plot), 0.0F);
            // Hurt, hungry and with a new effect inside: none of it comes out.
            player.setHealth(3.0F);
            player.getFoodData().setFoodLevel(2);
            player.getFoodData().setSaturation(0.0F);
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 600, 0));
            BlockPos built = EditPlots.middle(plot).below(2);
            edit.setBlock(built, Blocks.CHEST.defaultBlockState(), 3);
            helper.assertTrue(EditSessions.enter(player, IGLOO).done() == false, "editing again while editing wasn't refused");

            EditSessions.Result left = EditSessions.leave(player);
            helper.assertTrue(left.done(), "leaving was refused: " + left.message().getString());
            if (!Files.exists(backup(server, player))) {
                found.add("the copy of the player's save was deleted as they left, so a loss found later can't be given back");
            }
            assertBack(helper, player, had, true, found);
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

    /**
     * Falling out of the bottom of a plot brings the player back up to where they arrived, before the
     * void can kill them: it would, even in creative, and take what other mods' slots hold with it.
     */
    public static void fallingOutOfAPlotGoesBackUp(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = survivor(helper, 0);
        Had had = had(player);
        ServerLevel edit = EditPlots.level(server);
        int plot;
        try {
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO));
            plot = EditSessions.plot(IGLOO);
            BlockPos middle = EditPlots.middle(plot);
            Players.teleport(player, edit, middle.getX() + 0.5, Levels.minY(edit) - 20, middle.getZ() + 0.5, 0.0F, 0.0F);
        } catch (RuntimeException e) {
            ServerConfig.set(before);
            throw e;
        }
        helper.runAfterDelay(5, () -> {
            try {
                helper.assertTrue(Players.level(player) == edit, "the player fell out of the edit dimension");
                helper.assertTrue(player.getY() >= Levels.minY(edit), "the player is still below the edit dimension's bottom, at y " + player.getY());
                helper.assertTrue(EditPlots.plotAt(player.getX()) == plot, "the player came back up in plot " + EditPlots.plotAt(player.getX()) + ", not their own " + plot);
                helper.assertTrue(EditSessions.leave(player).done(), "leaving after falling was refused");
                assertBack(helper, player, had, true);
            } finally {
                if (EditSessions.editing(player)) {
                    EditSessions.leave(player);
                }
                ServerConfig.set(before);
            }
            helper.succeed();
        });
    }

    /**
     * A file of what players had that can't be read, or that a newer JES wrote, is moved aside rather
     * than written over, so whatever it holds can still be got back.
     */
    public static void unreadableSessionFilesAreKeptAside(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Path file = EditSessions.file(server);
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            Files.createDirectories(file.getParent());
            byte[] junk = "not what Just Enough Structures writes".getBytes(StandardCharsets.UTF_8);
            Files.write(file, junk);
            restartAndEdit(helper, server);
            helper.assertTrue(keptAside(file).stream().anyMatch(kept -> Arrays.equals(bytes(kept), junk)),
                    "an unreadable edit_sessions.dat was written over, not kept aside");

            CompoundTag newer = new CompoundTag();
            newer.putInt("format", 99);
            newer.putString("from", "a newer Just Enough Structures");
            ByteArrayOutputStream written = new ByteArrayOutputStream();
            NbtIo.writeCompressed(newer, written);
            Files.write(file, written.toByteArray());
            restartAndEdit(helper, server);
            helper.assertTrue(keptAside(file).stream().anyMatch(kept -> Arrays.equals(bytes(kept), written.toByteArray())),
                    "an edit_sessions.dat in a newer format was written over, not kept aside");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            ServerConfig.set(before);
            for (Path kept : keptAside(file)) {
                try {
                    Files.deleteIfExists(kept);
                } catch (IOException e) {
                    JustEnoughStructures.LOGGER.warn("Couldn't delete {} after the test", kept, e);
                }
            }
        }
        helper.succeed();
    }

    /** Starts the edit sessions afresh, as a restart does, then edits and leaves, which writes the file. */
    private static void restartAndEdit(GameTestHelper helper, MinecraftServer server) {
        EditSessions.forget();
        EditSessions.started(server);
        ServerPlayer player = survivor(helper, 0);
        Had had = had(player);
        assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO));
        helper.assertTrue(EditSessions.leave(player).done(), "leaving was refused");
        assertBack(helper, player, had, true);
    }

    /** The files kept aside next to the file of what players had. */
    private static List<Path> keptAside(Path file) {
        String prefix = file.getFileName() + ".unreadable-";
        try (var files = Files.list(file.getParent())) {
            return files.filter(path -> path.getFileName().toString().startsWith(prefix)).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] bytes(Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The edit dimension stays lit as at midday, with no rain or storm, while the overworld has a
     * stormy night: its sky isn't darkened, it doesn't rain there, and the sun is overhead.
     */
    public static void editDimensionStaysAtMidday(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel overworld = server.overworld();
        ServerLevel edit = EditPlots.level(server);
        //? if >=26.1 {
        /*var clock = overworld.dimensionType().defaultClock().orElseThrow();
        long time = overworld.getDefaultClockTime();
        overworld.clockManager().setTotalTicks(clock, 18000);
        server.setWeatherParameters(0, 6000, true, true);
        *///?} else {
        long time = overworld.getDayTime();
        overworld.setDayTime(18000);
        overworld.setWeatherParameters(0, 6000, true, true);
        //?}
        // Rain and storms come on over 100 ticks.
        helper.runAfterDelay(120, () -> {
            try {
                helper.assertTrue(overworld.getSkyDarken() > 3,
                        "the night and storm didn't darken the overworld (its sky is darkened by " + overworld.getSkyDarken() + "), so this shows nothing");
                helper.assertTrue(edit.getSkyDarken() == 0, "the edit dimension's sky is darkened by " + edit.getSkyDarken() + ", not lit as at midday");
                helper.assertTrue(edit.getRainLevel(1.0F) == 0.0F && edit.getThunderLevel(1.0F) == 0.0F,
                        "it rains (" + edit.getRainLevel(1.0F) + ") or storms (" + edit.getThunderLevel(1.0F) + ") in the edit dimension");
                //? if >=26.1 {
                /*// Read where a player in the plot would see it, as the sun's angle may differ by place.
                float sun = edit.environmentAttributes().getValue(net.minecraft.world.attribute.EnvironmentAttributes.SUN_ANGLE,
                        net.minecraft.world.phys.Vec3.atCenterOf(EditPlots.middle(0)), null);
                helper.assertTrue(sun == 0.0F, "the sun is at " + sun + " degrees in the edit dimension, not overhead");
                *///?} else {
                helper.assertTrue(edit.getTimeOfDay(1.0F) == 0.0F, "the edit dimension's time of day is " + edit.getTimeOfDay(1.0F) + ", not midday (0)");
                //?}
            } finally {
                //? if >=26.1 {
                /*overworld.clockManager().setTotalTicks(clock, time);
                server.setWeatherParameters(0, 0, false, false);
                *///?} else {
                overworld.setDayTime(time);
                overworld.setWeatherParameters(0, 0, false, false);
                //?}
            }
            helper.succeed();
        });
    }
}
