package com.finndog.justenoughstructures.fabric;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.ServerPackets;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.SpareTime;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.server.packs.PackType;
import net.minecraft.resources.ResourceLocation;
//? if >=1.21 {
/*import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesPayload;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
*///?}

final class FabricNetworking {
    private FabricNetworking() {
    }

    static void registerServer() {
        //? if >=1.21 {
        /*// Every channel's payload type, both ways, which both sides register before anything is sent.
        for (ResourceLocation channel : ServerPackets.handlers().keySet()) {
            PayloadTypeRegistry.playC2S().register(JesPayload.type(channel), JesPayload.codec(JesPayload.type(channel)));
        }
        for (ResourceLocation channel : JesNetwork.CLIENTBOUND) {
            PayloadTypeRegistry.playS2C().register(JesPayload.type(channel), JesPayload.codec(JesPayload.type(channel)));
        }
        JesNetwork.setServerSender((player, channel, buf) -> ServerPlayNetworking.send(player, new JesPayload(JesPayload.type(channel), Blobs.bytes(buf))));
        JesNetwork.setServerCanSend((player, channel) -> ServerPlayNetworking.canSend(player, JesPayload.type(channel)));

        ServerPackets.handlers().forEach((channel, handler) -> ServerPlayNetworking.registerGlobalReceiver(JesPayload.type(channel),
                (payload, context) -> handler.handle(context.server(), context.player(),
                        Blobs.fromBytes(context.server().registryAccess(), payload.data()))));
        *///?} else {
        JesNetwork.setServerSender(ServerPlayNetworking::send);
        JesNetwork.setServerCanSend(ServerPlayNetworking::canSend);

        ServerPackets.handlers().forEach((channel, handler) -> ServerPlayNetworking.registerGlobalReceiver(channel,
                (server, player, listener, buf, responder) -> handler.handle(server, player, buf)));
        //?}

        ResourceManagerHelper.get(PackType.SERVER_DATA).registerReloadListener(new StructureInfoLoader());
        ServerLifecycleEvents.SERVER_STARTING.register(JesServer::starting);
        ServerLifecycleEvents.SERVER_STARTED.register(JesServer::started);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> JesServer.stop());
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> JesServer.reloaded(server));
        ServerTickEvents.START_SERVER_TICK.register(SpareTime::tickStarted);
        ServerTickEvents.END_SERVER_TICK.register(JesServer::tickEnded);
    }

    private static final class StructureInfoLoader extends StructureInfo.Loader implements IdentifiableResourceReloadListener {
        @Override
        public ResourceLocation getFabricId() {
            return JustEnoughStructures.id("structure_info");
        }
    }
}
