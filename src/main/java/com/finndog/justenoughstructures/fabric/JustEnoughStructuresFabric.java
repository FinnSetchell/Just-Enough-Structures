package com.finndog.justenoughstructures.fabric;

import com.finndog.justenoughstructures.JustEnoughStructures;
//? if explorers_compass {
import com.finndog.justenoughstructures.compat.explorerscompass.ExplorersCompassSearch;
//?}
import com.finndog.justenoughstructures.server.EditMobs;
import com.finndog.justenoughstructures.server.EditContainers;
import com.finndog.justenoughstructures.server.EditSessions;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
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
        // Fabric's load event can't turn an entity away, so a mob that may not be in the edit dimension
        // is removed on the next tick, standing still meanwhile and left out of the plot's mobs.
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!EditMobs.joining(entity, level)) {
                if (entity instanceof net.minecraft.world.entity.Mob mob) {
                    EditMobs.turnAway(mob);
                }
                //? if >=26.1 {
                /*level.getServer().schedule(new net.minecraft.server.TickTask(level.getServer().getTickCount(), entity::discard));
                *///?} else {
                level.getServer().tell(new net.minecraft.server.TickTask(level.getServer().getTickCount(), entity::discard));
                //?}
            }
        });
        // A loot container in an edit plot shows its loot in JES instead of being opened and rolled.
        net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                player instanceof ServerPlayer serverPlayer && EditContainers.used(serverPlayer, hit.getBlockPos())
                        ? net.minecraft.world.InteractionResult.SUCCESS : net.minecraft.world.InteractionResult.PASS);
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> EditSessions.respawned(newPlayer));
        //? if >=26.1 {
        /*ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) ->
                EditSessions.changedLevel(player, origin.dimension()));
        *///?} else {
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) ->
                EditSessions.changedLevel(player, origin.dimension()));
        //?}
        // As the game removes a leaving player, before it saves them, like Forge's and NeoForge's logout
        // event. Not the connection's disconnect event, which can come after the save, on another thread.
        // Fabric API 1.20.1 has no such event, so there a mixin calls the hook (mixin.fabric.PlayerListMixin).
        //? if >=1.21 {
        /*ServerPlayerEvents.LEAVE.register(JesServer::left);
        *///?}
    }
}
