package com.finndog.justenoughstructures.gametest;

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
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * What players edit with besides the blocks: the bar along the top.
 */
public final class EditControlsTests {
    /** Built from jigsaw pieces placed at random, so another seed lays it out another way. */
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private EditControlsTests() {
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
}
