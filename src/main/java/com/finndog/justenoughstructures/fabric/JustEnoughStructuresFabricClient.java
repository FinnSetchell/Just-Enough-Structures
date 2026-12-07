package com.finndog.justenoughstructures.fabric;

import com.finndog.justenoughstructures.client.JesClient;
import com.finndog.justenoughstructures.client.JesClientCommands;
import com.finndog.justenoughstructures.client.screen.ViewerButton;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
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
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> ViewerButton.afterInit(screen, widget -> Screens.getButtons(screen).add(widget)));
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
