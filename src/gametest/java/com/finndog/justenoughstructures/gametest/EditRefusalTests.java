package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * What the edit dimension refuses, and how it puts players back when something went past it: editing
 * from inside the dimension, a file of where players were that can't be written, commands before the
 * structure is placed, a structure that can't be placed, players another mod keeps inside as the
 * server stops or as they lose Pack tools, players who left the dimension without the hooks seeing it,
 * players still saved from before a restart, a home dimension that's gone and broken entries in the file.
 */
public final class EditRefusalTests {
    private static final ResourceLocation IGLOO = Ids.parse("igloo");
    /** Ticks for the server tick's check of everyone editing, once a second, to have run. */
    private static final int CHECKED_TICKS = 30;

    private EditRefusalTests() {
    }

    /** A survival player standing in the test's level. */
    private static ServerPlayer player(GameTestHelper helper, int at) {
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos pos = helper.absolutePos(new BlockPos(1 + at, 2, 1));
        Players.teleport(player, helper.getLevel(), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 15.0F, 5.0F);
        return player;
    }

    private static boolean said(Component message, String keyEnd) {
        return TestSupport.key(message).endsWith(keyEnd);
    }

    private static long told(ServerPlayer player, String keyEnd) {
        return TestPlayers.told(player).stream().filter(message -> said(message, keyEnd)).count();
    }

    private static void check(List<String> problems, boolean ok, String problem) {
        if (!ok) {
            problems.add(problem);
        }
    }

    /**
     * Editing from inside the dimension is refused, as is editing when where the player was can't be
     * written down; neither keeps a plot or moves anyone. Before the structure is placed, the list of
     * changes and undo say to wait, and the status says it's still being placed.
     */
    public static void editRefusalsChangeNothing(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = player(helper, 0);
        ServerLevel edit = EditPlots.level(server);
        Path file = EditSessions.file(server);
        List<String> problems = new ArrayList<>();
        try {
            // Inside the dimension with nothing saved, as /tp puts someone there.
            BlockPos middle = EditPlots.middle(7);
            Players.teleport(player, edit, middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5);
            EditSessions.Result inside = EditSessions.enter(player, IGLOO);
            check(problems, !inside.done() && said(inside.message(), "edit.inside"), "editing from inside the edit dimension said " + inside.message().getString());
            check(problems, EditSessions.plot(IGLOO) == -1 && !EditSessions.editing(player), "editing from inside the edit dimension kept a plot or a record");
            BlockPos home = helper.absolutePos(new BlockPos(1, 2, 1));
            Players.teleport(player, helper.getLevel(), home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
            player.setGameMode(GameType.SURVIVAL);

            // Before the structure is placed: it takes at least until the next tick.
            EditSessions.Result entered = EditSessions.enter(player, IGLOO);
            check(problems, entered.done(), "editing the igloo was refused: " + entered.message().getString());
            EditSessions.Result list = tried(problems, "the list of changes", () -> EditSessions.sendChanges(player));
            EditSessions.Result undone = tried(problems, "undo", () -> EditSessions.undo(player, List.of(EditPlots.middle(EditSessions.plot(IGLOO)))));
            EditSessions.Result status = tried(problems, "the status", () -> EditSessions.status(player));
            check(problems, list == null || !list.done() && said(list.message(), "edit.not_placed_yet"), "the list of changes before the structure was placed said " + said(list));
            check(problems, undone == null || !undone.done() && said(undone.message(), "edit.not_placed_yet"), "undo before the structure was placed said " + said(undone));
            check(problems, status == null || status.done() && said(status.message(), "edit.status_placing"), "the status before the structure was placed said " + said(status));
            check(problems, EditSessions.leave(player).done(), "leaving the igloo was refused");

            // Where the player was can't be written: a folder stands where the file goes.
            Files.deleteIfExists(file);
            Files.createDirectories(file);
            Files.writeString(file.resolve("keeps-it-a-folder"), "");
            EditSessions.Result unsaved = EditSessions.enter(player, IGLOO);
            check(problems, !unsaved.done() && said(unsaved.message(), "edit.not_saved"),
                    "editing when where the player was couldn't be written said " + unsaved.message().getString());
            check(problems, EditSessions.plot(IGLOO) == -1, "a plot was kept for a player whose place couldn't be written");
            check(problems, Players.level(player) == helper.getLevel() && !EditSessions.editing(player)
                    && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "a player whose place couldn't be written was moved or kept as editing");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteFolder(file);
            if (EditSessions.editing(player)) {
                EditSessions.leave(player);
            }
            ServerConfig.set(before);
        }
        helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
        helper.succeed();
    }

    /** What {@code call} answers, or null with a problem noted if it throws, so the checks after it still run. */
    private static EditSessions.Result tried(List<String> problems, String what, java.util.function.Supplier<EditSessions.Result> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            problems.add(what + " before the structure was placed threw " + e);
            return null;
        }
    }

    private static String said(EditSessions.Result result) {
        return result == null ? "nothing" : result.message().getString();
    }

    /** A player another mod keeps inside as the server stops stays written down, and their plot is still let go. */
    public static void editStoppingLetsGoOfStuckPlayersPlots(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = player(helper, 0);
        ServerLevel edit = EditPlots.level(server);
        List<String> problems = new ArrayList<>();
        try {
            helper.assertTrue(EditSessions.enter(player, IGLOO).done(), "editing the igloo was refused");
            BlockPos built = EditPlots.middle(EditSessions.plot(IGLOO)).below(2);
            edit.setBlock(built, Blocks.STONE.defaultBlockState(), 3);
            RefusedTeleports.refuse(player, true);
            EditSessions.stopping(server);
            check(problems, Players.level(player) == edit, "the stuck player left the edit dimension");
            check(problems, edit.getBlockState(built).isAir(), "the stuck player's plot wasn't emptied as the server stopped");
            // Joining again reads where they were from the file.
            RefusedTeleports.refuse(player, false);
            EditSessions.joined(player);
            check(problems, Players.level(player) == helper.getLevel() && !EditSessions.editing(player)
                    && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "the stuck player wasn't sent back from the file on joining");
        } finally {
            RefusedTeleports.refuse(player, false);
            if (EditSessions.editing(player)) {
                EditSessions.leave(player);
            }
            ServerConfig.set(before);
        }
        helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
        helper.succeed();
    }

    /**
     * Players who left the dimension without the hooks seeing it, as when the file is read again after
     * they left, get their game mode back: one when they respawn, the other at the next check.
     */
    public static void editRestoresPlayersWhoLeftUnseen(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer respawned = player(helper, 0);
        ServerPlayer ticked = player(helper, 1);
        List<String> problems = new ArrayList<>();
        try {
            helper.assertTrue(EditSessions.enter(respawned, IGLOO).done() && EditSessions.enter(ticked, IGLOO).done(), "editing the igloo was refused");
            EditSessions.forget();
            for (ServerPlayer player : List.of(respawned, ticked)) {
                BlockPos away = helper.absolutePos(new BlockPos(3, 2, 3));
                Players.teleport(player, helper.getLevel(), away.getX() + 0.5, away.getY(), away.getZ() + 0.5);
            }
            // Read again from the file, as a restart does: both still written down, outside the dimension in creative.
            EditSessions.started(server);
            check(problems, EditSessions.editing(respawned) && EditSessions.editing(ticked), "the file read again doesn't have both players");
            EditSessions.respawned(respawned);
            check(problems, !EditSessions.editing(respawned) && respawned.gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                    "a player who respawned outside the dimension is in " + respawned.gameMode.getGameModeForPlayer() + ", editing " + EditSessions.editing(respawned));
        } catch (RuntimeException | AssertionError e) {
            ServerConfig.set(before);
            throw e;
        }
        helper.runAfterDelay(CHECKED_TICKS, () -> {
            ServerConfig.set(before);
            check(problems, !EditSessions.editing(ticked) && ticked.gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                    "a player found outside the dimension at the check is in " + ticked.gameMode.getGameModeForPlayer() + ", editing " + EditSessions.editing(ticked));
            helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
            helper.succeed();
        });
    }

    /**
     * The check every second tells a player who lost Pack tools that another mod keeps them inside, and
     * sends back a player still written down from before a restart, passing over one who isn't online.
     */
    public static void editChecksSendBackLeftoverPlayers(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer stuck = player(helper, 0);
        try {
            helper.assertTrue(EditSessions.enter(stuck, IGLOO).done(), "editing the igloo was refused");
            RefusedTeleports.refuse(stuck, true);
            // Level 5 matches no one.
            ServerConfig.set(packToolsFor(5));
        } catch (RuntimeException | AssertionError e) {
            RefusedTeleports.refuse(stuck, false);
            ServerConfig.set(before);
            throw e;
        }
        List<String> problems = new ArrayList<>();
        ServerPlayer leftover = player(helper, 1);
        BlockPos home = leftover.blockPosition();
        helper.runAfterDelay(CHECKED_TICKS, () -> {
            try {
                check(problems, told(stuck, "edit.stuck") == 1 && EditSessions.editing(stuck),
                        "a player who lost Pack tools and couldn't be sent back was told " + told(stuck, "edit.stuck") + " times, editing " + EditSessions.editing(stuck));
                ServerConfig.set(packToolsFor(0));
                RefusedTeleports.refuse(stuck, false);
                check(problems, EditSessions.leave(stuck).done(), "the stuck player couldn't leave once allowed");

                // Written down from before a restart, still inside, beside someone offline.
                helper.assertTrue(EditSessions.enter(leftover, IGLOO).done(), "editing the igloo was refused");
                int plot = EditSessions.plot(IGLOO);
                EditSessions.forget();
                CompoundTag players = new CompoundTag();
                players.put(leftover.getUUID().toString(), record(IGLOO, "minecraft:overworld", home, GameType.SURVIVAL));
                players.put(UUID.randomUUID().toString(), record(IGLOO, "minecraft:overworld", home, GameType.SURVIVAL));
                writeFile(server, players, plot);
                EditSessions.started(server);
            } catch (RuntimeException | AssertionError e) {
                RefusedTeleports.refuse(stuck, false);
                ServerConfig.set(before);
                throw e;
            }
            helper.runAfterDelay(CHECKED_TICKS, () -> {
                try {
                    check(problems, told(leftover, "edit.sent_back") == 1 && Players.level(leftover) == helper.getLevel() && !EditSessions.editing(leftover)
                                    && leftover.gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                            "a player still written down from before a restart was told " + told(leftover, "edit.sent_back") + " times, is in "
                                    + Players.level(leftover).dimension().location() + " in " + leftover.gameMode.getGameModeForPlayer());
                } finally {
                    forgetFile(server);
                    ServerConfig.set(before);
                }
                helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
                helper.succeed();
            });
        });
    }

    /**
     * A player whose home dimension is gone goes to the world spawn, and broken entries in the file are
     * passed over while the rest is read.
     */
    public static void editSessionFilesWithGoneHomesAndBrokenEntries(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = player(helper, 0);
        List<String> problems = new ArrayList<>();
        try {
            // Only the player, whose home dimension is gone.
            helper.assertTrue(EditSessions.enter(player, IGLOO).done(), "editing the igloo was refused");
            EditSessions.forget();
            CompoundTag players = new CompoundTag();
            players.put(player.getUUID().toString(), record(IGLOO, "justenoughstructures_gametest:gone_dimension", new BlockPos(12345, 80, 12345), GameType.SURVIVAL));
            writeFile(server, players, EditSessions.plot(IGLOO));
            EditSessions.started(server);
            EditSessions.Result left = EditSessions.leave(player);
            check(problems, left.done(), "leaving with a home that's gone was refused: " + left.message().getString());
            check(problems, Players.level(player) == server.overworld() && Math.abs(player.getX() - 12345) > 100 && !EditSessions.editing(player)
                            && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                    "a player whose home is gone is in " + Players.level(player).dimension().location() + " at " + player.blockPosition().toShortString()
                            + " in " + player.gameMode.getGameModeForPlayer());

            // The player beside entries that can't be read.
            helper.assertTrue(EditSessions.enter(player, IGLOO).done(), "editing the igloo again was refused");
            EditSessions.forget();
            players = new CompoundTag();
            players.put(player.getUUID().toString(), record(IGLOO, "minecraft:overworld", helper.absolutePos(new BlockPos(1, 2, 1)), GameType.SURVIVAL));
            players.put("not-a-player-id", record(IGLOO, "minecraft:overworld", BlockPos.ZERO, GameType.SURVIVAL));
            players.put(UUID.randomUUID().toString(), record(IGLOO, "Not An Id!", BlockPos.ZERO, GameType.SURVIVAL));
            writeFile(server, players, EditSessions.plot(IGLOO));
            try {
                EditSessions.started(server);
            } catch (RuntimeException e) {
                problems.add("reading a file with broken entries threw " + e);
            }
            check(problems, EditSessions.editing(player), "the player's own entry wasn't read beside the broken ones");
        } finally {
            if (EditSessions.editing(player)) {
                EditSessions.leave(player);
            }
            forgetFile(server);
            ServerConfig.set(before);
        }
        helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
        helper.succeed();
    }

    /** A structure that can't be laid out for the plot says so to the player editing it, who can still leave. */
    public static void editTellsWhenAStructureCantBePlaced(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = player(helper, 0);
        ResourceLocation missing = Ids.of("justenoughstructures_gametest", "no_such_structure");
        EditSessions.Result entered = EditSessions.enter(player, missing);
        if (!entered.done()) {
            ServerConfig.set(before);
            helper.fail("editing a structure that doesn't exist was refused before laying it out: " + entered.message().getString());
            return;
        }
        boolean[] left = {false};
        helper.succeedWhen(() -> {
            if (!left[0]) {
                helper.assertTrue(told(player, "edit.not_placed") > 0, "the player wasn't told yet");
                left[0] = true;
                boolean back = EditSessions.leave(player).done();
                ServerConfig.set(before);
                helper.assertTrue(back, "leaving a structure that couldn't be placed was refused");
            }
            helper.assertTrue(told(player, "edit.not_placed") == 1, "the player was told " + told(player, "edit.not_placed") + " times");
        });
    }

    /** An entry of the file, as JES writes it. */
    private static CompoundTag record(ResourceLocation structure, String home, BlockPos pos, GameType mode) {
        CompoundTag tag = new CompoundTag();
        tag.putString("structure", structure.toString());
        tag.putString("home", home);
        tag.putDouble("x", pos.getX() + 0.5);
        tag.putDouble("y", pos.getY());
        tag.putDouble("z", pos.getZ() + 0.5);
        tag.putFloat("y_rot", 15.0F);
        tag.putFloat("x_rot", 5.0F);
        tag.putInt("game_mode", mode.getId());
        return tag;
    }

    /** Writes the file of where players were, with these entries and this plot in use. */
    private static void writeFile(MinecraftServer server, CompoundTag players, int plot) {
        CompoundTag file = new CompoundTag();
        file.putInt("format", 2);
        file.put("players", players);
        file.putIntArray("plots", plot < 0 ? new int[0] : new int[] {plot});
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            NbtIo.writeCompressed(file, bytes);
            Files.createDirectories(EditSessions.file(server).getParent());
            Files.write(EditSessions.file(server), bytes.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Forgets everyone written down, the offline and broken entries too, so the tests after start from nothing. */
    private static void forgetFile(MinecraftServer server) {
        EditSessions.forget();
        try {
            Files.deleteIfExists(EditSessions.file(server));
        } catch (IOException e) {
            JustEnoughStructures.LOGGER.warn("Couldn't delete the test's edit_sessions.dat", e);
        }
        EditSessions.started(server);
    }

    private static void deleteFolder(Path path) {
        if (!Files.isDirectory(path)) {
            return;
        }
        try (var walk = Files.walk(path)) {
            for (Path each : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(each);
            }
        } catch (IOException e) {
            JustEnoughStructures.LOGGER.warn("Couldn't delete {} after the test", path, e);
        }
    }
}
