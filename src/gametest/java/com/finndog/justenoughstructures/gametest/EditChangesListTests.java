package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.EditDataTests.check;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.screen.ChangeRows;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.EditCodecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.server.BlockData;
import com.finndog.justenoughstructures.server.EditHelp;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.Vec3;

/**
 * The list of a player's changes in an edit plot, as the screen before a save shows it: each change once,
 * with where it is, what the mod placed there and what's there now, those a save leaves out too, and the
 * same changes the save then keeps.
 */
public final class EditChangesListTests {
    private EditChangesListTests() {
    }

    /**
     * An unchanged plot lists nothing. Then a block is put in an empty spot, a solid one taken out, the
     * template's loot chest given items and a block put outside every piece: each is listed once, though
     * the first three are copied into other copies of their piece. The save keeps the three in pieces,
     * each as the list has it, and the one outside is still listed after.
     */
    public static void editChangesListShowsEachChange(GameTestHelper helper) {
        List<EditDataTests.Target> spots = new ArrayList<>();
        BlockPos[] outside = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    check(EditSessions.changes(plot.player()).isEmpty(), "the plot as placed lists changes: " + EditSessions.changes(plot.player()));
                    spots.add(EditDataTests.copied(plot, spot -> spot.expected().isAir()).get(0));
                    spots.add(EditDataTests.solid(plot, 1).get(0));
                    spots.add(EditDataTests.ownChest(plot));
                    BoundingBox area = plot.placed().area();
                    outside[0] = new BlockPos(area.minX(), area.maxY() - 1, area.minZ());
                    check(plot.placed().spotAt(outside[0]) == null && !plot.placed().inCodeBuilt(outside[0]), "the plot's corner is in a piece");
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.GOLD_BLOCK.defaultBlockState(), EditDataTests.FLAGS);
                    plot.level().setBlock(plot.first(spots.get(1)), Blocks.AIR.defaultBlockState(), EditDataTests.FLAGS);
                    EditDataTests.container(plot, spots.get(2)).setItem(3, new ItemStack(Items.DIAMOND, 5));
                    plot.level().setBlock(outside[0], Blocks.GLASS.defaultBlockState(), EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    List<PlacedStructure.Listed> listed = EditSessions.changes(plot.player());
                    check(listed.size() == 4, "4 changes are listed as " + listed.size() + ": " + names(listed));
                    PlacedStructure.Listed placed = inPiece(plot, listed, spots.get(0));
                    check(placed.before().isAir() && placed.after().is(Blocks.GOLD_BLOCK) && placed.afterData() == null,
                            "the gold block put in an empty spot is listed as " + name(placed));
                    PlacedStructure.Listed removed = inPiece(plot, listed, spots.get(1));
                    check(!removed.before().isAir() && removed.after().isAir(), "the block taken out is listed as " + name(removed));
                    PlacedStructure.Listed chest = inPiece(plot, listed, spots.get(2));
                    check(chest.before().is(Blocks.CHEST) && chest.after().is(Blocks.CHEST), "the chest is listed as " + name(chest));
                    check(chest.beforeData() != null && chest.beforeData().toString().contains("LootTable") && !chest.beforeData().toString().contains("diamond"),
                            "the chest is listed as the mod placed it with " + chest.beforeData());
                    check(chest.afterData() != null && chest.afterData().toString().contains("minecraft:diamond"), "the chest is listed as holding " + chest.afterData());
                    PlacedStructure.Listed glass = listed.stream().filter(change -> change.world().equals(outside[0])).findFirst()
                            .orElseThrow(() -> new IllegalStateException("the glass outside the pieces isn't listed: " + names(listed)));
                    check(glass.kind() == PlacedStructure.Kind.OUTSIDE && glass.spot() == null && glass.before().isAir() && glass.after().is(Blocks.GLASS),
                            "the glass outside the pieces is listed as " + name(glass));
                    plot.save(3, "the three changes in pieces");
                    for (PlacedStructure.Listed change : listed) {
                        if (change.kind() == PlacedStructure.Kind.IN_PIECE) {
                            saved(plot, change);
                        }
                    }
                    List<PlacedStructure.Listed> left = EditSessions.changes(plot.player());
                    check(left.size() == 1 && left.get(0).world().equals(outside[0]), "after the save, the list holds " + names(left));
                    return true;
                }), () -> {
        });
    }

    /**
     * Undo in the Your changes list puts the mod's block back: a gold block put in a piece goes from every
     * copy of the piece, whichever copy it's undone from, diamonds put in the template's loot chest go
     * from every copy and its loot table comes back, and a block put outside every piece goes back to
     * what was there. A place named twice is written once, and one outside the plot not at all. The list
     * is empty after, and a save has nothing to keep.
     */
    public static void editChangesListUndoPutsBack(GameTestHelper helper) {
        List<EditDataTests.Target> spots = new ArrayList<>();
        BlockPos[] outside = {null};
        BlockState[] was = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    spots.add(EditDataTests.copied(plot, spot -> spot.expected().isAir()).get(0));
                    spots.add(EditDataTests.ownChest(plot));
                    BoundingBox area = plot.placed().area();
                    outside[0] = new BlockPos(area.minX(), area.maxY() - 1, area.minZ());
                    check(plot.placed().spotAt(outside[0]) == null && !plot.placed().inCodeBuilt(outside[0]), "the plot's corner is in a piece");
                    was[0] = plot.level().getBlockState(outside[0]);
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.GOLD_BLOCK.defaultBlockState(), EditDataTests.FLAGS);
                    EditDataTests.container(plot, spots.get(1)).setItem(3, new ItemStack(Items.DIAMOND, 5));
                    plot.level().setBlock(outside[0], Blocks.GLASS.defaultBlockState(), EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    List<BlockPos> copies = plot.copies(spots.get(0));
                    for (BlockPos copy : copies) {
                        check(plot.level().getBlockState(copy).is(Blocks.GOLD_BLOCK), "the gold block didn't reach " + copy.toShortString());
                    }
                    List<PlacedStructure.Listed> listed = EditSessions.changes(plot.player());
                    PlacedStructure.Listed gold = inPiece(plot, listed, spots.get(0));
                    check(gold.inPiece() != null && gold.inPiece().is(Blocks.GOLD_BLOCK), "the gold block is in the piece as " + gold.inPiece());
                    List<BlockPos> chests = plot.copies(spots.get(1));
                    for (BlockPos chest : chests) {
                        check(EditDataTests.data(plot, chest).contains("minecraft:diamond"), "the diamonds didn't reach the chest at " + chest.toShortString());
                    }
                    BlockPos beyond = new BlockPos(plot.placed().area().maxX() + 5, outside[0].getY(), outside[0].getZ());
                    BlockState beyondWas = plot.level().getBlockState(beyond);
                    BlockPos last = copies.get(copies.size() - 1);
                    EditSessions.Result undone = EditSessions.undo(plot.player(), List.of(last, last, chests.get(chests.size() - 1), outside[0], beyond));
                    check(undone.done(), "the undo was refused: " + undone.message().getString());
                    Object written = ((TranslatableContents) undone.message().getContents()).getArgs()[0];
                    check(String.valueOf(written).equals(String.valueOf(copies.size() + chests.size() + 1)),
                            "the undo wrote " + written + " blocks, not " + (copies.size() + chests.size() + 1));
                    for (BlockPos copy : copies) {
                        check(plot.level().getBlockState(copy).isAir(), "the gold block is still at " + copy.toShortString());
                    }
                    for (BlockPos chest : chests) {
                        String data = EditDataTests.data(plot, chest);
                        check(!data.contains("minecraft:diamond") && data.contains("LootTable"), "the chest at " + chest.toShortString() + " holds " + data);
                    }
                    check(plot.level().getBlockState(beyond).equals(beyondWas), "a place outside the plot was written");
                    check(plot.level().getBlockState(outside[0]).equals(was[0]), "the corner holds " + plot.level().getBlockState(outside[0]) + ", not " + was[0]);
                    check(EditSessions.changes(plot.player()).isEmpty(), "after the undo, the list holds " + names(EditSessions.changes(plot.player())));
                    return true;
                },
                plot -> {
                    // A tick later, nothing undone has come back by being copied from another copy.
                    for (BlockPos copy : plot.copies(spots.get(0))) {
                        check(plot.level().getBlockState(copy).isAir(), "the gold block came back at " + copy.toShortString());
                    }
                    check(EditSessions.changes(plot.player()).isEmpty(), "a tick after the undo, the list holds " + names(EditSessions.changes(plot.player())));
                    plot.save(0, "nothing after the undo");
                    return true;
                }), () -> {
        });
    }

    /**
     * A spot changed and saved, then changed again before the next /reload, lists the saved block as what
     * was there before, in the plot and in its piece's template, which is what Undo then puts back at
     * every copy.
     */
    public static void editChangesListBeforeIsWhatWasSaved(GameTestHelper helper) {
        List<EditDataTests.Target> spots = new ArrayList<>();
        EditDataTests.play(helper, List.of(
                plot -> {
                    spots.add(EditDataTests.solid(plot, 1).get(0));
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.GOLD_BLOCK.defaultBlockState(), EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    plot.save(1, "the gold block");
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.DIAMOND_BLOCK.defaultBlockState(), EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    PlacedStructure.Listed diamond = inPiece(plot, EditSessions.changes(plot.player()), spots.get(0));
                    check(diamond.before().is(Blocks.GOLD_BLOCK) && diamond.after().is(Blocks.DIAMOND_BLOCK)
                                    && diamond.wasInPiece() != null && diamond.wasInPiece().is(Blocks.GOLD_BLOCK),
                            "after the gold block's save, the diamond block put in its place is listed as " + name(diamond) + ", in the piece from " + diamond.wasInPiece());
                    check(EditSessions.undo(plot.player(), List.of(diamond.world())).done(), "the undo was refused");
                    for (BlockPos copy : plot.copies(spots.get(0))) {
                        check(plot.level().getBlockState(copy).is(Blocks.GOLD_BLOCK), "undone, " + copy.toShortString() + " holds " + plot.level().getBlockState(copy));
                    }
                    check(EditSessions.changes(plot.player()).isEmpty(), "after the undo, the list holds " + names(EditSessions.changes(plot.player())));
                    return true;
                }), () -> {
        });
    }

    /**
     * A jigsaw block taken out of every copy of its piece while jigsaws are locked is listed once, at a
     * place showing it, as its piece's preview shows each template spot once. Undo puts it back in every copy.
     */
    public static void editChangesListShowsALockedJigsawOnce(GameTestHelper helper) {
        List<EditDataTests.Target> spots = new ArrayList<>();
        EditDataTests.play(helper, List.of(
                plot -> {
                    spots.add(EditDataTests.copied(plot, spot -> spot.expected().is(Blocks.JIGSAW)).stream().findFirst()
                            .orElseThrow(() -> new IllegalStateException("the outpost has no jigsaw block in two copies")));
                    for (BlockPos copy : plot.copies(spots.get(0))) {
                        plot.level().setBlock(copy, Blocks.AIR.defaultBlockState(), EditDataTests.FLAGS);
                    }
                    return true;
                },
                plot -> {
                    List<BlockPos> copies = plot.copies(spots.get(0));
                    PlacedStructure.Spot spot = new PlacedStructure.Spot(spots.get(0).template(), spots.get(0).palette(), spots.get(0).local());
                    List<PlacedStructure.Listed> listed = EditSessions.changes(plot.player()).stream().filter(change -> spot.equals(change.spot())).toList();
                    check(listed.size() == 1 && listed.get(0).kind() == PlacedStructure.Kind.LOCKED_JIGSAW && copies.contains(listed.get(0).world()),
                            "a jigsaw taken out of " + copies.size() + " copies is listed as " + names(listed));
                    check(EditSessions.undo(plot.player(), List.of(listed.get(0).world())).done(), "the undo was refused");
                    for (BlockPos copy : copies) {
                        check(plot.level().getBlockState(copy).is(Blocks.JIGSAW), "undone, " + copy.toShortString() + " holds " + plot.level().getBlockState(copy));
                    }
                    check(EditSessions.changes(plot.player()).isEmpty(), "after the undo, the list holds " + names(EditSessions.changes(plot.player())));
                    return true;
                }), () -> {
        });
    }

    /**
     * With two players editing the structure, an undo or a save by one sends both the list again, as an
     * update that only brings a list they have open up to date.
     */
    public static void editChangesListsOfEveryoneEditingStayCurrent(GameTestHelper helper) {
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        boolean[] modded = {false};
        ServerPlayer[] other = {null};
        List<EditDataTests.Target> spots = new ArrayList<>();
        EditDataTests.play(helper, List.of(
                plot -> {
                    ServerPlayer player = plot.player();
                    other[0] = TestPlayers.mock(helper);
                    other[0].setGameMode(GameType.CREATIVE);
                    JesNetwork.setServerCanSend((target, channel) -> target == player || target == other[0] ? modded[0] : canSendBefore.test(target, channel));
                    EditSessions.Result entered = EditSessions.enter(other[0], EditDataTests.OUTPOST);
                    check(entered.done(), "a second player couldn't edit the outpost: " + entered.message().getString());
                    spots.add(EditDataTests.solid(plot, 1).get(0));
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.GOLD_BLOCK.defaultBlockState(), EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    // Only for this step, as leaving the plot sends its outlines over the real network.
                    modded[0] = true;
                    try {
                        List<byte[]> mine = new ArrayList<>();
                        List<byte[]> theirs = MessageTests.sent(other[0], JesNetwork.TRANSFER, () -> mine.addAll(MessageTests.sent(plot.player(), JesNetwork.TRANSFER,
                                () -> check(EditSessions.undo(plot.player(), List.of(plot.first(spots.get(0)))).done(), "the undo was refused"))));
                        updated(plot, mine, "the player who undid", 0);
                        updated(plot, theirs, "the other player, after the undo", 0);
                        plot.level().setBlock(plot.first(spots.get(0)), Blocks.GOLD_BLOCK.defaultBlockState(), EditDataTests.FLAGS);
                        mine.clear();
                        theirs = MessageTests.sent(other[0], JesNetwork.TRANSFER, () -> mine.addAll(MessageTests.sent(plot.player(), JesNetwork.TRANSFER,
                                () -> plot.save(1, "the gold block put back"))));
                        updated(plot, mine, "the player who saved", 0);
                        updated(plot, theirs, "the other player, after the save", 0);
                        return true;
                    } finally {
                        modded[0] = false;
                    }
                }), () -> {
            JesNetwork.setServerCanSend(canSendBefore);
            if (other[0] != null) {
                EditSessions.leave(other[0]);
            }
        });
    }

    /** Checks that a player was sent one list, as an update, with this many changes in it. */
    private static void updated(EditDataTests.Plot plot, List<byte[]> sent, String who, int changes) {
        check(sent.size() == 1, who + " was sent " + sent.size() + " messages, not the list");
        Blobs.Part part = Blobs.Part.read(Blobs.fromBytes(plot.level().registryAccess(), sent.get(0)));
        check(part.kind() == JesNetwork.KIND_EDIT_CHANGES, who + " was sent kind " + part.kind() + ", not the list");
        EditCodecs.Changes list = EditCodecs.read(Blobs.fromBytes(plot.level().registryAccess(), Blobs.inflate(part.data())));
        check(list.update() && list.listed().size() == changes, who + " was sent a list to " + (list.update() ? "update" : "open") + " with " + names(list.listed()));
    }

    /**
     * The desert pyramid is built by its code. A block of the pyramid taken away is listed as a change in
     * a code-built piece, and a chest of its hidden room, below the piece's box, as one outside the
     * pieces, with the chest and loot table the structure placed there. A save leaves both out.
     */
    public static void editChangesListShowsCodeBuilt(GameTestHelper helper) {
        ResourceLocation pyramid = Ids.parse("desert_pyramid");
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(TestSupport.packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        EditSessions.Result entered = EditSessions.enter(player, pyramid);
        String[] problem = {null};
        helper.succeedWhen(() -> {
            if (problem[0] == null) {
                PlacedStructure placed = entered.done() ? EditCopyTests.placedInRealTime(pyramid) : null;
                helper.assertTrue(!entered.done() || placed != null, "the desert pyramid isn't placed yet");
                try {
                    problem[0] = placed == null ? "" : codeBuiltListed(level, player, placed);
                } finally {
                    EditSessions.leave(player);
                    ServerConfig.set(before);
                }
            }
            helper.assertTrue(entered.done(), "editing the desert pyramid was refused: " + entered.message().getString());
            helper.assertTrue(problem[0].isEmpty(), problem[0]);
        });
    }

    /** Takes a block of the pyramid and a chest away, and gives what's wrong with how they're listed, or nothing. */
    private static String codeBuiltListed(ServerLevel level, ServerPlayer player, PlacedStructure placed) {
        BlockPos block = BlockPos.betweenClosedStream(placed.area()).map(BlockPos::immutable)
                .filter(pos -> placed.inCodeBuilt(pos) && !level.getBlockState(pos).isAir() && !level.getBlockState(pos).hasBlockEntity()).findFirst().orElse(null);
        BlockPos chest = BlockPos.betweenClosedStream(placed.area()).map(BlockPos::immutable)
                .filter(pos -> level.getBlockState(pos).is(Blocks.CHEST)).findFirst().orElse(null);
        if (block == null || chest == null) {
            return "the desert pyramid has no block in a code-built piece (" + block + ") or no chest (" + chest + ")";
        }
        BlockState built = level.getBlockState(block);
        level.setBlock(block, Blocks.AIR.defaultBlockState(), EditDataTests.FLAGS);
        level.removeBlockEntity(chest);
        level.setBlock(chest, Blocks.AIR.defaultBlockState(), EditDataTests.FLAGS);
        List<PlacedStructure.Listed> listed = EditSessions.changes(player);
        PlacedStructure.Listed taken = at(listed, block);
        PlacedStructure.Listed emptied = at(listed, chest);
        if (taken == null || emptied == null) {
            return "the block taken from " + block.toShortString() + " or the chest from " + chest.toShortString() + " isn't listed: " + names(listed);
        }
        if (taken.kind() != PlacedStructure.Kind.CODE_BUILT || taken.spot() != null || !taken.before().equals(built) || !taken.after().isAir()) {
            return "the block taken from the pyramid is listed as " + name(taken);
        }
        PlacedStructure.Kind kind = placed.inCodeBuilt(chest) ? PlacedStructure.Kind.CODE_BUILT : PlacedStructure.Kind.OUTSIDE;
        if (emptied.kind() != kind || emptied.spot() != null || !emptied.before().is(Blocks.CHEST) || !emptied.after().isAir() || emptied.afterData() != null) {
            return "the chest taken away is listed as " + name(emptied) + " with " + emptied.afterData() + ", not as " + kind;
        }
        if (emptied.beforeData() == null || !emptied.beforeData().toString().contains("minecraft:chests/desert_pyramid")) {
            return "the chest taken away is listed as placed with " + emptied.beforeData();
        }
        return "";
    }

    private static PlacedStructure.Listed at(List<PlacedStructure.Listed> listed, BlockPos pos) {
        return listed.stream().filter(change -> change.world().equals(pos)).findFirst().orElse(null);
    }

    /** The list of changes comes through being sent as it went in, every kind of change, a missing block and data, and data of any size. */
    public static void editChangesListSurvivesBeingSent(GameTestHelper helper) {
        CompoundTag big = new CompoundTag();
        big.putString("LootTable", "minecraft:chests/simple_dungeon");
        big.putString("CustomName", "x".repeat(40000));
        // Past the 2 MiB a packet's NBT may hold, which a chest full of books can be.
        for (int i = 0; i < 40; i++) {
            big.putString("Page" + i, "x".repeat(60000));
        }
        CompoundTag sign = new CompoundTag();
        sign.putString("id", "minecraft:sign");
        PlacedStructure.Spot spot = new PlacedStructure.Spot(Ids.parse("pillager_outpost/watchtower"), 2, new BlockPos(3, 4, 5));
        List<PlacedStructure.Listed> listed = List.of(
                new PlacedStructure.Listed(new BlockPos(1000, 70, -3), spot, PlacedStructure.Kind.IN_PIECE, Blocks.CHEST.defaultBlockState(), big,
                        Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST), sign,
                        Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH), Blocks.CHEST.defaultBlockState()),
                new PlacedStructure.Listed(new BlockPos(-1, -64, 9), spot, PlacedStructure.Kind.LOCKED_JIGSAW, Blocks.JIGSAW.defaultBlockState(), null,
                        Blocks.STRUCTURE_VOID.defaultBlockState(), null),
                new PlacedStructure.Listed(new BlockPos(2, 3, 4), null, PlacedStructure.Kind.OUTSIDE, Blocks.AIR.defaultBlockState(), null, null, null),
                new PlacedStructure.Listed(new BlockPos(5, 6, 7), null, PlacedStructure.Kind.CODE_BUILT, Blocks.SANDSTONE.defaultBlockState(), null,
                        Blocks.AIR.defaultBlockState(), null));
        EditCodecs.Changes sent = new EditCodecs.Changes(Ids.parse("pillager_outpost"), new BoundingBox(-10, -64, 3, 400, 320, 512), listed,
                List.of(listed.get(0), new PlacedStructure.Listed(new BlockPos(1010, 70, -3), spot, PlacedStructure.Kind.IN_PIECE,
                        Blocks.CHEST.defaultBlockState(), null, Blocks.OAK_STAIRS.defaultBlockState(), sign)),
                List.of(new PlacedStructure.ListedMob(spot.template(), 2, Ids.parse("zombie"), new Vec3(3.5, 4, -0.25), sign, true),
                        new PlacedStructure.ListedMob(spot.template(), 0, Ids.parse("iron_golem"), new Vec3(0, 0, 0), null, false)), true);
        byte[] written = Blobs.toBytes(helper.getLevel().registryAccess(), buf -> EditCodecs.write(buf, sent));
        FriendlyByteBuf buf = Blobs.fromBytes(helper.getLevel().registryAccess(), written);
        EditCodecs.Changes read = EditCodecs.read(buf);
        helper.assertTrue(!buf.isReadable(), buf.readableBytes() + " bytes of the list were left unread");
        helper.assertTrue(read.structure().equals(sent.structure()) && read.shown().equals(sent.shown()),
                "the list came back for " + read.structure() + " in " + read.shown());
        helper.assertTrue(read.listed().equals(listed), "the changes came back as " + names(read.listed()));
        helper.assertTrue(read.copies().equals(sent.copies()), "the copies came back as " + names(read.copies()));
        helper.assertTrue(read.mobs().equals(sent.mobs()), "the mobs came back as " + read.mobs());
        helper.assertTrue(read.update(), "a list sent as an update came back as one to open");

        // The places the list's Undo uploads.
        List<BlockPos> places = List.of(new BlockPos(1000, 70, -3), new BlockPos(-30000000, -64, 29999999), BlockPos.ZERO);
        FriendlyByteBuf undo = Blobs.fromBytes(helper.getLevel().registryAccess(),
                Blobs.toBytes(helper.getLevel().registryAccess(), out -> PackToolsCodecs.writePlaces(out, places)));
        helper.assertTrue(PackToolsCodecs.readPlaces(undo).equals(places) && !undo.isReadable(), "the places to undo didn't come back as sent");
        helper.succeed();
    }

    /**
     * The Your changes list groups changes from one block to another, kept apart by whether a save keeps
     * them and why not, with the kept ones first and the biggest groups first among each.
     */
    public static void editChangesListGroupsRows(GameTestHelper helper) {
        PlacedStructure.Spot spot = new PlacedStructure.Spot(Ids.parse("pillager_outpost/watchtower"), 0, BlockPos.ZERO);
        BlockState planks = Blocks.DARK_OAK_PLANKS.defaultBlockState();
        BlockState spruce = Blocks.SPRUCE_PLANKS.defaultBlockState();
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        List<PlacedStructure.Listed> listed = List.of(
                new PlacedStructure.Listed(new BlockPos(0, 0, 0), spot, PlacedStructure.Kind.IN_PIECE, air, null, planks, null),
                new PlacedStructure.Listed(new BlockPos(1, 0, 0), spot, PlacedStructure.Kind.IN_PIECE, planks, null, spruce, null),
                new PlacedStructure.Listed(new BlockPos(2, 0, 0), null, PlacedStructure.Kind.OUTSIDE, air, null, planks, null),
                new PlacedStructure.Listed(new BlockPos(3, 0, 0), spot, PlacedStructure.Kind.IN_PIECE, planks, null, spruce, null),
                new PlacedStructure.Listed(new BlockPos(4, 0, 0), spot, PlacedStructure.Kind.IN_PIECE, stairs, null,
                        stairs.setValue(StairBlock.FACING, Direction.EAST), null),
                new PlacedStructure.Listed(new BlockPos(5, 0, 0), null, PlacedStructure.Kind.OUTSIDE, air, null, planks, null),
                new PlacedStructure.Listed(new BlockPos(6, 0, 0), null, PlacedStructure.Kind.CODE_BUILT, planks, null, air, null),
                new PlacedStructure.Listed(new BlockPos(7, 0, 0), null, PlacedStructure.Kind.OUTSIDE, null, null, null, null));
        List<ChangeRows.Row> rows = ChangeRows.of(listed);
        List<String> shown = rows.stream().map(row -> row.before() + ">" + row.after() + " " + row.kind() + " x" + row.changes().size()).toList();
        check(shown.equals(List.of(
                        Blocks.DARK_OAK_PLANKS + ">" + Blocks.SPRUCE_PLANKS + " IN_PIECE x2",
                        Blocks.AIR + ">" + Blocks.DARK_OAK_PLANKS + " IN_PIECE x1",
                        Blocks.OAK_STAIRS + ">" + Blocks.OAK_STAIRS + " IN_PIECE x1",
                        Blocks.AIR + ">" + Blocks.DARK_OAK_PLANKS + " OUTSIDE x2",
                        Blocks.DARK_OAK_PLANKS + ">" + Blocks.AIR + " CODE_BUILT x1",
                        Blocks.AIR + ">" + Blocks.AIR + " OUTSIDE x1")),
                "the rows came out as " + shown);
        check(rows.get(0).changes().equals(List.of(listed.get(1), listed.get(3))) && rows.get(0).kept() && !rows.get(3).kept(),
                "a row doesn't hold its changes in order, or says wrongly whether a save keeps them");
        check(ChangeRows.kept(rows) == 4 && ChangeRows.kept(List.of()) == 0, "a save would keep " + ChangeRows.kept(rows) + " of the rows' changes, not 4");

        // By piece: each piece and palette by id, then the changes in no piece.
        PlacedStructure.Spot base = new PlacedStructure.Spot(Ids.parse("pillager_outpost/base_plate"), 0, BlockPos.ZERO);
        PlacedStructure.Spot otherPalette = new PlacedStructure.Spot(Ids.parse("pillager_outpost/watchtower"), 1, BlockPos.ZERO);
        List<PlacedStructure.Listed> more = new ArrayList<>(listed);
        more.add(new PlacedStructure.Listed(new BlockPos(8, 0, 0), otherPalette, PlacedStructure.Kind.IN_PIECE, air, null, planks, null));
        more.add(new PlacedStructure.Listed(new BlockPos(9, 0, 0), base, PlacedStructure.Kind.LOCKED_JIGSAW, planks, null, air, null));
        List<ChangeRows.Group> groups = ChangeRows.groups(more);
        List<String> pieces = groups.stream().map(group -> group.template() + "#" + group.palette() + " " + group.rows().size()).toList();
        check(pieces.equals(List.of(base.template() + "#0 1", spot.template() + "#0 3", spot.template() + "#1 1", "null#-1 3")),
                "the pieces came out as " + pieces);
        check(groups.get(1).rows().equals(rows.subList(0, 3)) && groups.get(3).rows().equals(rows.subList(3, 6)) && !groups.get(3).inPiece(),
                "a piece's rows aren't grouped as the list without pieces has them");
        check(ChangeRows.keptInGroups(groups) == 5 && ChangeRows.groups(List.of()).isEmpty(), "a save would keep " + ChangeRows.keptInGroups(groups) + " changes, not 5");
        helper.succeed();
    }

    /**
     * {@code /jes edit changes} sends the list to a game with JES that may use Pack tools, as {@link EditSessions#changes}
     * has it, and offers a button for it in the help. A game without JES is told the status instead and has no
     * button, and a player who can't use Pack tools is sent nothing.
     */
    public static void editChangesListIsSentToPackToolsPlayers(GameTestHelper helper) {
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        boolean[] modded = {false};
        List<EditDataTests.Target> spots = new ArrayList<>();
        EditDataTests.play(helper, List.of(
                plot -> {
                    ServerPlayer player = plot.player();
                    JesNetwork.setServerCanSend((target, channel) -> target == player ? modded[0] : canSendBefore.test(target, channel));
                    spots.add(EditDataTests.solid(plot, 1).get(0));
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.GOLD_BLOCK.defaultBlockState(), EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    ServerPlayer player = plot.player();
                    EditSessions.Result[] result = {null};
                    List<byte[]> plain = MessageTests.sent(player, JesNetwork.TRANSFER, () -> result[0] = EditSessions.sendChanges(player));
                    check(plain.isEmpty() && result[0].done() && result[0].message() != null
                                    && "commands.justenoughstructures.edit.status".equals(((TranslatableContents) result[0].message().getContents()).getKey()),
                            "a game without JES was sent " + plain.size() + " messages and told " + result[0].message());
                    check(!helpCommands(player).contains("/jes edit changes"), "the help offers a game without JES the list of changes");

                    // Only for this step: leaving the plot sends its outlines over the real network, and NeoForge refuses
                    // those on a test connection that never agreed the channel.
                    modded[0] = true;
                    try {
                        check(helpCommands(player).contains("/jes edit changes"), "the help doesn't offer the list of changes: " + helpCommands(player));
                        List<byte[]> sent = MessageTests.sent(player, JesNetwork.TRANSFER, () -> result[0] = EditSessions.sendChanges(player));
                        check(result[0].done() && result[0].message() == null, "sending the list said " + result[0].message());
                        check(sent.size() == 1, "the list went in " + sent.size() + " messages");
                        Blobs.Part part = Blobs.Part.read(Blobs.fromBytes(plot.level().registryAccess(), sent.get(0)));
                        check(part.kind() == JesNetwork.KIND_EDIT_CHANGES && part.count() == 1, "the list went as kind " + part.kind() + " in " + part.count() + " parts");
                        EditCodecs.Changes changes = EditCodecs.read(Blobs.fromBytes(plot.level().registryAccess(), Blobs.inflate(part.data())));
                        List<PlacedStructure.Listed> listed = EditSessions.changes(player);
                        check(changes.structure().equals(EditDataTests.OUTPOST) && changes.shown().equals(plot.placed().shown()) && changes.listed().equals(listed)
                                && listed.size() == 1, "the list sent was " + changes.structure() + " " + names(changes.listed()) + ", not " + names(listed));
                        BoundingBox shown = plot.placed().shown();
                        List<PlacedStructure.Piece> grid = plot.placed().grid();
                        check(!grid.isEmpty() && grid.stream().noneMatch(cell -> shown.intersects(cell.box()))
                                        && plot.placed().pieces().stream().filter(piece -> !grid.contains(piece))
                                        .allMatch(piece -> shown.isInside(new BlockPos(piece.box().minX(), piece.box().minY(), piece.box().minZ()))
                                                && shown.isInside(new BlockPos(piece.box().maxX(), piece.box().maxY(), piece.box().maxZ()))),
                                "the structure's bounds " + shown + " take in the grid or miss some of its pieces");
                        // The gold shows at every copy of its spot in the structure, each sent for the preview, and none in the grid.
                        List<BlockPos> inShown = plot.copies(spots.get(0)).stream().filter(shown::isInside).toList();
                        List<BlockPos> sentAt = changes.copies().stream().map(PlacedStructure.Listed::world).toList();
                        check(!inShown.isEmpty() && sentAt.size() == inShown.size() && sentAt.containsAll(inShown)
                                        && changes.copies().stream().allMatch(copy -> copy.kind() == PlacedStructure.Kind.IN_PIECE
                                        && copy.spot().equals(listed.get(0).spot()) && copy.after().is(Blocks.GOLD_BLOCK)),
                                "the copies sent for the preview were " + names(changes.copies()) + ", not the gold at " + inShown);

                        ServerConfig.set(TestSupport.packToolsFor(4));
                        List<byte[]> denied = MessageTests.sent(player, JesNetwork.TRANSFER, () -> result[0] = EditSessions.sendChanges(player));
                        check(denied.isEmpty() && !result[0].done(), "a player who can't use Pack tools was sent " + denied.size() + " messages");
                        ServerConfig.set(TestSupport.packToolsFor(0));
                        return true;
                    } finally {
                        modded[0] = false;
                    }
                }), () -> JesNetwork.setServerCanSend(canSendBefore));
    }

    private static List<String> helpCommands(ServerPlayer player) {
        return EditControlsTests.clicks(EditHelp.lines(player)).stream().map(EditControlsTests.Click::command).toList();
    }

    /** The one listed change at the first place in the plot that shows a template spot, which must be one the save keeps. */
    private static PlacedStructure.Listed inPiece(EditDataTests.Plot plot, List<PlacedStructure.Listed> listed, EditDataTests.Target target) {
        PlacedStructure.Spot spot = new PlacedStructure.Spot(target.template(), target.palette(), target.local());
        List<PlacedStructure.Listed> found = listed.stream().filter(change -> spot.equals(change.spot())).toList();
        check(found.size() == 1, target + " is listed " + found.size() + " times: " + names(listed));
        PlacedStructure.Listed change = found.get(0);
        check(change.kind() == PlacedStructure.Kind.IN_PIECE && plot.copies(target).contains(change.world()),
                target + " is listed as " + change.kind() + " at " + change.world().toShortString() + ", not a place showing it: " + plot.copies(target));
        return change;
    }

    /** Checks that what the save kept for a listed change is the change listed: the mod's block, the player's, and its data. */
    private static void saved(EditDataTests.Plot plot, PlacedStructure.Listed change) {
        BlockPatches.Patch patch = BlockPatches.find(change.spot().template(), change.spot().palette(), change.spot().local());
        check(patch != null, "nothing was saved for " + name(change));
        StructurePlaceSettings settings = plot.placed().spotAt(change.world()).piece().settings();
        check(Objects.equals(shown(patch.original(), settings), change.before()), "the save has the mod's block as " + patch.original() + " where the list has " + name(change));
        check(Objects.equals(shown(patch.block(), settings), change.after()), "the save has " + patch.block() + " where the list has " + name(change));
        check(BlockData.same(patch.nbt(), change.afterData()), "the save has data " + patch.nbt() + " where the list has " + change.afterData());
    }

    /** A block of a template as the plot shows it, turned as its piece is: a structure void for none. */
    private static BlockState shown(BlockState block, StructurePlaceSettings settings) {
        return block == null ? Blocks.STRUCTURE_VOID.defaultBlockState() : block.mirror(settings.getMirror()).rotate(settings.getRotation());
    }

    private static List<String> names(List<PlacedStructure.Listed> listed) {
        return listed.stream().map(EditChangesListTests::name).toList();
    }

    private static String name(PlacedStructure.Listed change) {
        return change.kind() + " " + change.world().toShortString() + " " + change.before() + " -> " + change.after();
    }
}
