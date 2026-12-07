package com.finndog.justenoughstructures.fabric;

import com.finndog.justenoughstructures.JustEnoughStructures;
//? if explorers_compass {
import com.finndog.justenoughstructures.compat.explorerscompass.ExplorersCompassSearch;
//?}
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.JesCommands;
import com.finndog.justenoughstructures.server.JesServer;
import net.fabricmc.api.ModInitializer;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
//? if >=26.1 {
/*import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
*///?} else {
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
//?}
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;

public final class JustEnoughStructuresFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        JustEnoughStructures.setModNames(namespace -> FabricLoader.getInstance().getModContainer(namespace)
                .map(mod -> mod.getMetadata().getName())
                .orElse(namespace));
        JustEnoughStructures.setConfigDir(FabricLoader.getInstance().getConfigDir());
        JustEnoughStructures.setGameDir(FabricLoader.getInstance().getGameDir());
        JustEnoughStructures.setModVersions(() -> FabricLoader.getInstance().getAllMods().stream()
                .collect(Collectors.toMap(mod -> mod.getMetadata().getId(), mod -> mod.getMetadata().getVersion().getFriendlyString(), (a, b) -> a)));
        JustEnoughStructures.init();
        FabricNetworking.registerServer();
        //? if explorers_compass {
        if (FabricLoader.getInstance().isModLoaded("explorerscompass")) {
            ExplorersCompassSearch.install();
        }
        //?}
        FabricPermissions.install();
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> JesCommands.register(dispatcher));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> JesServer.joined(handler.getPlayer()));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> EditSessions.respawned(newPlayer));
        //? if >=26.1 {
        /*ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) ->
                EditSessions.changedLevel(player, origin.dimension()));
        *///?} else {
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) ->
                EditSessions.changedLevel(player, origin.dimension()));
        //?}
        // Fabric fires this on the connection's own thread when the connection closes before the server
        // thread sees it, so the leaving is handed to the server thread, which handles the player too. A
        // task the server never runs, as it's stopping, leaves editing players to be sent back on joining.
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (server.isSameThread()) {
                JesServer.left(player);
            } else {
                //? if >=26.1 {
                /*server.schedule(new TickTask(server.getTickCount(), () -> JesServer.left(player)));
                *///?} else {
                server.tell(new TickTask(server.getTickCount(), () -> JesServer.left(player)));
                //?}
            }
        });
    }
}
