package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.network.Requests;
import com.finndog.justenoughstructures.network.ServerPackets;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.server.PackToolsAccess;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.StructureFileList;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * What the file editor asks the server, as it goes over the network: the list of a structure's files, one
 * of them, a save or a copy, and keeping or deleting an edit. Each is answered once, whether it's done or not.
 */
public final class StructureRequestTests {
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    private static final ResourceLocation FEATURES = Ids.parse("pillager_outpost/features");
    private static final ResourceLocation BIOMES = Ids.parse("has_structure/pillager_outpost");
    private static final String NO_PERMISSION = "override.no_permission";

    private StructureRequestTests() {
    }

    /** The editor's requests are written as they were, so another version's server or client still reads them, and read back the same. */
    public static void fileRequestsReadBack(GameTestHelper helper) {
        ResourceLocation id = Ids.parse("a:b");
        reads(helper, new Requests.Files(7, id, true, false), new byte[]{7, JesNetwork.TOOLS_FILES, 3, 'a', ':', 'b', 1, 0});
        reads(helper, new Requests.File(7, Kind.POOL, id), new byte[]{7, JesNetwork.TOOLS_FILE, (byte) Kind.POOL.ordinal(), 3, 'a', ':', 'b'});
        reads(helper, new Requests.FileAction(7, Kind.POOL, id, "xy", JesNetwork.ACTION_REMOVE),
                new byte[]{7, JesNetwork.TOOLS_FILE_ACTION, (byte) Kind.POOL.ordinal(), 3, 'a', ':', 'b', 2, 'x', 'y', JesNetwork.ACTION_REMOVE});

        PackToolsCodecs.FileDraft save = PackToolsCodecs.readFileDraft(buffer(helper, bytes(helper, buf -> PackToolsCodecs.writeFileDraft(buf, Kind.SET, "xy", id, "{}"))));
        helper.assertTrue(save.equals(new PackToolsCodecs.FileDraft(Kind.SET, "xy", new PackToolsCodecs.Draft(id, "{}"))), "a save read back as " + save);
        PackToolsCodecs.CopyDraft copy = PackToolsCodecs.readCopyDraft(buffer(helper, bytes(helper, buf -> PackToolsCodecs.writeCopyDraft(buf, Kind.SET, OUTPOST, id, "{}"))));
        helper.assertTrue(copy.equals(new PackToolsCodecs.CopyDraft(Kind.SET, OUTPOST, new PackToolsCodecs.Draft(id, "{}"))), "a copy read back as " + copy);
        helper.succeed();
    }

    private static void reads(GameTestHelper helper, Requests.ToolsAction request, byte[] expected) {
        byte[] written = bytes(helper, request::write);
        helper.assertTrue(Arrays.equals(written, expected), request + " was written as " + Arrays.toString(written));
        Requests.ToolsAction back = Requests.ToolsAction.read(buffer(helper, written));
        helper.assertTrue(request.equals(back), request + " read back as " + back);
    }

    /** Each request from a Pack tools user is carried out and answered, and one that can't be read or is out of date is answered with why. */
    public static void fileRequestsAreAnswered(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        ServerPlayer player = TestPlayers.mock(helper);
        as(true, () -> StructureFileTests.inFreshFolder(dir -> {
            StructureFileList.Files files = list(helper, player, 1).files();
            helper.assertTrue(files != null && files.rows().stream().anyMatch(row -> row.kind() == Kind.POOL && row.id().equals(FEATURES)), "the list holds " + files);
            LootOverrides.View view = file(helper, player, 2).file().view();
            helper.assertTrue(view != null && view.equals(StructureFiles.view(resources, Kind.POOL, FEATURES)), "the file came as " + view);

            String was = StructureFiles.fingerprint(view);
            String mine = "{\"fallback\": \"minecraft:empty\", \"elements\": []}";
            expect(helper, save(helper, player, 3, was, mine), "files.saved");
            helper.assertTrue(JsonParser.parseString(mine).equals(JsonParser.parseString(StructureFiles.view(resources, Kind.POOL, FEATURES).current())), "the save holds something else");
            expect(helper, save(helper, player, 4, was, mine), "files.changed_since");
            expect(helper, act(helper, player, 5, was, JesNetwork.ACTION_REMOVE), "files.changed_meanwhile");
            String now = StructureFiles.fingerprint(StructureFiles.view(resources, Kind.POOL, FEATURES));
            expect(helper, act(helper, player, 6, now, 9), "override.none");
            expect(helper, act(helper, player, 7, now, JesNetwork.ACTION_KEEP), "override.kept");
            expect(helper, act(helper, player, 8, StructureFiles.fingerprint(StructureFiles.view(resources, Kind.POOL, FEATURES)), JesNetwork.ACTION_REMOVE), "files.removed");
            helper.assertTrue(!StructureFiles.has(Kind.POOL, FEATURES), "the edit is still there");

            expect(helper, copy(helper, player, 9), "files.copied");
            helper.assertTrue(StructureFiles.has(Kind.BIOMES, StructureFileList.copyId(OUTPOST, BIOMES)), "there's no copy");
            for (int kind : new int[]{JesNetwork.KIND_SAVE_FILE, JesNetwork.KIND_COPY_FILE}) {
                expect(helper, upload(helper, player, kind, 20 + kind, buf -> buf.writeVarInt(99)), "files.invalid");
            }
            List<byte[]> unknown = MessageTests.sent(player, JesNetwork.EDIT_REPLY, () -> ask(player, bytes(helper, buf -> {
                buf.writeVarInt(10);
                buf.writeVarInt(99);
            })));
            helper.assertTrue(unknown.isEmpty(), "a request from a newer version was answered");
        }));
        helper.succeed();
    }

    /** Someone who can't use Pack tools gets a refusal for each of them, no file's contents, and nothing changed. */
    public static void fileRequestsAreRefused(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        ServerPlayer player = TestPlayers.mock(helper);
        as(false, () -> StructureFileTests.inFreshFolder(dir -> {
            PackToolsCodecs.FilesReply files = list(helper, player, 1);
            helper.assertTrue(files.files() == null, "the list was sent");
            expect(helper, files.problem(), NO_PERMISSION);
            PackToolsCodecs.FileReply file = file(helper, player, 2);
            helper.assertTrue(file.file().view() == null, "the file was sent");
            expect(helper, file.file().problem(), NO_PERMISSION);

            LootOverrides.View view = StructureFiles.view(resources, Kind.POOL, FEATURES);
            expect(helper, save(helper, player, 3, StructureFiles.fingerprint(view), view.original()), NO_PERMISSION);
            expect(helper, copy(helper, player, 4), NO_PERMISSION);
            helper.assertTrue(StructureFiles.save(resources, Kind.POOL, FEATURES, view.original()).done(), "the edit to delete didn't save");
            String now = StructureFiles.fingerprint(StructureFiles.view(resources, Kind.POOL, FEATURES));
            for (int action : new int[]{JesNetwork.ACTION_KEEP, JesNetwork.ACTION_REMOVE}) {
                expect(helper, act(helper, player, 5 + action, now, action), NO_PERMISSION);
            }
            helper.assertTrue(StructureFiles.has(Kind.POOL, FEATURES) && !StructureFiles.has(Kind.BIOMES, StructureFileList.copyId(OUTPOST, BIOMES)),
                    "someone who can't use Pack tools changed a file");
        }));
        helper.succeed();
    }

    /** With everyone able to use Pack tools, or nobody. */
    private static void as(boolean allowed, Runnable what) {
        PackToolsAccess.PermissionCheck permissions = PackToolsAccess.permissions();
        try {
            PackToolsAccess.setPermissions((asked, node) -> allowed);
            PackToolsAccess.forget();
            what.run();
        } finally {
            PackToolsAccess.setPermissions(permissions);
            PackToolsAccess.forget();
        }
    }

    private static PackToolsCodecs.FilesReply list(GameTestHelper helper, ServerPlayer player, int requestId) {
        return PackToolsCodecs.readFiles(transfer(helper, player, JesNetwork.KIND_FILES, requestId, new Requests.Files(requestId, OUTPOST, false, false)));
    }

    private static PackToolsCodecs.FileReply file(GameTestHelper helper, ServerPlayer player, int requestId) {
        return PackToolsCodecs.readFile(transfer(helper, player, JesNetwork.KIND_FILE, requestId, new Requests.File(requestId, Kind.POOL, FEATURES)));
    }

    private static Component act(GameTestHelper helper, ServerPlayer player, int requestId, String was, int action) {
        byte[] asked = bytes(helper, new Requests.FileAction(requestId, Kind.POOL, FEATURES, was, action)::write);
        return reply(helper, player, requestId, () -> ask(player, asked));
    }

    private static Component save(GameTestHelper helper, ServerPlayer player, int requestId, String was, String json) {
        return upload(helper, player, JesNetwork.KIND_SAVE_FILE, requestId, buf -> PackToolsCodecs.writeFileDraft(buf, Kind.POOL, was, FEATURES, json));
    }

    private static Component copy(GameTestHelper helper, ServerPlayer player, int requestId) {
        return upload(helper, player, JesNetwork.KIND_COPY_FILE, requestId, buf -> PackToolsCodecs.writeCopyDraft(buf, Kind.BIOMES, OUTPOST, BIOMES, "{\"values\": [\"minecraft:desert\"]}"));
    }

    private static Component upload(GameTestHelper helper, ServerPlayer player, int kind, int requestId, Consumer<FriendlyByteBuf> what) {
        MinecraftServer server = helper.getLevel().getServer();
        byte[] data = Blobs.deflate(bytes(helper, what));
        return reply(helper, player, requestId, () -> PackToolsServer.onUploadPart(server, player, new Blobs.Part(requestId, kind, requestId, 0, 1, data)));
    }

    private static void ask(ServerPlayer player, byte[] message) {
        MinecraftServer server = player.level().getServer();
        ServerPackets.handlers().get(JesNetwork.TOOLS_ACTION).handle(server, player, Blobs.fromBytes(server.registryAccess(), message));
    }

    private static Component reply(GameTestHelper helper, ServerPlayer player, int requestId, Runnable asking) {
        byte[] sent = MessageTests.only(helper, MessageTests.sent(player, JesNetwork.EDIT_REPLY, asking), "edit reply");
        Messages.EditReply reply = Messages.readEditReply(buffer(helper, sent));
        helper.assertTrue(reply.requestId() == requestId, "request " + requestId + " was answered as " + reply.requestId());
        return reply.message();
    }

    /** What's sent for a request in as many parts as it takes, put together. */
    private static FriendlyByteBuf transfer(GameTestHelper helper, ServerPlayer player, int kind, int requestId, Requests.ToolsAction request) {
        byte[] asked = bytes(helper, request::write);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (byte[] message : MessageTests.sent(player, JesNetwork.TRANSFER, () -> ask(player, asked))) {
            Blobs.Part part = Blobs.Part.read(buffer(helper, message));
            helper.assertTrue(part.kind() == kind && part.requestId() == requestId, request + " was answered with kind " + part.kind() + " for " + part.requestId());
            all.writeBytes(part.data());
        }
        helper.assertTrue(all.size() > 0, request + " wasn't answered");
        return buffer(helper, Blobs.inflate(all.toByteArray()));
    }

    private static byte[] bytes(GameTestHelper helper, Consumer<FriendlyByteBuf> what) {
        return Blobs.toBytes(helper.getLevel().registryAccess(), what::accept);
    }

    private static FriendlyByteBuf buffer(GameTestHelper helper, byte[] data) {
        return Blobs.fromBytes(helper.getLevel().registryAccess(), data);
    }

    private static void expect(GameTestHelper helper, Component message, String key) {
        String said = message != null && message.getContents() instanceof TranslatableContents words ? words.getKey() : String.valueOf(message);
        helper.assertTrue(said.endsWith("." + key), "expected " + key + " but was told " + said);
    }
}
