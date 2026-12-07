package com.finndog.justenoughstructures.fabric;

import com.finndog.justenoughstructures.client.JesClient;
import com.finndog.justenoughstructures.client.JesClientCommands;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;

public final class JustEnoughStructuresFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        FabricClientNetworking.registerClient();
        KeyBindingHelper.registerKeyBinding(JesClient.OPEN);
        ClientTickEvents.END_CLIENT_TICK.register(JesClient::tick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registries) -> dispatcher.register(JesClientCommands.jes((source, reply) -> {
            if (reply.done()) {
                source.sendFeedback(reply.message());
            } else {
                source.sendError(reply.message());
            }
        })));
        //? if explorers_compass {
        if (FabricLoader.getInstance().isModLoaded("explorerscompass")) {
            FabricExplorersCompass.register();
        }
        //?}
        //? if modmenu {
        if (FabricLoader.getInstance().isModLoaded("modmenu")) {
            FabricConfigScreens.register();
        }
        //?}
    }
}
