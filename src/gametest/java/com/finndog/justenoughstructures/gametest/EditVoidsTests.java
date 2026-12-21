package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.VoidClicks;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.JesServer;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** How structure voids are in edit plots: drawn or not, and whether clicks stop at them. */
public final class EditVoidsTests {
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");

    private EditVoidsTests() {
    }

    /**
     * The view of the voids, as sent: shown and clicked through when the player arrives; each command
     * changes only its own half; leaving sends the game's own way back, not shown and clickable.
     */
    public static void editVoidsViewIsSent(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        List<Messages.EditVoids> sent = new ArrayList<>();
        JesNetwork.ServerSender senderBefore = JesNetwork.serverSender();
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        JesNetwork.setServerSender((target, channel, buf) -> {
            if (target != player) {
                senderBefore.send(target, channel, buf);
            } else if (channel.equals(JesNetwork.EDIT_VOIDS)) {
                sent.add(Messages.readEditVoids(buf));
            }
        });
        JesNetwork.setServerCanSend((target, channel) -> target == player || canSendBefore.test(target, channel));
        Runnable after = () -> {
            EditSessions.leave(player);
            JesServer.left(player);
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
            if (sent.isEmpty()) {
                // Each placing takes real time, while game test servers can run ticks as fast as they can,
                // so each tick spent waiting is held to a twentieth of a second.
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            helper.assertTrue(!sent.isEmpty(), "waiting for the voids' view as the player arrives in " + OUTPOST);
            try {
                check(sent.get(0).equals(new Messages.EditVoids(true, false)), "on arriving, voids aren't shown and clicked through: " + sent);
                EditSessions.Result hidden = EditSessions.showVoids(player, false);
                check(hidden.done() && hidden.message() == null, "hiding the voids says " + (hidden.message() == null ? "nothing but failed" : hidden.message().getString()));
                check(last(sent).equals(new Messages.EditVoids(false, false)), "hiding the voids sent " + last(sent));
                EditSessions.Result clickable = EditSessions.voidHitbox(player, true);
                check(clickable.done() && clickable.message() == null, "turning the voids' hitbox on says "
                        + (clickable.message() == null ? "nothing but failed" : clickable.message().getString()));
                check(last(sent).equals(new Messages.EditVoids(false, true)), "turning the voids' hitbox on sent " + last(sent));
                EditSessions.showVoids(player, true);
                check(last(sent).equals(new Messages.EditVoids(true, true)), "showing the voids again sent " + last(sent));
                int count = sent.size();
                EditSessions.leave(player);
                check(sent.size() == count + 1 && last(sent).equals(Messages.EditVoids.NONE),
                        "leaving didn't send voids back to the game's own way: " + sent);
            } catch (RuntimeException e) {
                if (!(e instanceof GameTestAssertException)) {
                    failed[0] = String.valueOf(e.getMessage());
                    after.run();
                    helper.fail(failed[0]);
                }
                throw e;
            }
            after.run();
        });
    }

    /**
     * A structure void has no shape in the edit dimension while clicks go through voids, so the game
     * looks past it, and its small cube while they stop at voids; anywhere else it always has its cube.
     */
    public static void voidsClickThroughWhenOff(GameTestHelper helper) {
        ServerLevel edit = EditPlots.level(helper.getLevel().getServer());
        BlockState state = Blocks.STRUCTURE_VOID.defaultBlockState();
        BlockPos pos = BlockPos.ZERO;
        try {
            VoidClicks.set(false);
            helper.assertTrue(state.getShape(edit, pos).isEmpty(), "with clicks going through, a void in the edit dimension still has a shape");
            helper.assertTrue(!state.getShape(helper.getLevel(), pos).isEmpty(), "a void outside the edit dimension lost its shape");
            VoidClicks.set(true);
            helper.assertTrue(!state.getShape(edit, pos).isEmpty(), "with clicks stopping at voids, a void in the edit dimension has no shape");
        } finally {
            VoidClicks.set(false);
        }
        helper.succeed();
    }

    private static Messages.EditVoids last(List<Messages.EditVoids> sent) {
        return sent.get(sent.size() - 1);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
