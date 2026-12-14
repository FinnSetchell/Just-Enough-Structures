package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.mojang.serialization.Lifecycle;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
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

/**
 * The structure edit dimension: it loads from JES's data pack as a flat void with its own dimension
 * type, lit as at midday with no weather whatever the overworld's; editing puts a player in their
 * structure's plot in creative, and leaving puts them back where they were, facing the same way, in
 * their game mode. Their things (inventory, ender chest, experience, effects, health, hunger, respawn
 * point) are left alone, going in and coming out. Falling out of a plot brings them back up, and a file
 * of where players were that can't be read is kept aside, not written over. Players editing the same
 * structure share a plot and other structures get their own; a plot is emptied when the last player
 * leaves. Players are sent back when the server stops, when they join with something still saved
 * (after a crash or a restart), when they lose Pack tools access, and when they leave the dimension
 * another way; a move another mod refuses is told to the player, who stays where they are.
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

    /** Where a player was and what they had, to compare with later. */
    private record Had(BlockPos pos, double x, double y, double z, float yRot, float xRot, Things things) {
    }

    /** Everything editing leaves alone on the player: the same going in and coming out. */
    private record Things(List<ItemStack> inventory, List<ItemStack> ender, int selected, int xpLevel, float xpProgress, int xpTotal,
                          String respawn, Map<String, int[]> effects, float health, float absorption, int food, float saturation) {
    }

    /** A survival player in the test's level with things in their inventory, armour, off hand and ender chest, experience, effects and some hunger. */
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
        return new Had(player.blockPosition(), player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot(), things(player));
    }

    private static Things things(ServerPlayer player) {
        return new Things(copy(player.getInventory()), copy(player.getEnderChestInventory()), selected(player),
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

    private static List<ItemStack> copy(Container container) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            stacks.add(container.getItem(slot).copy());
        }
        return stacks;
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

    /** Everything about the player's things that changed, empty when nothing did. Effects may have ticked a little since. */
    private static List<String> changed(Things had, ServerPlayer player) {
        List<String> wrongs = new ArrayList<>();
        String wrong = difference(had.inventory(), player.getInventory(), "the inventory");
        if (wrong != null) {
            wrongs.add(wrong);
        }
        wrong = difference(had.ender(), player.getEnderChestInventory(), "the ender chest");
        if (wrong != null) {
            wrongs.add(wrong);
        }
        if (selected(player) != had.selected()) {
            wrongs.add("the selected hotbar slot is " + selected(player) + ", not " + had.selected());
        }
        if (player.experienceLevel != had.xpLevel() || player.experienceProgress != had.xpProgress() || player.totalExperience != had.xpTotal()) {
            wrongs.add("the player has experience level " + player.experienceLevel + " and " + player.experienceProgress + " of the next, not "
                    + had.xpLevel() + " and " + had.xpProgress());
        }
        if (!respawn(player).equals(had.respawn())) {
            wrongs.add("the player's respawn point is " + respawn(player) + ", not " + had.respawn());
        }
        Map<String, int[]> effects = effects(player);
        if (!had.effects().keySet().equals(effects.keySet())) {
            wrongs.add("the player has the effects " + effects.keySet() + ", not " + had.effects().keySet());
        } else {
            for (Map.Entry<String, int[]> effect : had.effects().entrySet()) {
                int[] is = effects.get(effect.getKey());
                int[] was = effect.getValue();
                if (is[0] != was[0] || is[1] > was[1] || is[1] < was[1] - 40) {
                    wrongs.add("the player's " + effect.getKey() + " is level " + is[0] + " for " + is[1] + " ticks, not level " + was[0] + " for " + was[1]);
                }
            }
        }
        if (player.getHealth() != had.health() || Math.abs(player.getAbsorptionAmount() - had.absorption()) > 0.01F) {
            wrongs.add("the player has " + player.getHealth() + " health and " + player.getAbsorptionAmount() + " absorption, not "
                    + had.health() + " and " + had.absorption());
        }
        if (player.getFoodData().getFoodLevel() != had.food() || player.getFoodData().getSaturationLevel() != had.saturation()) {
            wrongs.add("the player has " + player.getFoodData().getFoodLevel() + " food and " + player.getFoodData().getSaturationLevel()
                    + " saturation, not " + had.food() + " and " + had.saturation());
        }
        return wrongs;
    }

    /** Checks the player is back where they were, in survival, with their things as they had them. */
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
        List<String> changed = changed(had.things(), player);
        helper.assertTrue(changed.isEmpty(), "coming out: " + String.join("; ", changed));
        helper.assertTrue(!EditSessions.editing(player), "the player still counts as editing");
    }

    /** Checks the player is in their structure's plot in creative, with their things as they had them. */
    private static void assertInside(GameTestHelper helper, ServerPlayer player, ResourceLocation structure, EditSessions.Result entered, Had had) {
        helper.assertTrue(entered.done(), "editing was refused: " + entered.message().getString());
        // Said with the message for coming in, not with others such as a refused move's.
        boolean cameIn = entered.message().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents message
                && message.getKey().equals("commands.justenoughstructures.edit.entered");
        helper.assertTrue(!cameIn || entered.message().getSiblings().stream().anyMatch(line -> line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents said
                        && said.getKey().equals("commands.justenoughstructures.edit.experimental") && line.getStyle().getColor() != null
                        && line.getStyle().getColor().equals(net.minecraft.network.chat.TextColor.fromLegacyFormat(net.minecraft.ChatFormatting.GOLD))),
                "entering didn't say in gold that editing is experimental: " + entered.message().getString());
        ServerLevel edit = EditPlots.level(Players.server(player));
        helper.assertTrue(Players.level(player) == edit, "the player isn't in the edit dimension");
        helper.assertTrue(EditPlots.plotAt(player.getX()) == EditSessions.plot(structure),
                "the player is in plot " + EditPlots.plotAt(player.getX()) + ", not their structure's plot " + EditSessions.plot(structure));
        helper.assertTrue(player.gameMode.getGameModeForPlayer() == GameType.CREATIVE, "the player isn't in creative inside");
        helper.assertTrue(player.getAbilities().flying, "the player isn't flying inside, with nothing yet to stand on");
        List<String> changed = changed(had.things(), player);
        helper.assertTrue(changed.isEmpty(), "going in: " + String.join("; ", changed));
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

    /** Editing leaves the player's things alone: what they had goes in with them, and what they pick up inside comes out. */
    public static void editingLeavesThePlayersThingsAlone(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            ServerPlayer player = survivor(helper, 0);
            Had had = had(player);
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO), had);
            helper.assertTrue(Files.exists(EditSessions.file(server)), "where the player was wasn't written to the world's folder");
            int plot = EditSessions.plot(IGLOO);
            ServerLevel edit = EditPlots.level(server);

            // Things picked up, used up and built inside: the player keeps what they have as they leave.
            player.getInventory().setItem(1, new ItemStack(Items.BEDROCK, 64));
            player.setExperienceLevels(3);
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 600, 0));
            BlockPos built = EditPlots.middle(plot).below(2);
            edit.setBlock(built, Blocks.CHEST.defaultBlockState(), 3);
            helper.assertTrue(EditSessions.enter(player, IGLOO).done() == false, "editing again while editing wasn't refused");
            Had leaving = new Had(had.pos(), had.x(), had.y(), had.z(), had.yRot(), had.xRot(), things(player));

            EditSessions.Result left = EditSessions.leave(player);
            helper.assertTrue(left.done(), "leaving was refused: " + left.message().getString());
            assertBack(helper, player, leaving, true);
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
            assertInside(helper, a, IGLOO, EditSessions.enter(a, IGLOO), had(a));
            assertInside(helper, b, IGLOO, EditSessions.enter(b, IGLOO), had(b));
            assertInside(helper, c, PYRAMID, EditSessions.enter(c, PYRAMID), had(c));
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
     * A block built far out in a plot, in a chunk that unloads once nobody is near, is gone when the plot
     * is let go: the chunk is kept loaded while the plot is in use, so the release empties it.
     */
    public static void releasedPlotsAreEmptiedFarOut(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = survivor(helper, 0);
        assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO), had(player));
        ServerLevel edit = EditPlots.level(server);
        BlockPos built = EditPlots.middle(EditSessions.plot(IGLOO)).offset(600, 0, 600);
        edit.setBlock(built, Blocks.STONE.defaultBlockState(), 3);
        helper.runAfterDelay(UNLOAD_TICKS, () -> {
            boolean loaded = edit.getChunkSource().getChunkNow(built.getX() >> 4, built.getZ() >> 4) != null;
            EditSessions.leave(player);
            ServerConfig.set(before);
            boolean emptied = edit.getBlockState(built).isAir();
            JustEnoughStructures.LOGGER.info("In the far-out plot test: the chunk was {} when the plot was let go, and is {} after",
                    loaded ? "loaded" : "unloaded", emptied ? "empty" : "still built on");
            edit.setBlock(built, Blocks.AIR.defaultBlockState(), 3);
            helper.assertTrue(emptied, "a block built far out in a plot was still there after the plot was let go (its chunk was "
                    + (loaded ? "loaded" : "unloaded") + ")");
            //? if >=26.1 {
            /*it.unimi.dsi.fastutil.longs.LongSet forced = edit.getForceLoadedChunks();
            *///?} else {
            it.unimi.dsi.fastutil.longs.LongSet forced = edit.getForcedChunks();
            //?}
            helper.assertTrue(!forced.contains((built.getX() >> 4 & 0xFFFFFFFFL) | (long) (built.getZ() >> 4) << 32),
                    "a chunk built in far out in a plot is still held after the plot was let go");
            helper.succeed();
        });
    }

    /** How long a chunk nobody holds is given to unload. */
    private static final int UNLOAD_TICKS = 100;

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
            assertInside(helper, stopped, IGLOO, EditSessions.enter(stopped, IGLOO), stoppedHad);
            EditSessions.stopping(server);
            assertBack(helper, stopped, stoppedHad, true);

            // A crash: everything but the file forgotten, then the server starting and the player joining.
            ServerPlayer crashed = survivor(helper, 1);
            Had crashedHad = had(crashed);
            assertInside(helper, crashed, PYRAMID, EditSessions.enter(crashed, PYRAMID), crashedHad);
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
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO), had);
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

    /**
     * How a player has the plot shown is theirs alone and lasts until they stop editing: hidden outlines
     * and changed voids are back to the usual the next time, after leaving and after the server stops.
     */
    public static void editViewSettingsStartAgainEachTime(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        Messages.EditVoids usual = new Messages.EditVoids(true, false);
        ServerPlayer player = survivor(helper, 0);
        ServerPlayer other = survivor(helper, 1);
        try {
            helper.assertTrue(EditSessions.enter(other, IGLOO).done(), "the other player couldn't edit the igloo");
            for (String end : List.of("leaving", "the server stopping", "leaving again")) {
                helper.assertTrue(EditSessions.enter(player, IGLOO).done(), "the player couldn't edit the igloo before " + end);
                helper.assertTrue(EditSessions.boxesShown(player) && EditSessions.voids(player).equals(usual),
                        "before " + end + ", the player starts with outlines " + EditSessions.boxesShown(player) + " and " + EditSessions.voids(player));
                EditSessions.boxes(player, false);
                EditSessions.showVoids(player, false);
                EditSessions.voidHitbox(player, true);
                helper.assertTrue(!EditSessions.boxesShown(player) && EditSessions.voids(player).equals(new Messages.EditVoids(false, true)),
                        "the player's view didn't change: outlines " + EditSessions.boxesShown(player) + " and " + EditSessions.voids(player));
                helper.assertTrue(EditSessions.boxesShown(other) && EditSessions.voids(other).equals(usual), "one player's view changed another's");
                EditSessions.boxes(player, true);
                helper.assertTrue(EditSessions.boxesShown(player), "the outlines didn't come back");
                EditSessions.boxes(player, false);
                if (end.equals("the server stopping")) {
                    EditSessions.stopping(server);
                    helper.assertTrue(!EditSessions.editing(player) && EditSessions.plot(IGLOO) == -1, "the igloo is still being edited after the server stopped");
                } else {
                    helper.assertTrue(EditSessions.leave(player).done(), "the player couldn't leave");
                }
            }
        } finally {
            EditSessions.leave(player);
            EditSessions.leave(other);
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /**
     * A player another mod keeps in the edit dimension is told so once, however often they're tried
     * again, and once more after they leave the game and come back.
     */
    public static void stuckPlayersAreToldOnce(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = survivor(helper, 0);
        try {
            Had had = had(player);
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO), had);
            RefusedTeleports.refuse(player, true);
            EditSessions.joined(player);
            EditSessions.joined(player);
            long told = stuckMessages(player);
            helper.assertTrue(told == 1, "a player who can't be sent back was told " + told + " times, not once");
            EditSessions.left(player);
            helper.assertTrue(EditSessions.editing(player), "a player who couldn't be sent back as they left the game isn't kept as editing");
            EditSessions.joined(player);
            told = stuckMessages(player);
            helper.assertTrue(told == 2, "a player who still can't be sent back on joining again was told " + told + " times in all, not twice");
            RefusedTeleports.refuse(player, false);
            EditSessions.joined(player);
            assertBack(helper, player, had, true);
        } finally {
            RefusedTeleports.refuse(player, false);
            EditSessions.leave(player);
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /** Saving, discarding or rerolling before the structure is placed says to wait, and changes nothing. */
    public static void editCommandsWaitForTheStructure(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = survivor(helper, 0);
        try {
            helper.assertTrue(EditSessions.enter(player, IGLOO).done(), "the player couldn't edit the igloo");
            // Placing takes at least until the next tick.
            EditSessions.Saved saved = EditSessions.save(player);
            EditSessions.Result discarded = EditSessions.discard(player);
            EditSessions.Result rerolled = EditSessions.reroll(player, null);
            helper.assertTrue(!saved.done() && !discarded.done() && !rerolled.done(), "a command worked before the structure was placed");
            for (Component message : List.of(saved.message(), discarded.message(), rerolled.message())) {
                helper.assertTrue(TestSupport.key(message).endsWith("edit.not_placed_yet"), "before the structure was placed a command said " + message);
            }
        } finally {
            EditSessions.leave(player);
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    private static long stuckMessages(ServerPlayer player) {
        return TestPlayers.told(player).stream().filter(message -> TestSupport.key(message).endsWith("edit.stuck")).count();
    }

    /** Leaving the dimension another way, as /tp does, puts the player's game mode back where they land, through the dimension change hook. */
    public static void leavingAnotherWayPutsTheGameModeBack(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            ServerPlayer player = survivor(helper, 0);
            Had had = had(player);
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO), had);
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
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO), had);
            RefusedTeleports.refuse(player, true);
            refused = EditSessions.leave(player);
            helper.assertTrue(!refused.done() && TestSupport.key(refused.message()).endsWith("edit.refused_leave"),
                    "a refused move out said " + refused.message().getString());
            assertInside(helper, player, IGLOO, new EditSessions.Result(true, refused.message()), had);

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
     * void can kill them: it would, even in creative, and they'd drop what they carry into the plot.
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
            assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO), had);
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
     * A file of where players were that can't be read, or that a newer JES or the test builds that held
     * players' things wrote, is moved aside rather than written over, so whatever it holds can still be got back.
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

            // Format 1, from the test builds that held players' things while they edited.
            CompoundTag older = new CompoundTag();
            older.putInt("format", 1);
            CompoundTag players = new CompoundTag();
            CompoundTag held = new CompoundTag();
            held.putString("structure", IGLOO.toString());
            held.putString("home", "minecraft:overworld");
            held.put("inventory", new net.minecraft.nbt.ListTag());
            players.put("00000000-0000-0000-0000-000000000487", held);
            older.put("players", players);
            ByteArrayOutputStream olderWritten = new ByteArrayOutputStream();
            NbtIo.writeCompressed(older, olderWritten);
            Files.write(file, olderWritten.toByteArray());
            restartAndEdit(helper, server);
            helper.assertTrue(keptAside(file).stream().anyMatch(kept -> Arrays.equals(bytes(kept), olderWritten.toByteArray())),
                    "an edit_sessions.dat from the builds that held players' things was written over, not kept aside");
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
        assertInside(helper, player, IGLOO, EditSessions.enter(player, IGLOO), had);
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
