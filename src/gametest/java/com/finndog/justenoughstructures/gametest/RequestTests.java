package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.network.Requests;
import com.finndog.justenoughstructures.overrides.StructureNameFiles;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/**
 * The requests a client sends. For each one: it goes on its channel as the bytes this version of the
 * protocol sends, set out here by hand as the client wrote them before each request had its own
 * record, and the server reads back what was sent, using up every byte.
 */
public final class RequestTests {
    private RequestTests() {
    }

    public static void requestsWriteTheirBytes(GameTestHelper helper) {
        ResourceLocation igloo = Ids.parse("igloo");
        ResourceLocation table = Ids.parse("chests/igloo_chest");
        ResourceLocation spawner = Ids.parse("spawner");
        BlockPos pos = new BlockPos(3, -2, 70000);

        check(helper, new Requests.Capture(7, igloo, -5L, true, 1234567890123L), JesNetwork.REQUEST_CAPTURE, buf -> {
            buf.writeVarInt(7);
            buf.writeResourceLocation(igloo);
            buf.writeLong(-5L);
            buf.writeBoolean(true);
            buf.writeLong(1234567890123L);
        }, Requests.Capture::read);
        check(helper, new Requests.Loot(300, table, Long.MIN_VALUE, 27), JesNetwork.REQUEST_LOOT, buf -> {
            buf.writeVarInt(300);
            buf.writeResourceLocation(table);
            buf.writeLong(Long.MIN_VALUE);
            buf.writeVarInt(27);
        }, Requests.Loot::read);
        check(helper, new Requests.Odds(9, table), JesNetwork.REQUEST_ODDS, buf -> {
            buf.writeVarInt(9);
            buf.writeResourceLocation(table);
        }, Requests.Odds::read);
        check(helper, new Requests.Table(10, table), JesNetwork.REQUEST_TABLE, buf -> {
            buf.writeVarInt(10);
            buf.writeResourceLocation(table);
        }, Requests.Table::read);
        check(helper, new Requests.TableAction(11, table, JesNetwork.ACTION_REMOVE), JesNetwork.TABLE_ACTION, buf -> {
            buf.writeVarInt(11);
            buf.writeResourceLocation(table);
            buf.writeVarInt(JesNetwork.ACTION_REMOVE);
        }, Requests.TableAction::read);
        check(helper, new Requests.ContainerAction(12, igloo, pos, table), JesNetwork.CONTAINER_ACTION, buf -> {
            buf.writeVarInt(12);
            buf.writeResourceLocation(igloo);
            buf.writeBlockPos(pos);
            buf.writeBoolean(true);
            buf.writeResourceLocation(table);
        }, Requests.ContainerAction::read);
        check(helper, new Requests.ContainerAction(13, igloo, pos, null), JesNetwork.CONTAINER_ACTION, buf -> {
            buf.writeVarInt(13);
            buf.writeResourceLocation(igloo);
            buf.writeBlockPos(pos);
            buf.writeBoolean(false);
        }, Requests.ContainerAction::read);
        check(helper, new Requests.SpawnerAction(14, igloo, pos, "minecraft:zombie", spawner), JesNetwork.SPAWNER_ACTION, buf -> {
            buf.writeVarInt(14);
            buf.writeResourceLocation(igloo);
            buf.writeBlockPos(pos);
            buf.writeBoolean(true);
            buf.writeUtf("minecraft:zombie", 256);
            buf.writeResourceLocation(spawner);
        }, Requests.SpawnerAction::read);
        check(helper, new Requests.SpawnerAction(15, igloo, pos, "", spawner), JesNetwork.SPAWNER_ACTION, buf -> {
            buf.writeVarInt(15);
            buf.writeResourceLocation(igloo);
            buf.writeBlockPos(pos);
            buf.writeBoolean(true);
            buf.writeUtf("", 256);
            buf.writeResourceLocation(spawner);
        }, Requests.SpawnerAction::read);
        check(helper, new Requests.SpawnerAction(16, igloo, pos, null, null), JesNetwork.SPAWNER_ACTION, buf -> {
            buf.writeVarInt(16);
            buf.writeResourceLocation(igloo);
            buf.writeBlockPos(pos);
            buf.writeBoolean(false);
        }, Requests.SpawnerAction::read);
        check(helper, new Requests.Compass(17, igloo), JesNetwork.REQUEST_COMPASS, buf -> {
            buf.writeVarInt(17);
            buf.writeResourceLocation(igloo);
        }, Requests.Compass::read);
        check(helper, new Requests.Locate(18, igloo, true), JesNetwork.REQUEST_LOCATE, buf -> {
            buf.writeVarInt(18);
            buf.writeResourceLocation(igloo);
            buf.writeBoolean(true);
        }, Requests.Locate::read);

        ServerConfig.Settings settings = new ServerConfig.Settings(Set.of(igloo, Ids.parse("desert_pyramid")), Set.of("somemod"), 3, 4, false,
                new ServerConfig.PackTools(List.of("Dev", "Other"), 2), false);
        check(helper, new Requests.SaveRules(19, settings), JesNetwork.TOOLS_ACTION, buf -> {
            buf.writeVarInt(19);
            buf.writeVarInt(JesNetwork.TOOLS_RULES);
            PackToolsCodecs.writeSettings(buf, settings);
        }, Requests.ToolsAction::read);
        check(helper, new Requests.SaveStructure(20, igloo, "Under the snow", true), JesNetwork.TOOLS_ACTION, buf -> {
            buf.writeVarInt(20);
            buf.writeVarInt(JesNetwork.TOOLS_STRUCTURE);
            buf.writeResourceLocation(igloo);
            buf.writeUtf("Under the snow", PackToolsCodecs.MAX_NOTES);
            buf.writeBoolean(true);
        }, Requests.ToolsAction::read);
        check(helper, new Requests.Reload(21), JesNetwork.TOOLS_ACTION, buf -> {
            buf.writeVarInt(21);
            buf.writeVarInt(JesNetwork.TOOLS_RELOAD);
        }, Requests.ToolsAction::read);
        check(helper, new Requests.SaveName(22, igloo, "en_us", "Snow hut"), JesNetwork.TOOLS_ACTION, buf -> {
            buf.writeVarInt(22);
            buf.writeVarInt(JesNetwork.TOOLS_NAME);
            buf.writeResourceLocation(igloo);
            buf.writeUtf("en_us", StructureNameFiles.MAX_LANGUAGE);
            buf.writeUtf("Snow hut", StructureNameFiles.MAX_NAME);
        }, Requests.ToolsAction::read);
        check(helper, new Requests.Piece(25, igloo, 2), JesNetwork.TOOLS_ACTION, buf -> {
            buf.writeVarInt(25);
            buf.writeVarInt(JesNetwork.TOOLS_PIECE);
            buf.writeResourceLocation(igloo);
            buf.writeVarInt(2);
        }, Requests.ToolsAction::read);

        // Notes past the limit are cut to it before they're written, as the client always did.
        String longNotes = "n".repeat(PackToolsCodecs.MAX_NOTES + 40);
        byte[] cut = bytes(helper, new Requests.SaveStructure(23, igloo, longNotes, false)::write);
        same(helper, cut, bytes(helper, buf -> {
            buf.writeVarInt(23);
            buf.writeVarInt(JesNetwork.TOOLS_STRUCTURE);
            buf.writeResourceLocation(igloo);
            buf.writeUtf(longNotes.substring(0, PackToolsCodecs.MAX_NOTES), PackToolsCodecs.MAX_NOTES);
            buf.writeBoolean(false);
        }), "notes past the limit");

        // An action this version doesn't know reads as nothing, after its request id and number.
        byte[] unknown = bytes(helper, buf -> {
            buf.writeVarInt(24);
            buf.writeVarInt(99);
        });
        helper.assertTrue(read(helper, unknown, Requests.ToolsAction::read) == null, "an unknown Pack tools action read as one");
        helper.succeed();
    }

    private static <T extends Requests.Request> void check(GameTestHelper helper, T request, ResourceLocation channel, Consumer<FriendlyByteBuf> before,
                                                           Function<FriendlyByteBuf, ?> reader) {
        helper.assertTrue(request.channel().equals(channel), request + " goes on " + request.channel() + ", not " + channel);
        byte[] written = bytes(helper, request::write);
        same(helper, written, bytes(helper, before), request.toString());
        Object back = read(helper, written, reader);
        helper.assertTrue(request.equals(back), "sent " + request + " but read " + back);
    }

    private static byte[] bytes(GameTestHelper helper, Consumer<FriendlyByteBuf> writer) {
        return Blobs.toBytes(helper.getLevel().registryAccess(), writer);
    }

    /** Reads a whole request, which has to use up every byte of it. */
    private static <T> T read(GameTestHelper helper, byte[] message, Function<FriendlyByteBuf, T> reader) {
        FriendlyByteBuf buf = Blobs.fromBytes(helper.getLevel().registryAccess(), message);
        T value = reader.apply(buf);
        helper.assertTrue(!buf.isReadable(), buf.readableBytes() + " bytes of a request were left unread");
        return value;
    }

    private static void same(GameTestHelper helper, byte[] written, byte[] expected, String what) {
        helper.assertTrue(Arrays.equals(written, expected), what + " was written as " + HexFormat.of().formatHex(written) + ", not "
                + HexFormat.of().formatHex(expected) + ". If that's meant, JesNetwork.PROTOCOL has to go up");
    }
}
