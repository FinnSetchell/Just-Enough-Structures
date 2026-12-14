package com.finndog.justenoughstructures.gametest;

import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerPlayer;
//? if <1.21 {
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
//?}

/** Players for tests to act as. */
final class TestPlayers {
    private TestPlayers() {
    }

    /** A creative player in the test's level, like {@link GameTestHelper#makeMockServerPlayerInLevel()} makes. */
    static ServerPlayer mock(GameTestHelper helper) {
        //? if <1.21 {
        // The game's own mock player has no netty channel before 1.20.2, which Forge's joining code
        // reaches for and told() reads from, so this one gets a stand-in.
        ServerLevel level = helper.getLevel();
        ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "test-mock-player")) {
            @Override
            public boolean isSpectator() {
                return false;
            }

            @Override
            public boolean isCreative() {
                return true;
            }
        };
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player);
        return player;
        //?} else {
        /*return helper.makeMockServerPlayerInLevel();
        *///?}
    }

    /** Every chat message sent to a mock player so far, in order, from what went out on its connection. */
    static List<Component> told(ServerPlayer player) {
        EmbeddedChannel channel = channel(player);
        channel.runPendingTasks();
        List<Component> told = new ArrayList<>();
        for (Object sent : channel.outboundMessages()) {
            if (sent instanceof ClientboundSystemChatPacket chat) {
                told.add(chat.content());
            }
        }
        return told;
    }

    /** The stand-in channel of a mock player's connection, which the game keeps to itself. */
    private static EmbeddedChannel channel(ServerPlayer player) {
        try {
            for (Class<?> type = player.connection.getClass(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (field.getType() == Connection.class) {
                        field.setAccessible(true);
                        Object connection = field.get(player.connection);
                        for (Field inner : Connection.class.getDeclaredFields()) {
                            if (inner.getType() == Channel.class) {
                                inner.setAccessible(true);
                                return (EmbeddedChannel) inner.get(connection);
                            }
                        }
                    }
                }
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        throw new IllegalStateException("a mock player has no channel");
    }
}
