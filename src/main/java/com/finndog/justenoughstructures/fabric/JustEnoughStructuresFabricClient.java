package com.finndog.justenoughstructures.fabric;

import com.finndog.justenoughstructures.client.JesClient;
import com.finndog.justenoughstructures.client.screen.ViewerButton;
//? if <1.21.11 {
import com.finndog.justenoughstructures.client.render.EditOutlines;
import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
//?}
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;

public final class JustEnoughStructuresFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        FabricClientNetworking.registerClient();
        KeyBindingHelper.registerKeyBinding(JesClient.OPEN);
        ClientTickEvents.END_CLIENT_TICK.register(JesClient::tick);
        // From 26.1 the outlines are gizmos, added each tick by JesClient.
        //? if >=1.21 && <1.21.11 {
        /*// From 1.21 the game turns the view by the camera itself, so the outlines start from a plain pose.
        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(context -> EditOutlines.draw(Minecraft.getInstance(), new PoseStack(), context.camera().getPosition()));
        *///?}
        //? if <1.21 {
        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(context -> EditOutlines.draw(Minecraft.getInstance(), context.matrixStack(), context.camera().getPosition()));
        //?}
        // The bar along the top while editing a structure, drawn over the rest of the HUD.
        //? if >=26.4 {
        /*net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(com.finndog.justenoughstructures.JustEnoughStructures.id("edit_bar"),
                g -> com.finndog.justenoughstructures.client.render.EditBar.draw(net.minecraft.client.Minecraft.getInstance(), g));
        *///?} else if >=1.21.11 {
        /*net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(com.finndog.justenoughstructures.JustEnoughStructures.id("edit_bar"),
                (g, delta) -> com.finndog.justenoughstructures.client.render.EditBar.draw(net.minecraft.client.Minecraft.getInstance(), g));
        *///?} else {
        net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register(
                (g, delta) -> com.finndog.justenoughstructures.client.render.EditBar.draw(net.minecraft.client.Minecraft.getInstance(), g));
        //?}
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            ViewerButton.afterInit(screen, widget -> Screens.getButtons(screen).add(widget));
            //? if >=1.21.11 {
            /*ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> !ViewerButton.takeClick(s, click.x(), click.y(), click.button()));
            *///?} else {
            ScreenMouseEvents.allowMouseClick(screen).register((s, mouseX, mouseY, button) -> !ViewerButton.takeClick(s, mouseX, mouseY, button));
            //?}
        });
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
