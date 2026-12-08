package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.key;
import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * What players edit with besides the blocks: rerolling the layout, and the bar along the top.
 */
public final class EditControlsTests {
    /** Built from jigsaw pieces placed at random, so another seed lays it out another way. */
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private EditControlsTests() {
    }

    /**
     * {@code /jes edit reroll [seed]}: refused while a save would keep changes; otherwise the structure
     * is placed again laid out with the seed given, the same layout each time for the same seed and
     * another than the first; with no seed given, another seed is picked.
     */
    public static void editRerollLaysOutWithTheSeed(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable after = () -> {
            EditSessions.leave(player);
            ServerConfig.set(before);
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(server);
        String[] failed = {null};
        int[] phase = {0};
        List<List<String>> layouts = new ArrayList<>();
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            try {
                if (phase[0] == 0) {
                    check(Objects.equals(EditSessions.seed(OUTPOST), StructureCapture.defaultSeed(OUTPOST)),
                            "the first placing isn't laid out with the preview's first seed but " + EditSessions.seed(OUTPOST));
                    layouts.add(layout(placed));
                    BlockPos solid = solidSpot(level, placed);
                    BlockState was = level.getBlockState(solid);
                    level.setBlock(solid, Blocks.GOLD_BLOCK.defaultBlockState(), FLAGS);
                    EditSessions.Result refused = EditSessions.reroll(player, 42L);
                    check(!refused.done() && key(refused.message()).equals("commands.justenoughstructures.edit.reroll_unsaved")
                                    && "1".equals(String.valueOf(((TranslatableContents) refused.message().getContents()).getArgs()[0])),
                            "rerolling with a change not saved wasn't refused for it: " + refused.message().getString());
                    check(EditSessions.placed(OUTPOST) == placed, "a refused reroll took the structure away");
                    level.setBlock(solid, was, FLAGS);
                    // Through the command, so its seed argument is checked as well.
                    server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), "jes edit reroll 42");
                    check(EditSessions.placed(OUTPOST) == null && Objects.equals(EditSessions.seed(OUTPOST), 42L),
                            "/jes edit reroll 42 didn't start placing it again with seed 42: seed " + EditSessions.seed(OUTPOST));
                    phase[0] = 1;
                    helper.assertTrue(false, "waiting for the reroll with seed 42");
                }
                if (phase[0] == 1) {
                    layouts.add(layout(placed));
                    EditSessions.Result again = EditSessions.reroll(player, 42L);
                    check(again.done(), "rerolling again was refused: " + again.message().getString());
                    phase[0] = 2;
                    helper.assertTrue(false, "waiting for the second reroll with seed 42");
                }
                layouts.add(layout(placed));
                check(layouts.get(1).equals(layouts.get(2)), "seed 42 laid " + OUTPOST + " out two ways: " + layouts.get(1) + " and " + layouts.get(2));
                check(!layouts.get(0).equals(layouts.get(1)), "seed 42 laid " + OUTPOST + " out as the first seed did: " + layouts.get(0));
                EditSessions.Result random = EditSessions.reroll(player, null);
                check(random.done() && !Objects.equals(EditSessions.seed(OUTPOST), 42L), "rerolling with no seed didn't pick another: " + EditSessions.seed(OUTPOST));
            } catch (RuntimeException e) {
                // A wait is the game test's own exception, and tried again next tick; anything else is a failure.
                if (!(e instanceof GameTestAssertException)) {
                    failed[0] = String.valueOf(e.getMessage());
                    after.run();
                }
                throw e;
            }
            after.run();
        });
    }

    /**
     * The bar along the top, as sent: the structure and its seed; nothing unsaved at first, then the
     * count after a change; the piece the player is in, by template and in its outline's colour, and
     * none once they're outside the pieces; and taken away when they stop editing.
     */
    public static void editBarShowsThePieceSeedAndUnsaved(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        List<Codecs.EditBar> sent = new ArrayList<>();
        JesNetwork.ServerSender senderBefore = JesNetwork.serverSender();
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        JesNetwork.setServerSender((target, channel, buf) -> {
            if (target != player) {
                senderBefore.send(target, channel, buf);
            } else if (channel.equals(JesNetwork.EDIT_BAR)) {
                sent.add(Codecs.readEditBar(buf));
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
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        PlacedStructure.Piece[] inside = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            Codecs.EditBar last = sent.isEmpty() ? null : sent.get(sent.size() - 1);
            try {
                if (inside[0] == null) {
                    helper.assertTrue(last != null && last.unsaved() == 0, "waiting for the bar once " + OUTPOST + " is placed");
                    check(OUTPOST.equals(last.structure()) && last.seed() == StructureCapture.defaultSeed(OUTPOST),
                            "the bar names another structure or seed: " + last);
                    check(last.piece() == null && !last.codeBuilt(), "where the player arrives, outside the pieces, the bar names a piece: " + last);
                    inside[0] = pieceToStandIn(placed);
                    BlockPos middle = middle(inside[0].box());
                    Players.teleport(player, level, middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5, 0.0F, 0.0F);
                    level.setBlock(solidSpot(level, placed), Blocks.GOLD_BLOCK.defaultBlockState(), FLAGS);
                    helper.assertTrue(false, "waiting for the bar to show the piece and the change");
                }
                helper.assertTrue(last.unsaved() == 1 && last.piece() != null, "waiting for the bar to show the piece and the change: " + last);
                check(last.piece().equals(inside[0].template().id()) && last.colour() == placed.colour(inside[0]),
                        "the bar names " + last.piece() + " in " + Integer.toHexString(last.colour()) + ", not the piece the player is in, "
                                + inside[0].template().id() + " in " + Integer.toHexString(placed.colour(inside[0])));
                check(placed.outlines().stream().anyMatch(box -> box.colour() == last.colour() && box.minX() == inside[0].box().minX()
                        && box.minY() == inside[0].box().minY() && box.minZ() == inside[0].box().minZ()), "the bar's colour isn't the piece's outline's");
                EditSessions.leave(player);
                check(sent.get(sent.size() - 1).structure() == null, "the bar wasn't taken away when the player left: " + sent.get(sent.size() - 1));
            } catch (RuntimeException e) {
                // A wait is the game test's own exception, and tried again next tick; anything else is a failure.
                if (!(e instanceof GameTestAssertException)) {
                    failed[0] = String.valueOf(e.getMessage());
                    after.run();
                }
                throw e;
            }
            after.run();
        });
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    /** A piece whose middle belongs to it, not to a later piece over it or one built by code. */
    private static PlacedStructure.Piece pieceToStandIn(PlacedStructure placed) {
        for (PlacedStructure.Piece piece : placed.pieces()) {
            if (placed.pieceAt(middle(piece.box())) == piece) {
                return piece;
            }
        }
        throw new IllegalStateException(OUTPOST + " has no piece whose middle is its own");
    }

    private static BlockPos middle(BoundingBox box) {
        return new BlockPos((box.minX() + box.maxX()) / 2, (box.minY() + box.maxY()) / 2, (box.minZ() + box.maxZ()) / 2);
    }

    /** A spot in a piece holding a plain solid block of its template. */
    private static BlockPos solidSpot(ServerLevel level, PlacedStructure placed) {
        for (PlacedStructure.Piece piece : placed.pieces()) {
            for (net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                BlockPos world = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
                        .calculateRelativePosition(piece.settings(), info.pos()).offset(piece.offset());
                BlockState state = level.getBlockState(world);
                if (placed.pieceAt(world) == piece && !state.isAir() && !state.is(Blocks.JIGSAW) && !state.hasBlockEntity()
                        && state.isCollisionShapeFullBlock(level, world)) {
                    return world;
                }
            }
        }
        throw new IllegalStateException(OUTPOST + " has no solid block to change");
    }

    /** Each piece's template, place and turn, in order. */
    private static List<String> layout(PlacedStructure placed) {
        return placed.pieces().stream()
                .map(piece -> piece.template().id() + "@" + piece.offset().toShortString() + "/" + piece.settings().getRotation())
                .toList();
    }
}
