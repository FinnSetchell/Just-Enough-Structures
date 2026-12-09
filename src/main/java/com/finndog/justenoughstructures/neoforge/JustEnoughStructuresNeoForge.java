package com.finndog.justenoughstructures.neoforge;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.catalog.StructureInfo;
//? if explorers_compass {
import com.finndog.justenoughstructures.compat.explorerscompass.ExplorersCompassSearch;
//?}
import com.finndog.justenoughstructures.server.EditMobs;
import com.finndog.justenoughstructures.server.EditContainers;
import com.finndog.justenoughstructures.server.EditSessions;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import com.finndog.justenoughstructures.server.JesCommands;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.SpareTime;
import java.util.stream.Collectors;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
//? if >=26.1 {
/*import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
*///?} else {
import net.neoforged.neoforge.event.AddReloadListenerEvent;
//?}
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforgespi.language.IModInfo;

@Mod(JustEnoughStructures.MOD_ID)
public final class JustEnoughStructuresNeoForge {
    public JustEnoughStructuresNeoForge(IEventBus modBus, ModContainer container) {
        JustEnoughStructures.setModNames(namespace -> ModList.get().getModContainerById(namespace)
                .map(mod -> mod.getModInfo().getDisplayName())
                .orElse(namespace));
        JustEnoughStructures.setConfigDir(FMLPaths.CONFIGDIR.get());
        JustEnoughStructures.setGameDir(FMLPaths.GAMEDIR.get());
        JustEnoughStructures.setModVersions(() -> ModList.get().getMods().stream()
                .collect(Collectors.toMap(IModInfo::getModId, mod -> mod.getVersion().toString(), (a, b) -> a)));
        JustEnoughStructures.init();
        NeoForgeNetworking.register(modBus);
        //? if explorers_compass {
        if (ModList.get().isLoaded("explorerscompass")) {
            ExplorersCompassSearch.install();
        }
        //?}
        NeoForgePermissions.install();

        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> JesCommands.register(event.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                JesServer.joined(player);
            }
        });
        NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent event) -> {
            if (!EditMobs.joining(event.getEntity(), event.getLevel())) {
                event.setCanceled(true);
            }
        });
        // A loot container in an edit plot shows its loot in JES instead of being opened and rolled.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) -> {
            if (event.getEntity() instanceof ServerPlayer player && EditContainers.used(player, event.getPos())) {
                event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
                event.setCanceled(true);
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                EditSessions.respawned(player);
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                EditSessions.changedLevel(player, event.getFrom());
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                JesServer.left(player);
            }
        });
        //? if >=26.1 {
        /*NeoForge.EVENT_BUS.addListener((AddServerReloadListenersEvent event) ->
                event.addListener(JustEnoughStructures.id("structure_info"), new StructureInfo.Loader()));
        *///?} else {
        NeoForge.EVENT_BUS.addListener((AddReloadListenerEvent event) -> event.addListener(new StructureInfo.Loader()));
        //?}
        NeoForge.EVENT_BUS.addListener((ServerStartingEvent event) -> JesServer.starting(event.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> JesServer.started(event.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> JesServer.stop());
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Pre event) -> SpareTime.tickStarted(event.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> JesServer.tickEnded(event.getServer()));
        // Sent to all players at once only after /reload, partway through applying the new data, so
        // JES reloads on the next tick, once all of it is in place.
        NeoForge.EVENT_BUS.addListener((OnDatapackSyncEvent event) -> {
            if (event.getPlayer() == null) {
                MinecraftServer server = event.getPlayerList().getServer();
                //? if >=26.1 {
                /*server.schedule(new TickTask(server.getTickCount(), () -> JesServer.reloaded(server)));
                *///?} else {
                server.tell(new TickTask(server.getTickCount(), () -> JesServer.reloaded(server)));
                //?}
            }
        });

        //? if >=26.1 {
        /*if (FMLEnvironment.getDist() == Dist.CLIENT) {
        *///?} else {
        if (FMLEnvironment.dist == Dist.CLIENT) {
        //?}
            NeoForgeClient.init(modBus, container);
        }
    }
}
