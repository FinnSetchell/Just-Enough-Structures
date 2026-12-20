package com.finndog.justenoughstructures.neoforge;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.ClientPackets;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.ConfigScreens;
import com.finndog.justenoughstructures.client.JesClient;
import com.finndog.justenoughstructures.client.render.EditBar;
import com.finndog.justenoughstructures.client.screen.ViewerButton;
//? if cloth_config {
import com.finndog.justenoughstructures.compat.cloth.JesConfigScreen;
//?}
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.JesPayload;
import com.finndog.justenoughstructures.network.ServerPackets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforgespi.language.IModFileInfo;
//? if <1.21.11 {
import com.finndog.justenoughstructures.client.render.EditOutlines;
import com.mojang.blaze3d.vertex.PoseStack;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
//?}
//? if >=1.21.11 {
/*import net.neoforged.neoforge.client.network.ClientPacketDistributor;
*///?} else {
import net.neoforged.neoforge.network.PacketDistributor;
//?}

/** The client's side of the NeoForge setup. Only ever loaded on a client. */
final class NeoForgeClient {
    private NeoForgeClient() {
    }

    static void init(IEventBus modBus, ModContainer container) {
        NeoForgeNetworking.clientHandler = (channel, buf) -> {
            ClientPackets.Handler handler = ClientPackets.handlers().get(channel);
            if (handler != null) {
                handler.handle(Minecraft.getInstance(), buf);
            }
        };
        ClientRequests.setSender(new ClientRequests.ClientSender() {
            @Override
            public boolean canSend(ResourceLocation channel) {
                ClientPacketListener listener = Minecraft.getInstance().getConnection();
                return listener != null && listener.hasChannel(JesPayload.type(channel));
            }

            // NeoForge only lists channels both sides have, so this includes PRESENT, which every JES
            // version shares (see JesNetwork#PRESENT).
            @Override
            public Collection<ResourceLocation> sendable() {
                ClientPacketListener listener = Minecraft.getInstance().getConnection();
                List<ResourceLocation> out = new ArrayList<>();
                if (listener != null) {
                    if (listener.hasChannel(JesPayload.type(JesNetwork.PRESENT))) {
                        out.add(JesNetwork.PRESENT);
                    }
                    for (ResourceLocation channel : ServerPackets.handlers().keySet()) {
                        if (listener.hasChannel(JesPayload.type(channel))) {
                            out.add(channel);
                        }
                    }
                }
                return out;
            }

            @Override
            public void send(ResourceLocation channel, FriendlyByteBuf buf) {
                //? if >=1.21.11 {
                /*ClientPacketDistributor.sendToServer(new JesPayload(JesPayload.type(channel), Blobs.bytes(buf)));
                *///?} else {
                PacketDistributor.sendToServer(new JesPayload(JesPayload.type(channel), Blobs.bytes(buf)));
                //?}
            }
        });

        //? if >=1.21.11 {
        /*modBus.addListener((RegisterKeyMappingsEvent event) -> {
            event.registerCategory(JesClient.CATEGORY);
            event.register(JesClient.OPEN);
        });
        *///?} else {
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(JesClient.OPEN));
        //?}
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> JesClient.tick(Minecraft.getInstance()));
        // From 26.1 the outlines are gizmos, added each tick by JesClient.
        //? if <1.21.11 {
        // From 1.21 the game turns the view by the camera itself, so the outlines start from a plain pose.
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                EditOutlines.draw(Minecraft.getInstance(), new PoseStack(), event.getCamera().getPosition());
            }
        });
        //?}
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ClientRequests.disconnected());
        // The loot index is asked for as the server is joined, before the recipes and tags that start EMI's load are handled.
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> ClientIndex.askIfWanted());
        NeoForge.EVENT_BUS.addListener((ScreenEvent.Init.Post event) -> ViewerButton.afterInit(event.getScreen(), event::addListener));
        NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseButtonPressed.Pre event) -> {
            if (ViewerButton.takeClick(event.getScreen(), event.getMouseX(), event.getMouseY(), event.getButton())) {
                event.setCanceled(true);
            }
        });
        // The bar along the top while editing a structure, over the rest of the HUD.
        // NeoForge 26.4.0.6-beta renamed RegisterGuiLayersEvent to RegisterHudLayersEvent.
        //? if >=26.4 {
        /*modBus.addListener((net.neoforged.neoforge.client.event.RegisterHudLayersEvent event) -> event.registerAboveAll(
                com.finndog.justenoughstructures.JustEnoughStructures.id("edit_bar"), g -> EditBar.draw(Minecraft.getInstance(), g)));
        *///?} else {
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) -> event.registerAboveAll(
                com.finndog.justenoughstructures.JustEnoughStructures.id("edit_bar"), (g, delta) -> EditBar.draw(Minecraft.getInstance(), g)));
        //?}

        //? if explorers_compass {
        if (ModList.get().isLoaded("explorerscompass")) {
            NeoForgeExplorersCompass.register();
        }
        //?}
        // Other mods' settings screens, the ones the Mods list's Config button opens.
        ConfigScreens.set(new ConfigScreens() {
            @Override
            public boolean has(String modId) {
                return ModList.get().getModContainerById(modId).flatMap(mod -> IConfigScreenFactory.getForMod(mod.getModInfo())).isPresent();
            }

            @Override
            public Screen open(String modId, Screen parent) {
                ModContainer mod = ModList.get().getModContainerById(modId).orElse(null);
                return mod == null ? null
                        : IConfigScreenFactory.getForMod(mod.getModInfo()).map(factory -> factory.createScreen(mod, parent)).orElse(null);
            }

            @Override
            public String modWithFile(String path) {
                for (IModFileInfo file : ModList.get().getModFiles()) {
                    try {
                        if (!file.getMods().isEmpty() && holds(file, path)) {
                            return file.getMods().get(0).getModId();
                        }
                    } catch (Throwable t) {
                        JesLog.debug("Couldn't look for {} in one of the mod files", path, t);
                    }
                }
                return null;
            }
        });
        //? if cloth_config {
        // NeoForge's Mods list gets a Config button for the settings screen, which Cloth Config draws.
        if (ModList.get().isLoaded("cloth_config")) {
            container.registerExtensionPoint(IConfigScreenFactory.class, (IConfigScreenFactory) (mod, parent) -> JesConfigScreen.create(parent));
        }
        //?}
    }

    /** Whether a mod file holds a file. From 26.1 a mod file's contents are read through FML's own JarContents. */
    private static boolean holds(IModFileInfo file, String path) {
        //? if >=1.21.11 {
        /*return file.getFile().getContents().containsFile(path);
        *///?} else {
        return java.nio.file.Files.exists(file.getFile().findResource(path));
        //?}
    }
}
