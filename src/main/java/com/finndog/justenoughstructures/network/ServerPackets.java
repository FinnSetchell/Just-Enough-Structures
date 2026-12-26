package com.finndog.justenoughstructures.network;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.server.Captures;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.Locating;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.RequestLimits;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Handles each packet a client sends, the same on every loader. Each one is read on the thread the
 * loader delivers it on, with {@link Requests}, then handed to the server thread for anything that
 * touches the game. The loaders only connect their networking to these.
 *
 * <p>Each kind of request costs a player part of their {@link RequestLimits allowance}, big replies
 * more, and a request that arrives when they have none left is ignored.
 */
public final class ServerPackets {
    private static final Map<ResourceLocation, Handler> HANDLERS = new LinkedHashMap<>();
    /** What most requests cost, what one for the whole structure list or loot index costs, and what a search of the world costs. */
    private static final double SMALL = 1;
    private static final double BIG = 10;
    private static final double SEARCH = 5;

    static {
        on(JesNetwork.REQUEST_CATALOG, BIG, (server, player, buf) -> server.execute(() -> JesServer.onRequestCatalog(player)));

        on(JesNetwork.REQUEST_CAPTURE, (server, player, buf) -> {
            Requests.Capture request = Requests.Capture.read(buf);
            server.execute(() -> Captures.onRequestCapture(player, request.requestId(), request.structure(), request.seed(), request.preview(),
                    request.kept()));
        });

        on(JesNetwork.REQUEST_LOOT, (server, player, buf) -> {
            Requests.Loot request = Requests.Loot.read(buf);
            server.execute(() -> JesServer.onRequestLoot(player, request.requestId(), request.table(), request.seed(), request.size()));
        });

        on(JesNetwork.REQUEST_ODDS, (server, player, buf) -> {
            Requests.Odds request = Requests.Odds.read(buf);
            server.execute(() -> JesServer.onRequestOdds(player, request.requestId(), request.table()));
        });

        on(JesNetwork.REQUEST_INDEX, BIG, (server, player, buf) -> server.execute(() -> JesServer.onRequestIndex(player)));

        on(JesNetwork.REQUEST_TABLE, (server, player, buf) -> {
            Requests.Table request = Requests.Table.read(buf);
            server.execute(() -> PackToolsServer.onRequestTable(player, request.requestId(), request.table()));
        });

        on(JesNetwork.REQUEST_OVERRIDES, (server, player, buf) -> server.execute(() -> PackToolsServer.onRequestOverrides(player)));

        on(JesNetwork.TABLE_ACTION, (server, player, buf) -> {
            Requests.TableAction request = Requests.TableAction.read(buf);
            server.execute(() -> PackToolsServer.onTableAction(player, request.requestId(), request.table(), request.action()));
        });

        on(JesNetwork.CONTAINER_ACTION, (server, player, buf) -> {
            Requests.ContainerAction request = Requests.ContainerAction.read(buf);
            server.execute(() -> PackToolsServer.onContainerAction(player, request.requestId(), request.template(), request.pos(), request.table()));
        });

        on(JesNetwork.SPAWNER_ACTION, (server, player, buf) -> {
            Requests.SpawnerAction request = Requests.SpawnerAction.read(buf);
            server.execute(() -> PackToolsServer.onSpawnerAction(player, request.requestId(), request.template(), request.pos(), request.mob(),
                    request.block()));
        });

        on(JesNetwork.REQUEST_TOOLS, (server, player, buf) -> server.execute(() -> PackToolsServer.onRequestTools(player)));

        // An action this version doesn't know reads as null and gets no reply.
        on(JesNetwork.TOOLS_ACTION, (server, player, buf) -> {
            Requests.ToolsAction action = Requests.ToolsAction.read(buf);
            if (action instanceof Requests.SaveRules rules) {
                server.execute(() -> PackToolsServer.onSaveRules(player, rules.requestId(), rules.settings()));
            } else if (action instanceof Requests.SaveStructure structure) {
                server.execute(() -> PackToolsServer.onSaveStructure(player, structure.requestId(), structure.id(), structure.notes(), structure.secret()));
            } else if (action instanceof Requests.Reload reload) {
                server.execute(() -> PackToolsServer.onReload(player, reload.requestId()));
            } else if (action instanceof Requests.SaveName name) {
                server.execute(() -> PackToolsServer.onSaveName(player, name.requestId(), name.id(), name.language(), name.name()));
            } else if (action instanceof Requests.Piece piece) {
                server.execute(() -> PackToolsServer.onRequestPiece(player, piece.requestId(), piece.template(), piece.palette()));
            } else if (action instanceof Requests.Spots spots) {
                server.execute(() -> PackToolsServer.onRequestSpots(player, spots.requestId()));
            } else if (action instanceof Requests.Files files) {
                server.execute(() -> PackToolsServer.onRequestFiles(player, files.requestId(), files.structure(), files.links(), files.names()));
            } else if (action instanceof Requests.File file) {
                server.execute(() -> PackToolsServer.onRequestFile(player, file.requestId(), file.kind(), file.id()));
            } else if (action instanceof Requests.FileAction file) {
                server.execute(() -> PackToolsServer.onFileAction(player, file));
            }
        });

        on(JesNetwork.UPLOAD, (server, player, buf) -> PackToolsServer.onUploadPart(server, player, Blobs.Part.read(buf)));

        on(JesNetwork.REQUEST_COMPASS, SEARCH, (server, player, buf) -> {
            Requests.Compass request = Requests.Compass.read(buf);
            Locating.queueCompass(server, player, request.requestId(), request.structure());
        });

        on(JesNetwork.REQUEST_LOCATE, SEARCH, (server, player, buf) -> {
            Requests.Locate request = Requests.Locate.read(buf);
            Locating.queueLocate(server, player, request.requestId(), request.structure(), request.teleport());
        });
    }

    private ServerPackets() {
    }

    private static void on(ResourceLocation channel, Handler handler) {
        on(channel, SMALL, handler);
    }

    private static void on(ResourceLocation channel, double cost, Handler handler) {
        HANDLERS.put(channel, (server, player, buf) -> {
            if (RequestLimits.request(player.getUUID(), cost)) {
                handler.handle(server, player, buf);
            } else {
                JesLog.warnOnce("requests:" + player.getUUID(), "{} is asking the server for things far faster than the browser does, so some are being ignored",
                        player.getName().getString());
            }
        });
    }

    /** Every channel a client can send on, and its handler. */
    public static Map<ResourceLocation, Handler> handlers() {
        return Collections.unmodifiableMap(HANDLERS);
    }

    @FunctionalInterface
    public interface Handler {
        /** Called where the packet arrives, with it still readable, which may be off the server thread. */
        void handle(MinecraftServer server, ServerPlayer player, FriendlyByteBuf buf);
    }
}
