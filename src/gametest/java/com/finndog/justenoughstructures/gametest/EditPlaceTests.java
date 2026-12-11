package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.server.EditMobs;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.MobPatches;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplateManagerAccessor;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.LootIndexStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;
import java.util.HashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.block.Block;
import java.util.Map;
import java.util.Set;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
//? if >=26.1 {
/*import net.minecraft.world.level.gamerules.GameRules;
*///?} else {
import net.minecraft.world.level.GameRules;
//?}
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
//? if >=26.1 {
/*import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
*///?} else {
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.Zombie;
//?}
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Editing a structure places it in the plot as its templates are: every spot a template fills holds
 * the template's own block, turned as the piece is, jigsaw blocks included, every other spot in a
 * template's box is a structure void, a layer of barrier blocks is under it where the preview's
 * ground had its top, and the player is brought beside it.
 */
public final class EditPlaceTests {
    /** Built from jigsaw pieces, with jigsaw blocks in its templates. */
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    /** Built from template pieces that move themselves to the ground as they're placed. */
    private static final ResourceLocation IGLOO = Ids.parse("igloo");

    private EditPlaceTests() {
    }

    public static void editPlotsHoldTheOutpostsTemplates(GameTestHelper helper) {
        // Its templates save air wherever they're empty, so it has no voids to show.
        placesItsTemplates(helper, OUTPOST, true, false);
    }

    public static void editPlotsHoldTheIglooOnItsGround(GameTestHelper helper) {
        placesItsTemplates(helper, IGLOO, false, true);
    }

    private static void placesItsTemplates(GameTestHelper helper, ResourceLocation structure, boolean jigsaws, boolean voids) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        Players.teleport(player, helper.getLevel(), start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 0.0F, 0.0F);
        EditSessions.Result entered = EditSessions.enter(player, structure);
        if (!entered.done()) {
            ServerConfig.set(before);
            helper.fail("editing " + structure + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        // A failed check is kept, so the test ends with it rather than waiting for a placement that has gone.
        String[] failed = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(structure);
            helper.assertTrue(placed != null, structure + " isn't placed yet");
            try {
                check(helper, level, player, structure, placed, jigsaws, voids);
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                throw e;
            } finally {
                EditSessions.leave(player);
                ServerConfig.set(before);
            }
        });
    }

    /** Built from many templates, some of which reach down to where its floor goes. */
    private static final ResourceLocation BASTION = Ids.parse("bastion_remnant");

    /**
     * A structure just placed has nothing unsaved: every spot holds what its template put there, and a
     * save with no edits writes nothing. Each unsaved spot is named with what it holds and what it should.
     */
    public static void editPlotsStartWithNothingUnsaved(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-fresh"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        BlockPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        Runnable after = () -> {
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.load();
            ServerConfig.set(before);
        };
        EditSessions.Result entered = EditSessions.enter(player, BASTION);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + BASTION + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(BASTION);
            helper.assertTrue(placed != null, BASTION + " isn't placed yet");
            try {
                List<PlacedStructure.Change> unsaved = placed.changes(level, false).inPieces();
                if (!unsaved.isEmpty()) {
                    List<String> named = new ArrayList<>();
                    for (PlacedStructure.Change change : unsaved.subList(0, Math.min(4, unsaved.size()))) {
                        BlockState expected = null;
                        for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(change.piece())) {
                            if (info.pos().equals(change.local())) {
                                expected = info.state();
                            }
                        }
                        named.add(change.world().toShortString() + " in " + change.piece().template().id() + " at " + change.local().toShortString()
                                + " holds " + level.getBlockState(change.world()) + ", its template " + (expected == null ? "nothing (a void)" : expected));
                    }
                    helper.fail(unsaved.size() + " spots are unsaved right after placing " + BASTION + ": " + String.join("; ", named));
                }
                EditSessions.Saved saved = EditSessions.save(player);
                helper.assertTrue(!saved.done() && BlockPatches.all().isEmpty(),
                        "a save with nothing edited wrote " + BlockPatches.all().size() + " changes: " + saved.message().getString());
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                throw e;
            } finally {
                after.run();
            }
        });
    }

    /**
     * Saving an edit plot: a block changed inside a piece and a spot emptied with a structure void are
     * saved to the piece's template spot; a block changed outside the pieces and one on a locked jigsaw
     * are left out, each with a yellow warning; a block put back takes its saved change back; and a save
     * with nothing changed says so.
     */
    public static void editSavesOnlyChangesInsideThePieces(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        Path folder;
        try {
            folder = Files.createTempDirectory("jes-edit-save");
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        LootOverrides.setFolder(folder);
        BlockPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        Runnable after = () -> {
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.load();
            ServerConfig.set(before);
        };
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        boolean[] checked = {false};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            if (checked[0]) {
                return;
            }
            checked[0] = true;
            try {
                saves(helper, level, player, placed);
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                throw e;
            } finally {
                after.run();
            }
        });
    }

    /**
     * A placed structure stays as it was placed: after 400 ticks with the editor beside it, nothing in
     * the plot counts as changed, as random ticks don't run in the edit dimension. Everything else still
     * ticks: an item dropped there, as from a broken container, ages and can be picked up.
     */
    public static void editPlotsStayStillOverTime(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        // As in a world: from 1.21 the game test server turns random ticks off.
        int speed = randomTickSpeed(helper.getLevel().getServer(), 3);
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        Runnable after = () -> {
            EditSessions.leave(player);
            ServerConfig.set(before);
            randomTickSpeed(helper.getLevel().getServer(), speed);
        };
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        int[] ticked = {0};
        String[] failed = {null};
        ItemEntity[] dropped = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            if (dropped[0] == null) {
                BlockPos arrival = placed.arrival();
                dropped[0] = new ItemEntity(level, arrival.getX() + 0.5, arrival.getY() + 0.5, arrival.getZ() + 0.5, new ItemStack(Items.DIAMOND));
                // It can only be picked up once this has counted down, which takes the item ticking.
                dropped[0].setDefaultPickUpDelay();
                level.addFreshEntity(dropped[0]);
            }
            helper.assertTrue(ticked[0]++ >= 400, "letting the placed " + OUTPOST + " tick");
            // Checked before leaving, which empties the plot.
            String now = breakdown(level, placed);
            ItemEntity item = dropped[0];
            int age = item.getAge();
            item.playerTouch(player);
            boolean pickedUp = item.isRemoved() && player.getInventory().contains(new ItemStack(Items.DIAMOND));
            after.run();
            if (!STILL.equals(now)) {
                failed[0] = OUTPOST + " changed by itself in 400 ticks: " + now;
            } else if (age <= 0) {
                failed[0] = "an item dropped in the plot didn't tick: its age is " + age;
            } else if (!pickedUp) {
                failed[0] = "an item dropped in the plot couldn't be picked up";
            }
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
        });
    }

    private static final String STILL = "(in pieces [], outside 0, code-built 0, jigsaws 0)";

    /** Random ticks still run in other levels: grass with stone on it turns to dirt there within 400 ticks. */
    public static void randomTicksStillRunElsewhere(GameTestHelper helper) {
        // Random ticks only run near a player.
        ServerPlayer player = TestPlayers.mock(helper);
        BlockPos middle = helper.absolutePos(new BlockPos(3, 4, 3));
        Players.teleport(player, helper.getLevel(), middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5, 0.0F, 0.0F);
        // A mock player has no connection to report the move, so the chunk map is told here.
        helper.getLevel().getChunkSource().move(player);
        for (int x = 1; x <= 6; x++) {
            for (int z = 1; z <= 6; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.GRASS_BLOCK.defaultBlockState());
                helper.setBlock(new BlockPos(x, 2, z), Blocks.STONE.defaultBlockState());
            }
        }
        // As in a world: from 1.21 the game test server turns random ticks off.
        MinecraftServer server = helper.getLevel().getServer();
        int speed = randomTickSpeed(server, 3);
        helper.runAfterDelay(398, () -> randomTickSpeed(server, speed));
        helper.succeedWhen(() -> {
            boolean dirt = false;
            for (int x = 1; x <= 6 && !dirt; x++) {
                for (int z = 1; z <= 6 && !dirt; z++) {
                    dirt = helper.getBlockState(new BlockPos(x, 1, z)).is(Blocks.DIRT);
                }
            }
            helper.assertTrue(dirt, "no grass under stone has turned to dirt in the test's level yet");
            randomTickSpeed(server, speed);
        });
    }

    /** Sets the server's random tick speed and gives back what it was. */
    private static int randomTickSpeed(MinecraftServer server, int speed) {
        //? if >=26.1 {
        /*int was = server.getGameRules().get(GameRules.RANDOM_TICK_SPEED);
        server.getGameRules().set(GameRules.RANDOM_TICK_SPEED, speed, server);
        *///?} else {
        int was = server.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        server.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(speed, server);
        //?}
        return was;
    }

    /**
     * The edit commands: status counts what a save would keep and leave out; {@code /jes edit jigsaws
     * unlock} lets a jigsaw change count; discard places the structure again as it was, changes gone.
     */
    public static void editCommandsCountUnlockAndDiscard(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        Runnable after = () -> {
            EditSessions.leave(player);
            ServerConfig.set(before);
        };
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        // The gold and jigsaw spots changed before the discard, then the discard is waited out.
        BlockPos[] spots = {null, null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            if (spots[0] == null) {
                try {
                    BlockPos[] changed = changeAndCount(helper, level, player, placed);
                    EditSessions.Result discarded = EditSessions.discard(player);
                    helper.assertTrue(discarded.done() && EditSessions.placed(OUTPOST) == null,
                            "discarding didn't take the structure away to place it again: " + discarded.message().getString());
                    spots[0] = changed[0];
                    spots[1] = changed[1];
                } catch (RuntimeException e) {
                    failed[0] = String.valueOf(e.getMessage());
                    after.run();
                    throw e;
                }
                helper.assertTrue(false, "waiting for " + OUTPOST + " to be placed again");
            }
            try {
                helper.assertTrue(!level.getBlockState(spots[0]).is(Blocks.GOLD_BLOCK), "the discarded gold block is still there");
                helper.assertTrue(level.getBlockState(spots[1]).is(Blocks.JIGSAW), "the discarded jigsaw change is still there");
                assertKey(helper, EditSessions.status(player).message(), "commands.justenoughstructures.edit.status", -1);
                helper.assertTrue(arg(EditSessions.status(player).message(), 1).equals("0"), "status counts changes after the discard");
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                throw e;
            } finally {
                after.run();
            }
        });
    }

    /** A player in a placed plot is sent each piece's outline, one colour per template and grey for code-built ones, and none once they leave. */
    public static void editPlotsSendPieceOutlines(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        List<List<Messages.EditBox>> sent = new ArrayList<>();
        JesNetwork.ServerSender senderBefore = JesNetwork.serverSender();
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        JesNetwork.setServerSender((target, channel, buf) -> {
            if (target != player) {
                senderBefore.send(target, channel, buf);
            } else if (channel.equals(JesNetwork.EDIT_BOXES)) {
                sent.add(Messages.readEditBoxes(buf));
            }
        });
        JesNetwork.setServerCanSend((target, channel) -> target == player || canSendBefore.test(target, channel));
        Runnable after = () -> {
            EditSessions.leave(player);
            JesNetwork.setServerSender(senderBefore);
            JesNetwork.setServerCanSend(canSendBefore);
            ServerConfig.set(before);
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        String[] failed = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            try {
                helper.assertTrue(!sent.isEmpty(), "no outlines were sent once " + OUTPOST + " was placed");
                List<Messages.EditBox> boxes = sent.get(sent.size() - 1);
                helper.assertTrue(boxes.size() == placed.pieces().size() + placed.codeBuilt().size(),
                        boxes.size() + " outlines sent for " + placed.pieces().size() + " pieces and " + placed.codeBuilt().size() + " code-built ones");
                Map<ResourceLocation, Integer> colours = new HashMap<>();
                for (int i = 0; i < placed.pieces().size(); i++) {
                    PlacedStructure.Piece piece = placed.pieces().get(i);
                    Messages.EditBox box = boxes.get(i);
                    helper.assertTrue(box.minX() == piece.box().minX() && box.minY() == piece.box().minY() && box.minZ() == piece.box().minZ()
                            && box.maxX() == piece.box().maxX() && box.maxY() == piece.box().maxY() && box.maxZ() == piece.box().maxZ(),
                            "outline " + box + " isn't piece " + piece.template().id() + "'s box " + piece.box());
                    Integer colour = colours.putIfAbsent(piece.template().id(), box.colour());
                    helper.assertTrue(colour == null || colour == box.colour(), piece.template().id() + " has two outline colours");
                }
                helper.assertTrue(Set.copyOf(colours.values()).size() == colours.size(),
                        "two of the " + colours.size() + " templates share an outline colour: " + colours);
                for (int i = placed.pieces().size(); i < boxes.size(); i++) {
                    helper.assertTrue(boxes.get(i).colour() == 0x9A9A9A, "a code-built outline isn't grey: " + boxes.get(i));
                }
                EditSessions.leave(player);
                helper.assertTrue(sent.get(sent.size() - 1).isEmpty(), "the outlines weren't taken away when the player left");
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                throw e;
            } finally {
                after.run();
            }
        });
    }

    /** After {@code /jes edit} only its commands are suggested; structures come after {@code load}, which starts editing one. */
    public static void editLoadTakesTheStructure(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        MinecraftServer server = helper.getLevel().getServer();
        CommandSourceStack source = player.createCommandSourceStack();
        try {
            List<String> afterEdit = suggestions(server, source, "jes edit ");
            helper.assertTrue(afterEdit.containsAll(List.of("load", "leave", "save", "discard", "status", "jigsaws")),
                    "the commands aren't all suggested after /jes edit: " + afterEdit);
            helper.assertTrue(afterEdit.stream().noneMatch(text -> text.contains(":")), "structures are suggested after /jes edit: " + afterEdit);
            List<String> afterLoad = suggestions(server, source, "jes edit load ");
            helper.assertTrue(afterLoad.contains(OUTPOST.toString()), OUTPOST + " isn't suggested after /jes edit load: " + afterLoad);
            server.getCommands().performPrefixedCommand(source, "jes edit load " + OUTPOST);
            helper.assertTrue(EditSessions.editing(player) && EditSessions.plot(OUTPOST) >= 0, "/jes edit load " + OUTPOST + " didn't start editing it");
        } finally {
            EditSessions.leave(player);
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    private static List<String> suggestions(MinecraftServer server, CommandSourceStack source, String typed) {
        //? if >=26.4 {
        /*// From 26.4 the server works out a player's suggestions on a tree of its own, as asked for here.
        return server.getCommands().suggestionBox().parse(typed, new net.minecraft.commands.ServerPlayerSuggestionContext(source.getPlayer()))
                .computeSuggestions().join().getList().stream().map(Suggestion::getText).toList();
        *///?} else {
        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        return dispatcher.getCompletionSuggestions(dispatcher.parse(typed, source)).join().getList().stream().map(Suggestion::getText).toList();
        //?}
    }

    /**
     * Template outline colours: as many different ones as there are templates, far more than a fixed
     * list would give, none grey or close to it, and the same whatever order the templates come in.
     */
    public static void editOutlineColoursAreAllDifferent(GameTestHelper helper) {
        List<ResourceLocation> templates = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            templates.add(Ids.parse("justenoughstructures_gametest:piece_" + i));
        }
        Map<ResourceLocation, Integer> colours = PlacedStructure.colours(templates);
        helper.assertTrue(colours.size() == templates.size() && Set.copyOf(colours.values()).size() == templates.size(),
                Set.copyOf(colours.values()).size() + " different colours for " + templates.size() + " templates");
        for (Map.Entry<ResourceLocation, Integer> entry : colours.entrySet()) {
            int colour = entry.getValue();
            int max = Math.max(colour >> 16 & 0xFF, Math.max(colour >> 8 & 0xFF, colour & 0xFF));
            int min = Math.min(colour >> 16 & 0xFF, Math.min(colour >> 8 & 0xFF, colour & 0xFF));
            helper.assertTrue(colour != PlacedStructure.CODE_BUILT_COLOUR && max - min >= 60,
                    entry.getKey() + "'s outline colour " + Integer.toHexString(colour) + " is too near grey");
        }
        List<ResourceLocation> reversed = new ArrayList<>(templates);
        java.util.Collections.reverse(reversed);
        helper.assertTrue(PlacedStructure.colours(reversed).equals(colours), "the colours change with the order the templates come in");
        helper.succeed();
    }

    private static String breakdown(ServerLevel level, PlacedStructure placed) {
        PlacedStructure.Changes changes = placed.changes(level, false);
        return "(in pieces " + changes.inPieces().stream().map(change -> change.world().toShortString()).toList() + ", outside " + changes.outside()
                + ", code-built " + changes.codeBuilt() + ", jigsaws " + changes.jigsaws() + ")";
    }

    private static String arg(Component component, int index) {
        return String.valueOf(((TranslatableContents) component.getContents()).getArgs()[index]);
    }

    /** Changes a solid block and a jigsaw block, checks the counts before and after unlocking jigsaws, and gives back the two spots. */
    private static BlockPos[] changeAndCount(GameTestHelper helper, ServerLevel level, ServerPlayer player, PlacedStructure placed) {
        Map<Long, Spot> owned = owned(placed);
        BlockPos solid = null;
        BlockPos jigsaw = null;
        for (Map.Entry<Long, Spot> entry : owned.entrySet()) {
            BlockState expected = entry.getValue().expected();
            BlockPos pos = BlockPos.of(entry.getKey());
            if (expected.is(Blocks.JIGSAW)) {
                jigsaw = jigsaw == null ? pos : jigsaw;
            } else if (!expected.isAir() && !expected.hasBlockEntity() && expected.isCollisionShapeFullBlock(level, pos)) {
                solid = solid == null ? pos : solid;
            }
        }
        helper.assertTrue(solid != null && jigsaw != null, "the outpost has no solid block and jigsaw block to change");
        assertKey(helper, EditSessions.status(player).message(), "commands.justenoughstructures.edit.status", -1);
        helper.assertTrue(arg(EditSessions.status(player).message(), 1).equals("0") && arg(EditSessions.status(player).message(), 2).equals("0"),
                "status counts changes before any were made: " + breakdown(level, placed));
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlock(solid, Blocks.GOLD_BLOCK.defaultBlockState(), flags);
        level.setBlock(jigsaw, Blocks.STONE.defaultBlockState(), flags);
        Component locked = EditSessions.status(player).message();
        helper.assertTrue(arg(locked, 1).equals("1") && arg(locked, 2).equals("1"),
                "with jigsaws locked, status should keep 1 and leave out 1: " + locked.getString() + " " + breakdown(level, placed));
        // Through the command, so its words are checked as well.
        helper.getLevel().getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), "jes edit jigsaws unlock");
        Component unlocked = EditSessions.status(player).message();
        helper.assertTrue(arg(unlocked, 1).equals("2") && arg(unlocked, 2).equals("0"),
                "with jigsaws unlocked, status should keep 2 and leave out 0: " + unlocked.getString());
        return new BlockPos[] {solid, jigsaw};
    }

    private static Map<Long, Spot> owned(PlacedStructure placed) {
        // The template that fills each spot last owns it, as in real generation.
        Map<Long, Spot> owned = new HashMap<>();
        for (PlacedStructure.Piece piece : placed.pieces()) {
            StructurePlaceSettings settings = piece.settings();
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                BlockPos world = StructureTemplate.calculateRelativePosition(settings, info.pos()).offset(piece.offset());
                owned.put(world.asLong(), new Spot(piece, info.pos(), info.state().mirror(settings.getMirror()).rotate(settings.getRotation())));
            }
        }
        return owned;
    }

    /**
     * A change saved in an edit plot is used after /reload: the template then has it, and the
     * structure placed again in a new plot shows it. The test's patches are then put away and the
     * changed template dropped, so later tests load it as it was.
     */
    public static void editSavesShowAfterReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-reload"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        BlockPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(server);
        String[] failed = {null};
        int[] phase = {0};
        Spot[] gold = {null};
        // JES's own handling of the /reload, which reads server.json5 again, comes after the reload on some loaders.
        int[] reloadsBefore = {0};
        List<CompletableFuture<Void>> reloads = new ArrayList<>();
        // On a failure too: the test's patches are put away, and the template they changed is dropped,
        // so it's loaded as it was when next asked for.
        Runnable putAway = () -> {
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.load();
            ServerConfig.set(before);
            if (gold[0] != null) {
                ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(gold[0].piece().template().id());
            }
            // As after a /reload: what invalidate drops, the loot index and its kept chances among them, is
            // caught up again, so the tests after this one find them ready.
            JesServer.invalidate();
            LootIndexStore.refresh(server);
            phase[0] = 3;
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            failed[0] = "editing " + OUTPOST + " was refused: " + entered.message().getString();
            putAway.run();
        }
        helper.succeedWhen(() -> {
            try {
                if (phase[0] == 0) {
                    PlacedStructure placed = EditSessions.placed(OUTPOST);
                    helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
                    BlockPos solid = null;
                    for (Map.Entry<Long, Spot> entry : owned(placed).entrySet()) {
                        BlockState expected = entry.getValue().expected();
                        BlockPos pos = BlockPos.of(entry.getKey());
                        if (solid == null && !expected.isAir() && !expected.is(Blocks.JIGSAW) && !expected.hasBlockEntity()
                                && expected.isCollisionShapeFullBlock(level, pos)) {
                            solid = pos;
                            gold[0] = entry.getValue();
                        }
                    }
                    if (solid == null) {
                        failed[0] = "the outpost has no solid block to change";
                        putAway.run();
                        return;
                    }
                    level.setBlock(solid, Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    EditSessions.Saved saved = EditSessions.save(player);
                    if (!saved.done()) {
                        failed[0] = "the save failed: " + saved.message().getString();
                        putAway.run();
                        return;
                    }
                    EditSessions.leave(player);
                    reloadsBefore[0] = JesServer.reloads();
                    reloads.add(TestSupport.reload(server));
                    phase[0] = 1;
                }
                if (phase[0] == 1) {
                    helper.assertTrue(reloads.get(reloads.size() - 1).isDone() && JesServer.reloads() > reloadsBefore[0], "still reloading");
                    ResourceLocation id = gold[0].piece().template().id();
                    StructureTemplate template = server.getStructureManager().get(id).orElse(null);
                    BlockState there = null;
                    if (template != null) {
                        for (StructureTemplate.StructureBlockInfo info : ((StructureTemplateAccessor) template).justenoughstructures$palettes()
                                .get(gold[0].piece().palette()).blocks()) {
                            if (info.pos().equals(gold[0].local())) {
                                there = info.state();
                            }
                        }
                    }
                    if (there == null || !there.is(Blocks.GOLD_BLOCK)) {
                        failed[0] = "after /reload " + id + " has " + there + " at " + gold[0].local().toShortString() + ", not the gold block saved";
                        putAway.run();
                        return;
                    }
                    // JES read server.json5 again for the /reload, which doesn't give the test's player Pack tools.
                    ServerConfig.set(packToolsFor(0));
                    EditSessions.Result again = EditSessions.enter(player, OUTPOST);
                    if (!again.done()) {
                        failed[0] = "editing " + OUTPOST + " again was refused: " + again.message().getString();
                        putAway.run();
                        return;
                    }
                    phase[0] = 2;
                }
                if (phase[0] == 2) {
                    PlacedStructure placed = EditSessions.placed(OUTPOST);
                    helper.assertTrue(placed != null, OUTPOST + " isn't placed again yet");
                    BlockPos world = null;
                    for (Map.Entry<Long, Spot> entry : owned(placed).entrySet()) {
                        Spot spot = entry.getValue();
                        if (spot.piece().template().id().equals(gold[0].piece().template().id()) && spot.piece().palette() == gold[0].piece().palette()
                                && spot.local().equals(gold[0].local())) {
                            world = BlockPos.of(entry.getKey());
                        }
                    }
                    if (world == null || !level.getBlockState(world).is(Blocks.GOLD_BLOCK)) {
                        failed[0] = "placed again after /reload, " + OUTPOST + " doesn't show the saved gold block"
                                + (world == null ? ": its piece isn't there" : " at " + world.toShortString() + " but " + level.getBlockState(world));
                    }
                    putAway.run();
                }
                helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            } catch (RuntimeException e) {
                if (phase[0] != 3 && !String.valueOf(e.getMessage()).contains("yet") && !String.valueOf(e.getMessage()).contains("reloading")) {
                    failed[0] = String.valueOf(e.getMessage());
                    putAway.run();
                }
                throw e;
            }
        });
    }

    private record Spot(PlacedStructure.Piece piece, BlockPos local, BlockState expected) {
    }

    /**
     * A change saved in an edit plot stays there before any /reload: after /jes edit discard the
     * structure placed again shows it (a gold block, a structure void, a beehive with its block entity,
     * and a block put back after its save, which shows as the template has it), and after a reroll
     * every copy of the gold block's piece does, the grid's too, with nothing counted as unsaved either time. The reroll keeps the seed, so the same pieces
     * are placed again from their templates whether or not the loot index is ready to fill the grid.
     */
    public static void editSavesStayAfterDiscardAndReroll(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-kept"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        BlockPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(server);
        String[] failed = {null};
        int[] phase = {0};
        Spot[] gold = {null};
        BlockPos[] at = {null};
        // The gold block, the structure void, the beehive and the block put back.
        List<BlockPos> spots = new ArrayList<>();
        BlockState[] putBack = {null};
        Runnable putAway = () -> {
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.reloaded();
            ServerConfig.set(before);
            phase[0] = 3;
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            failed[0] = "editing " + OUTPOST + " was refused: " + entered.message().getString();
            putAway.run();
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            try {
                if (phase[0] == 0) {
                    for (Map.Entry<Long, Spot> entry : owned(placed).entrySet()) {
                        BlockState expected = entry.getValue().expected();
                        BlockPos pos = BlockPos.of(entry.getKey());
                        if (spots.size() < 4 && !expected.isAir()
                                && !expected.is(Blocks.JIGSAW) && !expected.hasBlockEntity() && expected.isCollisionShapeFullBlock(level, pos)) {
                            if (spots.isEmpty()) {
                                at[0] = pos;
                                gold[0] = entry.getValue();
                            }
                            if (spots.size() == 3) {
                                putBack[0] = expected;
                            }
                            spots.add(pos);
                        }
                    }
                    check(spots.size() == 4, "the outpost has fewer than 4 solid blocks to change");
                    int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
                    level.setBlock(spots.get(0), Blocks.GOLD_BLOCK.defaultBlockState(), flags);
                    level.setBlock(spots.get(1), Blocks.STRUCTURE_VOID.defaultBlockState(), flags);
                    level.setBlock(spots.get(2), Blocks.BEEHIVE.defaultBlockState(), flags);
                    level.setBlock(spots.get(3), Blocks.GOLD_BLOCK.defaultBlockState(), flags);
                    EditSessions.Saved saved = EditSessions.save(player);
                    check(saved.done(), "the save failed: " + saved.message().getString());
                    level.setBlock(spots.get(3), putBack[0], flags);
                    EditSessions.Saved back = EditSessions.save(player);
                    check(back.done(), "saving the block put back failed: " + back.message().getString());
                    EditSessions.Result discarded = EditSessions.discard(player);
                    check(discarded.done(), "discarding was refused: " + discarded.message().getString());
                    phase[0] = 1;
                    helper.assertTrue(false, "waiting for the structure to be placed again");
                }
                if (phase[0] == 1) {
                    check(level.getBlockState(at[0]).is(Blocks.GOLD_BLOCK), "after /jes edit discard the saved gold block at " + at[0].toShortString()
                            + " is gone: it holds " + level.getBlockState(at[0]));
                    check(level.getBlockState(spots.get(1)).is(Blocks.STRUCTURE_VOID), "after /jes edit discard the saved structure void at "
                            + spots.get(1).toShortString() + " is gone: it holds " + level.getBlockState(spots.get(1)));
                    check(level.getBlockState(spots.get(2)).is(Blocks.BEEHIVE) && level.getBlockEntity(spots.get(2)) != null,
                            "after /jes edit discard the saved beehive at " + spots.get(2).toShortString() + " is gone or has no block entity: it holds "
                                    + level.getBlockState(spots.get(2)));
                    check(level.getBlockState(spots.get(3)).equals(putBack[0]), "after /jes edit discard the block put back at "
                            + spots.get(3).toShortString() + " holds " + level.getBlockState(spots.get(3)) + ", not the template's " + putBack[0]);
                    int unsaved = placed.unsaved(level, false);
                    check(unsaved == 0, "after /jes edit discard " + unsaved + " changes count as unsaved");
                    EditSessions.Result rerolled = EditSessions.reroll(player, EditSessions.seed(OUTPOST));
                    check(rerolled.done(), "rerolling was refused: " + rerolled.message().getString());
                    phase[0] = 2;
                    helper.assertTrue(false, "waiting for the reroll");
                }
                if (phase[0] == 2) {
                    int copies = 0;
                    for (Map.Entry<Long, Spot> entry : owned(placed).entrySet()) {
                        Spot spot = entry.getValue();
                        if (spot.piece().template().id().equals(gold[0].piece().template().id()) && spot.piece().palette() == gold[0].piece().palette()
                                && spot.local().equals(gold[0].local())) {
                            BlockState there = level.getBlockState(BlockPos.of(entry.getKey()));
                            check(there.is(Blocks.GOLD_BLOCK), "after a reroll a copy of " + spot.piece().template().id() + " at "
                                    + BlockPos.of(entry.getKey()).toShortString() + " holds " + there + ", not the saved gold block");
                            copies++;
                        }
                    }
                    check(copies > 0, "after a reroll no copy of " + gold[0].piece().template().id() + " is placed, the grid's either");
                    int unsaved = placed.unsaved(level, false);
                    check(unsaved == 0, "after a reroll " + unsaved + " changes count as unsaved");
                    putAway.run();
                }
            } catch (IllegalStateException e) {
                failed[0] = e.getMessage();
                putAway.run();
                helper.assertTrue(false, failed[0]);
            }
        });
    }

    /**
     * A mob saved from an edit plot keeps its own NoAI, Silent, Invulnerable and PersistenceRequired,
     * not the ones the plot freezes it with: a zombie added with NoAI, Silent and a tag of its own
     * keeps all three, a skeleton added plain is saved with none of the four and no tags.
     */
    public static void editSavedMobsKeepTheirOwnFlags(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-flags"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        BlockPatches.reloaded();
        MobPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(server);
        String[] failed = {null};
        boolean[] done = {false};
        Runnable putAway = () -> {
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.reloaded();
            MobPatches.reloaded();
            ServerConfig.set(before);
            done[0] = true;
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            failed[0] = "editing " + OUTPOST + " was refused: " + entered.message().getString();
            putAway.run();
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            if (done[0]) {
                return;
            }
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            try {
                BlockPos floor = null;
                for (Map.Entry<Long, Spot> entry : owned(placed).entrySet()) {
                    BlockPos pos = BlockPos.of(entry.getKey());
                    if (floor == null && entry.getValue().expected().isCollisionShapeFullBlock(level, pos) && level.getBlockState(pos.above()).isAir()
                            && level.getBlockState(pos.above(2)).isAir() && entry.getValue().piece() == placed.pieceAt(pos.above())) {
                        floor = pos;
                    }
                }
                check(floor != null, "the outpost has no floor with room for a mob");
                Zombie own = new Zombie(level);
                own.setNoAi(true);
                own.setSilent(true);
                own.addTag("kept_tag");
                own.setPos(floor.getX() + 0.5, floor.getY() + 1, floor.getZ() + 0.5);
                level.addFreshEntity(own);
                //? if >=26.2 {
                /*Skeleton plain = new Skeleton(net.minecraft.world.entity.EntityTypes.SKELETON, level);
                *///?} else {
                Skeleton plain = new Skeleton(EntityType.SKELETON, level);
                //?}
                plain.setPos(floor.getX() + 0.5, floor.getY() + 1, floor.getZ() + 0.5);
                level.addFreshEntity(plain);
                check(!own.isRemoved() && !plain.isRemoved() && plain.isNoAi() && plain.isSilent(), "the mobs added in the plot weren't let in frozen");
                EditSessions.Saved saved = EditSessions.save(player);
                check(saved.done(), "the save failed: " + saved.message().getString());
                Map<String, CompoundTag> kept = new HashMap<>();
                for (MobPatches.Patch patch : MobPatches.all()) {
                    kept.put(patch.type().getPath(), patch.nbt());
                }
                check(kept.containsKey("zombie") && kept.containsKey("skeleton"), "the save didn't keep both mobs: " + kept.keySet());
                List<String> problems = new ArrayList<>();
                for (String key : List.of("NoAI", "Silent")) {
                    if (!"1b".equals(String.valueOf(kept.get("zombie").get(key)))) {
                        problems.add("the zombie's own " + key + " was saved as " + kept.get("zombie").get(key));
                    }
                }
                for (String key : List.of("Invulnerable", "PersistenceRequired")) {
                    if (kept.get("zombie").contains(key) && !"0b".equals(String.valueOf(kept.get("zombie").get(key)))) {
                        problems.add("the zombie was saved with the plot's " + key);
                    }
                }
                for (String key : List.of("NoAI", "Silent", "Invulnerable", "PersistenceRequired")) {
                    if (kept.get("skeleton").contains(key) && !"0b".equals(String.valueOf(kept.get("skeleton").get(key)))) {
                        problems.add("the skeleton was saved with the plot's " + key);
                    }
                }
                if (!String.valueOf(kept.get("zombie").get("Tags")).contains("kept_tag")) {
                    problems.add("the zombie's own tag was saved as " + kept.get("zombie").get("Tags"));
                }
                if (kept.get("skeleton").contains("Tags")) {
                    problems.add("the skeleton was saved with tags: " + kept.get("skeleton").get("Tags"));
                }
                for (Map.Entry<String, CompoundTag> mob : kept.entrySet()) {
                    if (String.valueOf(mob.getValue().get("Tags")).contains("justenoughstructures")) {
                        problems.add("the " + mob.getKey() + " was saved with JES's own tags: " + mob.getValue().get("Tags"));
                    }
                }
                check(problems.isEmpty(), String.join("; ", problems));
                putAway.run();
            } catch (IllegalStateException e) {
                failed[0] = e.getMessage();
                putAway.run();
                helper.assertTrue(false, failed[0]);
            }
        });
    }

    /**
     * A block and a mob saved from an edit plot wait for a /reload, so Pack tools says so and offers
     * the Reload button, as it does for its own changes.
     */
    public static void editSavesWaitForReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-waiting"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        BlockPatches.reloaded();
        MobPatches.reloaded();
        PackToolsServer.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(server);
        String[] failed = {null};
        boolean[] done = {false};
        Runnable putAway = () -> {
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.reloaded();
            MobPatches.reloaded();
            PackToolsServer.reloaded();
            ServerConfig.set(before);
            done[0] = true;
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            failed[0] = "editing " + OUTPOST + " was refused: " + entered.message().getString();
            putAway.run();
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            if (done[0]) {
                return;
            }
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            try {
                BlockPos solid = null;
                Spot gold = null;
                BlockPos floor = null;
                for (Map.Entry<Long, Spot> entry : owned(placed).entrySet()) {
                    BlockState expected = entry.getValue().expected();
                    BlockPos pos = BlockPos.of(entry.getKey());
                    if (solid == null && !expected.isAir() && !expected.is(Blocks.JIGSAW) && !expected.hasBlockEntity()
                            && expected.isCollisionShapeFullBlock(level, pos)) {
                        solid = pos;
                        gold = entry.getValue();
                    }
                    if (floor == null && expected.isCollisionShapeFullBlock(level, pos) && level.getBlockState(pos.above()).isAir()
                            && level.getBlockState(pos.above(2)).isAir() && entry.getValue().piece() == placed.pieceAt(pos.above())) {
                        floor = pos;
                    }
                }
                check(solid != null && floor != null, "the outpost has no solid block to change or no floor with room for a mob");
                check(!PackToolsServer.anyWaiting(), "something waits for a /reload before anything was saved: " + PackToolsServer.state(server).pending());
                level.setBlock(solid, Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                Zombie zombie = new Zombie(level);
                zombie.setPos(floor.getX() + 0.5, floor.getY() + 1, floor.getZ() + 0.5);
                level.addFreshEntity(zombie);
                EditSessions.Saved saved = EditSessions.save(player);
                check(saved.done(), "the save failed: " + saved.message().getString());
                Set<String> pending = PackToolsServer.state(server).pending();
                String block = PackToolsState.blockKey(gold.piece().template().id(), gold.piece().palette(), gold.local());
                check(pending.contains(block), "the saved block isn't waiting for a /reload in Pack tools as " + block + ": " + pending);
                check(pending.stream().anyMatch(key -> key.startsWith("mob:")), "the saved mob isn't waiting for a /reload in Pack tools: " + pending);
                check(pending.size() == 2, "two changes saved show as " + pending.size() + " waiting: " + pending);
                putAway.run();
            } catch (IllegalStateException e) {
                failed[0] = e.getMessage();
                putAway.run();
                helper.assertTrue(false, failed[0]);
            }
        });
    }

    /**
     * A mob taken out of an edit plot is a change to the piece that placed it, at its spot in that
     * template, even where a later piece's box holds the mob too, as the outpost's two watchtowers
     * share one box. A zombie is saved into the earlier piece's template at a spot the later piece
     * covers; after /reload it's placed with that piece, and taking it out is saved onto it.
     */
    public static void editMobRemovalsGoToTheirOwnPiece(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-mob-owner"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        BlockPatches.reloaded();
        MobPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(server);
        ResourceLocation zombieType = Ids.parse("zombie");
        String[] failed = {null};
        int[] phase = {0};
        int[] owner = {-1};
        BlockPos[] spot = {null};
        Vec3[] local = {null};
        ResourceLocation[] template = {null};
        int[] reloadsBefore = {0};
        List<CompletableFuture<Void>> reloads = new ArrayList<>();
        Runnable putAway = () -> {
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.load();
            MobPatches.load();
            ServerConfig.set(before);
            if (template[0] != null) {
                ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(template[0]);
            }
            JesServer.invalidate();
            LootIndexStore.refresh(server);
            phase[0] = 3;
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            failed[0] = "editing " + OUTPOST + " was refused: " + entered.message().getString();
            putAway.run();
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            try {
                if (phase[0] == 0) {
                    PlacedStructure placed = EditSessions.placed(OUTPOST);
                    helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
                    List<PlacedStructure.Piece> pieces = placed.pieces();
                    // A spot of one piece that a later piece's box holds too, an empty one if there is.
                    for (int i = 0; i < pieces.size() && (spot[0] == null || !level.getBlockState(spot[0]).isAir()); i++) {
                        PlacedStructure.Piece piece = pieces.get(i);
                        for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                            BlockPos world = StructureTemplate.calculateRelativePosition(piece.settings(), info.pos()).offset(piece.offset());
                            if (placed.pieceAt(world) != piece && placed.pieceAt(world) != null
                                    && (spot[0] == null || level.getBlockState(world).isAir() && !level.getBlockState(spot[0]).isAir())) {
                                spot[0] = world;
                                owner[0] = i;
                                local[0] = new Vec3(info.pos().getX() + 0.5, info.pos().getY(), info.pos().getZ() + 0.5);
                                template[0] = piece.template().id();
                            }
                        }
                    }
                    check(spot[0] != null, "no piece of the outpost has a spot that a later piece's box holds too");
                    com.finndog.justenoughstructures.overrides.Outcome saved = MobPatches.save(template[0], List.of(new MobPatches.Edit(zombieType, local[0], new CompoundTag())));
                    check(saved.done(), "saving a zombie into " + template[0] + " failed: " + saved.message().getString());
                    EditSessions.leave(player);
                    reloadsBefore[0] = JesServer.reloads();
                    reloads.add(TestSupport.reload(server));
                    phase[0] = 1;
                }
                if (phase[0] == 1) {
                    helper.assertTrue(reloads.get(reloads.size() - 1).isDone() && JesServer.reloads() > reloadsBefore[0], "still reloading");
                    ServerConfig.set(packToolsFor(0));
                    EditSessions.Result again = EditSessions.enter(player, OUTPOST);
                    check(again.done(), "editing " + OUTPOST + " again was refused: " + again.message().getString());
                    phase[0] = 2;
                }
                if (phase[0] == 2) {
                    PlacedStructure placed = EditSessions.placed(OUTPOST);
                    helper.assertTrue(placed != null, OUTPOST + " isn't placed again yet");
                    // Laid out with the same seed, so the same pieces in the same order, maybe in another plot.
                    PlacedStructure.Piece piece = placed.pieces().get(owner[0]);
                    check(piece.template().id().equals(template[0]), "placed again, the outpost's piece " + owner[0] + " is " + piece.template().id() + ", not " + template[0]);
                    BlockPos at = StructureTemplate.calculateRelativePosition(piece.settings(), BlockPos.containing(local[0])).offset(piece.offset());
                    List<Zombie> zombies = level.getEntitiesOfClass(Zombie.class, AABB.of(placed.area()), zombie -> zombie.blockPosition().equals(at));
                    check(zombies.size() == 1, "placed again after /reload, " + template[0] + " has " + zombies.size() + " saved zombies at " + at.toShortString());
                    check(placed.pieceAt(at) != piece, "the saved zombie at " + at.toShortString() + " isn't in a later piece's box any more");
                    check(placed.mobChanges(level).isEmpty(), "right after placing, the outpost's mobs show changes: " + placed.mobChanges(level).size());
                    zombies.get(0).discard();
                    List<PlacedStructure.MobChange> changes = placed.mobChanges(level);
                    check(changes.size() == 1, "taking the zombie out gives " + changes.size() + " mob changes, not 1");
                    PlacedStructure.MobChange change = changes.get(0);
                    check(change.nbt() == null && change.type().equals(zombieType), "taking the zombie out isn't a removal of a zombie: " + change);
                    check(change.piece() == piece && change.local().distanceTo(local[0]) <= MobPatches.NEAR,
                            "taking out the zombie " + template[0] + " placed is saved onto " + change.piece().template().id() + " at " + change.local()
                                    + ", not onto " + template[0] + " at " + local[0]);
                    putAway.run();
                }
            } catch (IllegalStateException e) {
                failed[0] = e.getMessage();
                putAway.run();
            }
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            helper.assertTrue(phase[0] == 3, "still running");
        });
    }

    private static void check(boolean ok, String problem) {
        if (!ok) {
            throw new IllegalStateException(problem);
        }
    }

    /**
     * A mob a player adds in an edit plot, as with a spawn egg, is let in frozen and counted as
     * unsaved. Saved, it's in the template after /reload and in a copy placed again, frozen; killed
     * there and saved, its saved change is taken back. The test's patches are then put away and the
     * changed template dropped, so later tests load it as it was.
     */
    public static void editSavedMobsShowAfterReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-mobs"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        BlockPatches.reloaded();
        MobPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(server);
        String[] failed = {null};
        int[] phase = {0};
        Spot[] ground = {null};
        int[] reloadsBefore = {0};
        List<CompletableFuture<Void>> reloads = new ArrayList<>();
        Runnable putAway = () -> {
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.load();
            MobPatches.load();
            ServerConfig.set(before);
            if (ground[0] != null) {
                ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(ground[0].piece().template().id());
            }
            JesServer.invalidate();
            LootIndexStore.refresh(server);
            phase[0] = 3;
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            failed[0] = "editing " + OUTPOST + " was refused: " + entered.message().getString();
            putAway.run();
        }
        helper.succeedWhen(() -> {
            try {
                if (phase[0] == 0) {
                    PlacedStructure placed = EditSessions.placed(OUTPOST);
                    helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
                    BlockPos floor = null;
                    for (Map.Entry<Long, Spot> entry : owned(placed).entrySet()) {
                        BlockPos pos = BlockPos.of(entry.getKey());
                        if (floor == null && entry.getValue().expected().isCollisionShapeFullBlock(level, pos) && level.getBlockState(pos.above()).isAir()
                                && level.getBlockState(pos.above(2)).isAir() && entry.getValue().piece() == placed.pieceAt(pos.above())) {
                            floor = pos;
                            ground[0] = entry.getValue();
                        }
                    }
                    if (floor == null) {
                        failed[0] = "the outpost has no floor with room for a mob";
                        putAway.run();
                        helper.fail(failed[0]);
                    }
                    int unsavedBefore = placed.unsaved(level, false);
                    Zombie zombie = new Zombie(level);
                    zombie.setPos(floor.getX() + 0.5, floor.getY() + 1, floor.getZ() + 0.5);
                    zombie.setCustomName(Component.literal("Kept"));
                    level.addFreshEntity(zombie);
                    if (zombie.isRemoved() || !zombie.isNoAi() || !zombie.isInvulnerable()) {
                        failed[0] = "a mob added in the plot wasn't let in frozen";
                        putAway.run();
                        helper.fail(failed[0]);
                    }
                    if (placed.unsaved(level, false) != unsavedBefore + 1) {
                        failed[0] = "a mob added in the plot counts " + (placed.unsaved(level, false) - unsavedBefore) + " unsaved changes, not 1";
                        putAway.run();
                        helper.fail(failed[0]);
                    }
                    EditSessions.Saved saved = EditSessions.save(player);
                    if (!saved.done()) {
                        failed[0] = "the save failed: " + saved.message().getString();
                        putAway.run();
                        helper.fail(failed[0]);
                    }
                    EditSessions.leave(player);
                    reloadsBefore[0] = JesServer.reloads();
                    reloads.add(TestSupport.reload(server));
                    phase[0] = 1;
                }
                if (phase[0] == 1) {
                    helper.assertTrue(reloads.get(reloads.size() - 1).isDone() && JesServer.reloads() > reloadsBefore[0], "still reloading");
                    ResourceLocation id = ground[0].piece().template().id();
                    StructureTemplate template = server.getStructureManager().get(id).orElse(null);
                    boolean kept = template != null && ((StructureTemplateAccessor) template).justenoughstructures$entities().stream()
                            .anyMatch(info -> "minecraft:zombie".equals(Nbt.string(info.nbt, "id")) && info.nbt.toString().contains("Kept"));
                    if (!kept) {
                        failed[0] = "after /reload " + id + " has no saved zombie";
                        putAway.run();
                        helper.fail(failed[0]);
                    }
                    ServerConfig.set(packToolsFor(0));
                    EditSessions.Result again = EditSessions.enter(player, OUTPOST);
                    if (!again.done()) {
                        failed[0] = "editing " + OUTPOST + " again was refused: " + again.message().getString();
                        putAway.run();
                        helper.fail(failed[0]);
                    }
                    phase[0] = 2;
                }
                if (phase[0] == 2) {
                    PlacedStructure placed = EditSessions.placed(OUTPOST);
                    helper.assertTrue(placed != null, OUTPOST + " isn't placed again yet");
                    List<Zombie> zombies = level.getEntitiesOfClass(Zombie.class, AABB.of(placed.area()), zombie -> "Kept".equals(zombie.getName().getString()));
                    // The zombie is in the template, so every piece placed from it has one.
                    long copies = placed.pieces().stream().filter(piece -> piece.template().id().equals(ground[0].piece().template().id())).count();
                    if (zombies.size() != copies || !zombies.stream().allMatch(Zombie::isNoAi)) {
                        failed[0] = "placed again after /reload, " + OUTPOST + " has " + zombies.size() + " saved zombies in " + copies
                                + " pieces of " + ground[0].piece().template().id() + ", all frozen " + zombies.stream().allMatch(Zombie::isNoAi);
                    } else if (placed.unsaved(level, false) != 0) {
                        failed[0] = "placed again after /reload, " + OUTPOST + " has " + placed.unsaved(level, false) + " unsaved changes";
                    } else {
                        zombies.get(0).discard();
                        EditSessions.Saved saved = EditSessions.save(player);
                        if (!saved.done() || MobPatches.all().stream().anyMatch(patch -> patch.template().equals(ground[0].piece().template().id()))) {
                            failed[0] = "taking the saved zombie out again didn't take its saved change back: " + saved.message().getString() + ", " + MobPatches.all();
                        }
                    }
                    putAway.run();
                }
                helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            } catch (RuntimeException e) {
                if (phase[0] != 3 && !String.valueOf(e.getMessage()).contains("yet") && !String.valueOf(e.getMessage()).contains("reloading")) {
                    failed[0] = String.valueOf(e.getMessage());
                    putAway.run();
                }
                throw e;
            }
        });
    }

    private static void saves(GameTestHelper helper, ServerLevel level, ServerPlayer player, PlacedStructure placed) {
        Map<Long, Spot> owned = owned(placed);
        BlockPos solid = null;
        BlockPos empty = null;
        BlockPos jigsaw = null;
        for (Map.Entry<Long, Spot> entry : owned.entrySet()) {
            BlockState expected = entry.getValue().expected();
            BlockPos pos = BlockPos.of(entry.getKey());
            if (expected.is(Blocks.JIGSAW)) {
                jigsaw = jigsaw == null ? pos : jigsaw;
            } else if (expected.isAir()) {
                empty = empty == null && !pos.equals(solid) ? pos : empty;
            } else if (!expected.hasBlockEntity() && expected.isCollisionShapeFullBlock(level, pos)) {
                solid = solid == null ? pos : solid;
            }
        }
        helper.assertTrue(solid != null && empty != null && jigsaw != null, "the outpost has no solid block, empty spot and jigsaw block to change");
        BoundingBox area = placed.area();
        BlockPos outside = new BlockPos(area.minX(), area.maxY() - 1, area.minZ());
        helper.assertTrue(!owned.containsKey(outside.asLong()) && !placed.inCodeBuilt(outside), "the plot's corner is in a piece");
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlock(solid, Blocks.GOLD_BLOCK.defaultBlockState(), flags);
        level.setBlock(empty, Blocks.STRUCTURE_VOID.defaultBlockState(), flags);
        level.setBlock(jigsaw, Blocks.STONE.defaultBlockState(), flags);
        level.setBlock(outside, Blocks.GLASS.defaultBlockState(), flags);

        EditSessions.Saved saved = EditSessions.save(player);
        helper.assertTrue(saved.done(), "the save failed: " + saved.message().getString());
        assertKey(helper, saved.message(), "commands.justenoughstructures.edit.saved", 2);
        helper.assertTrue(saved.warnings().size() == 2, "expected two warnings, got " + saved.warnings().stream().map(Component::getString).toList());
        assertKey(helper, saved.warnings().get(0), "commands.justenoughstructures.edit.ignored_outside", 1);
        assertKey(helper, saved.warnings().get(1), "commands.justenoughstructures.edit.ignored_jigsaw", 1);
        helper.assertTrue(saved.warnings().get(0).getStyle().getColor() != null
                && saved.warnings().get(0).getStyle().getColor().equals(TextColor.fromLegacyFormat(ChatFormatting.YELLOW)), "the warning isn't yellow");

        Spot gold = owned.get(solid.asLong());
        BlockPatches.Patch goldPatch = BlockPatches.find(gold.piece().template().id(), gold.piece().palette(), gold.local());
        helper.assertTrue(goldPatch != null && goldPatch.block() != null && goldPatch.block().is(Blocks.GOLD_BLOCK),
                "the gold block wasn't saved to " + gold.piece().template().id() + " at " + gold.local().toShortString() + ": " + goldPatch);
        Spot voided = owned.get(empty.asLong());
        BlockPatches.Patch voidPatch = BlockPatches.find(voided.piece().template().id(), voided.piece().palette(), voided.local());
        helper.assertTrue(voidPatch != null && voidPatch.block() == null,
                "the structure void wasn't saved as an empty spot of " + voided.piece().template().id() + " at " + voided.local().toShortString() + ": " + voidPatch);
        Spot locked = owned.get(jigsaw.asLong());
        helper.assertTrue(BlockPatches.find(locked.piece().template().id(), locked.piece().palette(), locked.local()) == null, "the locked jigsaw's change was saved");

        EditSessions.Saved again = EditSessions.save(player);
        helper.assertTrue(!again.done(), "a save with nothing new saved something");
        assertKey(helper, again.message(), "commands.justenoughstructures.edit.nothing_changed", -1);

        level.setBlock(solid, gold.expected(), flags);
        EditSessions.Saved putBack = EditSessions.save(player);
        helper.assertTrue(putBack.done(), "putting the block back wasn't saved: " + putBack.message().getString());
        helper.assertTrue(BlockPatches.find(gold.piece().template().id(), gold.piece().palette(), gold.local()) == null,
                "putting the block back didn't take its saved change back");
        helper.assertTrue(BlockPatches.find(voided.piece().template().id(), voided.piece().palette(), voided.local()) != null,
                "putting one block back took another's saved change back");
    }

    /** That {@code component} is the lang key {@code key}, with {@code count} as its first value unless it's -1. */
    private static void assertKey(GameTestHelper helper, Component component, String key, int count) {
        helper.assertTrue(component.getContents() instanceof TranslatableContents translatable && translatable.getKey().equals(key),
                "expected " + key + ", got " + component.getString());
        Object[] args = ((TranslatableContents) component.getContents()).getArgs();
        helper.assertTrue(count == -1 || args.length > 0 && String.valueOf(count).equals(String.valueOf(args[0])),
                "expected " + count + " in " + component.getString());
    }

    /**
     * A mob the structure brings as it's placed, or a player adds, stays, frozen: no AI, can't be hurt,
     * silent, and isn't despawned, even on Peaceful. One the dimension adds as it ticks, as a spawner
     * adds its mobs, is turned away (on Fabric, removed on the next tick).
     */
    public static void editMobsAreFrozenAndOthersTurnedAway(GameTestHelper helper) {
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        BlockPos at = EditPlots.middle(60);
        // Held as a plot's chunks are, and filled once they tick, as plots are.
        level.setChunkForced(at.getX() >> 4, at.getZ() >> 4, true);
        // Peaceful takes monsters out of every other level on their next tick.
        Difficulty difficulty = level.getDifficulty();
        level.getServer().setDifficulty(Difficulty.PEACEFUL, true);
        whenTicking(helper, level, at, () -> {
            Zombie placed = new Zombie(level);
            placed.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            Zombie spawned = new Zombie(level);
            spawned.setPos(at.getX() + 2.5, at.getY(), at.getZ() + 0.5);
            // Frozen already, as one placed earlier is when its chunk loads again.
            Zombie reloaded = new Zombie(level);
            reloaded.setPos(at.getX() + 4.5, at.getY(), at.getZ() + 0.5);
            EditMobs.freeze(reloaded);
            // Added outside the dimension's own tick, as a spawn egg or /summon adds one.
            Zombie added = new Zombie(level);
            added.setPos(at.getX() + 6.5, at.getY(), at.getZ() + 0.5);
            EditMobs.placing(() -> level.addFreshEntity(placed));
            // As a spawner adds one, while the dimension ticks.
            EditMobs.ticking(true);
            try {
                level.addFreshEntity(spawned);
            } finally {
                EditMobs.ticking(false);
            }
            // Refused outright, or on Fabric still there until the next tick, marked so the plot leaves it out of its mobs.
            boolean marked = level.getEntity(spawned.getUUID()) == null || EditMobs.turnedAway(spawned);
            level.addFreshEntity(reloaded);
            level.addFreshEntity(added);
            helper.runAfterDelay(3, () -> {
                try {
                    helper.assertTrue(!placed.isRemoved() && level.getEntity(placed.getUUID()) == placed, "a mob placed with the structure was turned away");
                    helper.assertTrue(placed.isNoAi() && placed.isInvulnerable() && placed.isSilent(), "a mob placed with the structure isn't frozen");
                    helper.assertTrue(marked, "a mob turned away was left in the level until the next tick without being marked as turned away");
                    helper.assertTrue(level.getEntity(spawned.getUUID()) == null, "a mob added to the edit dimension outside a placement is still there");
                    helper.assertTrue(!reloaded.isRemoved() && level.getEntity(reloaded.getUUID()) == reloaded, "a frozen mob coming back with its chunk was turned away");
                    helper.assertTrue(!added.isRemoved() && added.isNoAi() && added.isInvulnerable(), "a mob a player added wasn't let in frozen");
                } finally {
                    added.discard();
                    placed.discard();
                    spawned.discard();
                    reloaded.discard();
                    level.setChunkForced(at.getX() >> 4, at.getZ() >> 4, false);
                    level.getServer().setDifficulty(difficulty, true);
                }
                helper.succeed();
            });
        });
    }

    /**
     * Runs {@code then} once {@code at} ticks its entities. The chunk and its entities load on other
     * threads, in real time, while game test servers on 26.1 and later run ticks as fast as they can, so
     * a test's whole timeout can pass in under a second. Each tick spent waiting is held to
     * {@link #WAIT_MILLIS}, so the wait is real time on every build.
     */
    private static void whenTicking(GameTestHelper helper, ServerLevel level, BlockPos at, Runnable then) {
        if (level.isPositionEntityTicking(at)) {
            then.run();
            return;
        }
        try {
            Thread.sleep(WAIT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        helper.runAfterDelay(1, () -> whenTicking(helper, level, at, then));
    }

    private static final long WAIT_MILLIS = 50;

    private static void check(GameTestHelper helper, ServerLevel level, ServerPlayer player, ResourceLocation structure, PlacedStructure placed,
                              boolean jigsaws, boolean hasVoids) {
        helper.assertTrue(!placed.pieces().isEmpty(), structure + " was placed with no template pieces");
        // The template that fills each spot last owns it, as in real generation.
        Map<Long, BlockState> owned = new HashMap<>();
        for (PlacedStructure.Piece piece : placed.pieces()) {
            StructurePlaceSettings settings = piece.settings();
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                BlockPos world = StructureTemplate.calculateRelativePosition(settings, info.pos()).offset(piece.offset());
                owned.put(world.asLong(), info.state().mirror(settings.getMirror()).rotate(settings.getRotation()));
            }
        }
        int jigsawBlocks = 0;
        for (Map.Entry<Long, BlockState> spot : owned.entrySet()) {
            BlockPos pos = BlockPos.of(spot.getKey());
            BlockState here = level.getBlockState(pos);
            helper.assertTrue(here.equals(spot.getValue()), "at " + pos.toShortString() + " " + structure + " shows " + here + ", not its template's " + spot.getValue());
            if (here.is(Blocks.JIGSAW)) {
                jigsawBlocks++;
            }
        }
        helper.assertTrue(!jigsaws || jigsawBlocks > 0, structure + "'s jigsaw blocks weren't kept");
        int voids = 0;
        for (PlacedStructure.Piece piece : placed.pieces()) {
            BoundingBox box = piece.box();
            for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
                if (owned.containsKey(pos.asLong()) || placed.inCodeBuilt(pos)) {
                    continue;
                }
                helper.assertTrue(level.getBlockState(pos).is(Blocks.STRUCTURE_VOID), "the empty spot " + pos.toShortString() + " in a piece of " + structure
                        + " isn't a structure void but " + level.getBlockState(pos));
                voids++;
            }
        }
        helper.assertTrue(!hasVoids || voids > 0, structure + " has no structure voids in its pieces");
        BoundingBox area = placed.area();
        // One layer of barrier blocks where the preview's ground had its top, and nothing under it.
        BlockState floor = level.getBlockState(new BlockPos(area.minX(), 63, area.minZ()));
        helper.assertTrue(floor.is(Blocks.BARRIER), structure + "'s floor at its edge, at y 63, is " + floor + ", not a barrier");
        BlockState under = level.getBlockState(new BlockPos(area.minX(), 62, area.minZ()));
        helper.assertTrue(under.isAir(), structure + "'s floor is more than one layer: at y 62 is " + under);
        for (Mob mob : level.getEntitiesOfClass(Mob.class, AABB.of(area))) {
            helper.assertTrue(mob.isNoAi() && mob.isInvulnerable() && mob.isSilent(), structure + "'s " + mob + " isn't frozen");
        }
        BlockPos arrival = placed.arrival();
        helper.assertTrue(Players.level(player) == level && player.blockPosition().distManhattan(arrival) <= 2,
                "the player wasn't brought beside " + structure + ": they're at " + player.blockPosition().toShortString() + ", not " + arrival.toShortString());
    }
}
