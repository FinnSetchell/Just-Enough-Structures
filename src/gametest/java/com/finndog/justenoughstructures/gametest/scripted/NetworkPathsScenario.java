package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.server.EditContainers;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * The requests and messages no other scenario sends, each once, answered by the server: a spawner
 * change and its undo, keeping and removing a loot table's change, the compass, a reload from Pack
 * tools, a name for a language that isn't one, /jes open, an edit plot's bar and outlines and a loot chest used in it, a loot index build that fails, and leaving the
 * server. Changes are asked for spots and tables that have none, so the server turns them down and
 * nothing is changed. Meant to be the last in a suite, as it ends by forgetting the server.
 */
final class NetworkPathsScenario {
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    private static final ResourceLocation NO_TABLE = Ids.of(JustEnoughStructures.MOD_ID, "chests/no_such_table");
    private static final ResourceLocation NO_TEMPLATE = Ids.of(JustEnoughStructures.MOD_ID, "no_such_template");
    private static final int WAIT = 400;
    /** Ten minutes, for a loot index built from nothing. */
    private static final int BUILD = 20 * 60 * 10;

    private NetworkPathsScenario() {
    }

    static Director build(Minecraft mc) {
        List<CompletableFuture<?>> asked = new ArrayList<>();
        Director d = new Director(mc);
        d.then(run(() -> {
                    asked.add(PackToolsRequests.spawnerAction(NO_TEMPLATE, BlockPos.ZERO, "minecraft:zombie", Ids.parse("spawner")));
                    asked.add(PackToolsRequests.undoSpawner(NO_TEMPLATE, BlockPos.ZERO));
                    asked.add(PackToolsRequests.tableAction(NO_TABLE, JesNetwork.ACTION_KEEP));
                    asked.add(PackToolsRequests.tableAction(NO_TABLE, JesNetwork.ACTION_REMOVE));
                    asked.add(ClientRequests.pointCompass(Ids.parse("igloo")));
                    asked.add(PackToolsRequests.reloadServer());
                    // Turned down in the player's own game, before anything is sent.
                    asked.add(PackToolsRequests.saveName(Ids.parse("igloo"), "not a language", "Igloo"));
                }))
                .then(until(() -> asked.stream().allMatch(CompletableFuture::isDone), WAIT))
                .then(run(() -> {
                    for (CompletableFuture<?> f : asked) {
                        if (!f.isDone() || f.isCompletedExceptionally()) {
                            throw new IllegalStateException("A request wasn't answered: " + asked.indexOf(f));
                        }
                    }
                    JustEnoughStructures.LOGGER.info("NETWORK_PATHS the server answered all {} requests: {}", asked.size(),
                            asked.stream().map(f -> String.valueOf(f.join())).toList());
                }));

        // /jes open, run as the player, opens the browser on the igloo.
        d.then(run(() -> onServer(mc, (server, player) -> server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), "jes open minecraft:igloo"))))
                .then(until(() -> browser(mc) != null, WAIT))
                .then(run(() -> {
                    if (browser(mc) == null) {
                        throw new IllegalStateException("/jes open didn't open the browser");
                    }
                }))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(pause(10));

        // An edit plot: entering sends its bar, outlines and voids; a loot chest used in it sends the chest.
        boolean[] entered = {false};
        boolean[] used = {false};
        d.then(run(() -> onServer(mc, (server, player) -> {
                    EditSessions.Result result = EditSessions.enter(player, OUTPOST);
                    if (!result.done()) {
                        JustEnoughStructures.LOGGER.warn("NETWORK_PATHS editing {} was refused: {}", OUTPOST, result.message().getString());
                    }
                    entered[0] = result.done();
                })))
                .then(until(() -> entered[0] && EditSessions.placed(OUTPOST) != null, WAIT))
                .then(pause(40))
                .then(run(() -> onServer(mc, (server, player) -> {
                    BlockPos chest = lootChest(EditSessions.placed(OUTPOST));
                    used[0] = chest != null && EditContainers.used(player, chest);
                })))
                .then(until(() -> used[0], 100))
                .then(pause(20))
                .then(run(() -> {
                    if (!entered[0] || !used[0]) {
                        throw new IllegalStateException("The edit plot wasn't entered (" + entered[0] + ") or its loot chest wasn't used (" + used[0] + ")");
                    }
                    JustEnoughStructures.LOGGER.info("NETWORK_PATHS the edit plot's messages were sent, last screen {}", mc.screen);
                    mc.setScreen(null);
                }))
                .then(run(() -> onServer(mc, (server, player) -> EditSessions.leave(player))))
                .then(pause(40));

        // A loot index build that fails: the player is told, and the waiting texts say so. A second
        // /jes reload, with nothing in the way, builds it again.
        boolean[] sawProgress = {false};
        d.then(run(() -> onServer(mc, (server, player) -> {
                    LootIndexStore.watchProgress(done -> {
                        if (done >= 2) {
                            throw new IllegalStateException("A loot index build made to fail by network_paths");
                        }
                    });
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "jes reload");
                })))
                .then(pause(20))
                .then(run(ClientIndex::index))
                .then(until(() -> {
                    // Read while it builds, as the browser's list does.
                    sawProgress[0] |= !ClientIndex.indexWaitText().getString().isEmpty();
                    return ClientIndex.indexFailed();
                }, BUILD))
                .then(run(() -> {
                    if (!ClientIndex.indexFailed()) {
                        throw new IllegalStateException("The client wasn't told the loot index build failed");
                    }
                    JustEnoughStructures.LOGGER.info("NETWORK_PATHS the failed build reached the client: \"{}\" / \"{}\", read while building {}",
                            ClientIndex.indexWaitText().getString(), ClientIndex.viewerWaitText().getString(), sawProgress[0]);
                }))
                .then(run(() -> onServer(mc, (server, player) -> {
                    LootIndexStore.watchProgress(null);
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "jes reload");
                })))
                .then(pause(20))
                .then(run(ClientIndex::index))
                .then(until(() -> ClientIndex.indexReady() && !ClientIndex.indexFailed(), BUILD))
                .then(run(() -> {
                    if (ClientIndex.indexFailed() || !ClientIndex.indexReady()) {
                        throw new IllegalStateException("The loot index didn't come back after the failed build");
                    }
                    JustEnoughStructures.LOGGER.info("NETWORK_PATHS the loot index came back after the failed build");
                }));

        // Leaving the server, as the loaders' disconnect hooks report it.
        d.then(run(() -> {
            ClientRequests.disconnected();
            JustEnoughStructures.LOGGER.info("NETWORK_PATHS left the server");
        }));
        return d;
    }

    private interface ServerWork {
        void run(MinecraftServer server, ServerPlayer player);
    }

    private static void onServer(Minecraft mc, ServerWork work) {
        MinecraftServer server = mc.getSingleplayerServer();
        server.execute(() -> work.run(server, server.getPlayerList().getPlayers().get(0)));
    }

    /** Where a container with a loot table is in the placed structure, as the plot shows it. */
    private static BlockPos lootChest(PlacedStructure placed) {
        for (PlacedStructure.Piece piece : placed.pieces()) {
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                if (info.nbt() == null || !Nbt.hasString(info.nbt(), "LootTable")) {
                    continue;
                }
                BlockPos world = StructureTemplate.calculateRelativePosition(piece.settings(), info.pos()).offset(piece.offset());
                PlacedStructure.Change owner = placed.spotAt(world);
                if (owner != null && owner.piece() == piece) {
                    return world;
                }
            }
        }
        return null;
    }
}
