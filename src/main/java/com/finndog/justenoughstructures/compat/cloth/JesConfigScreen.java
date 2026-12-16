package com.finndog.justenoughstructures.compat.cloth;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientState;
import com.finndog.justenoughstructures.client.ClientState.ChestLoot;
import com.finndog.justenoughstructures.compat.foundin.ChestLootTabs;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The settings screen that Mod Menu and the Forge and NeoForge mod lists open, built with Cloth
 * Config. The browser settings are the ones it saves as it's used. The server settings are the
 * server.json5 of worlds played in this game, and apply at once to an open world.
 */
public final class JesConfigScreen {
    private JesConfigScreen() {
    }

    public static Screen create(Screen parent) {
        ClientState.load();
        ServerConfig.Settings server;
        String serverBroken = null;
        try {
            server = ServerConfig.read(ServerConfig.file());
        } catch (IOException e) {
            // Shown in place of the server settings, which aren't saved over a file with mistakes in it.
            server = ServerConfig.DEFAULTS;
            serverBroken = e.getMessage();
        }
        List<String> hidden = new ArrayList<>();
        server.hiddenMods().stream().sorted().forEach(mod -> hidden.add(mod + ":*"));
        server.hiddenStructures().stream().map(ResourceLocation::toString).sorted().forEach(hidden::add);
        // Filled in by the entries as they save, then written out together.
        ServerEdit edit = serverBroken != null ? null : new ServerEdit(new ArrayList<>(hidden), server.locatePermission(), server.teleportPermission(), server.showLootLocations(),
                server.packTools().permissionLevel(), server.containerChanges());

        ConfigBuilder builder = ConfigBuilder.create().setParentScreen(parent).setTitle(text("title"));
        ConfigEntryBuilder entries = builder.entryBuilder();

        ConfigCategory browser = builder.getOrCreateCategory(text("browser"));
        if (ClientState.broken() != null) {
            browser.addEntry(entries.startTextDescription(Component.translatable("config.justenoughstructures.browser.broken", ClientState.broken())
                    .withStyle(ChatFormatting.RED)).build());
        }
        browser.addEntry(entries.startBooleanToggle(text("spin"), ClientState.spin).setDefaultValue(true)
                .setSaveConsumer(value -> ClientState.spin = value).build());
        browser.addEntry(entries.startBooleanToggle(text("markers"), ClientState.markers).setDefaultValue(true)
                .setSaveConsumer(value -> ClientState.markers = value).build());
        browser.addEntry(entries.startBooleanToggle(text("ground"), ClientState.ground).setDefaultValue(true)
                .setSaveConsumer(value -> ClientState.ground = value).build());
        browser.addEntry(entries.startBooleanToggle(text("maximised"), ClientState.maximised).setDefaultValue(false)
                .setSaveConsumer(value -> ClientState.maximised = value).build());
        browser.addEntry(entries.startBooleanToggle(text("details"), ClientState.details).setDefaultValue(false)
                .setSaveConsumer(value -> ClientState.details = value).build());
        browser.addEntry(entries.startBooleanToggle(text("rarest_first"), ClientState.rarestFirst).setDefaultValue(false)
                .setSaveConsumer(value -> ClientState.rarestFirst = value).build());
        browser.addEntry(entries.startBooleanToggle(text("hide_pack_tools"), ClientState.hidePackTools).setDefaultValue(false)
                .setTooltip(text("hide_pack_tools.tooltip"))
                .setSaveConsumer(value -> ClientState.hidePackTools = value).build());
        browser.addEntry(entries.startBooleanToggle(text("viewer_button"), ClientState.viewerButton).setDefaultValue(true)
                .setTooltip(text("viewer_button.tooltip"))
                .setSaveConsumer(value -> ClientState.viewerButton = value).build());
        browser.addEntry(entries.startEnumSelector(Component.translatable("config.justenoughstructures.chest_loot"), ChestLoot.class, ClientState.chestLoot)
                .setDefaultValue(ChestLoot.BOTH)
                .setEnumNameProvider(value -> chestLootName((ChestLoot) value))
                .setTooltip(Component.translatable("config.justenoughstructures.chest_loot.tooltip"))
                .setSaveConsumer(ChestLootTabs::choose).build());
        browser.addEntry(entries.startBooleanToggle(text("command_only"), ClientState.commandOnly).setDefaultValue(false)
                .setTooltip(text("command_only.tooltip"))
                .setSaveConsumer(ChestLootTabs::setCommandOnly).build());

        ConfigCategory serverSettings = builder.getOrCreateCategory(text("server"));
        serverSettings.addEntry(entries.startTextDescription(text("server.about")).build());
        if (edit == null) {
            serverSettings.addEntry(entries.startTextDescription(Component.translatable("config.justenoughstructures.server.broken", serverBroken)
                    .withStyle(ChatFormatting.RED)).build());
        } else {
            addServerEntries(serverSettings, entries, server, hidden, edit);
        }

        builder.setSavingRunnable(() -> {
            ClientState.save();
            if (edit != null) {
                saveServer(edit);
            }
        });
        return builder.build();
    }

    private static void addServerEntries(ConfigCategory serverSettings, ConfigEntryBuilder entries, ServerConfig.Settings server, List<String> hidden,
                                         ServerEdit edit) {
        serverSettings.addEntry(entries.startStrList(text("hidden"), hidden).setDefaultValue(List.of())
                .setTooltip(text("hidden.tooltip"))
                .setCellErrorSupplier(JesConfigScreen::hiddenEntryError)
                .setSaveConsumer(value -> edit.hidden = value).build());
        serverSettings.addEntry(entries.startIntSlider(text("locate"), server.locatePermission(), 0, 4).setDefaultValue(2)
                .setTextGetter(JesConfigScreen::permission).setTooltip(text("locate.tooltip"))
                .setSaveConsumer(value -> edit.locate = value).build());
        serverSettings.addEntry(entries.startIntSlider(text("teleport"), server.teleportPermission(), 0, 4).setDefaultValue(2)
                .setTextGetter(JesConfigScreen::permission).setTooltip(text("teleport.tooltip"))
                .setSaveConsumer(value -> edit.teleport = value).build());
        serverSettings.addEntry(entries.startBooleanToggle(text("show_loot"), server.showLootLocations()).setDefaultValue(true)
                .setTooltip(text("show_loot.tooltip"))
                .setSaveConsumer(value -> edit.showLoot = value).build());
        serverSettings.addEntry(entries.startIntSlider(text("pack_tools_level"), server.packTools().permissionLevel(), -1, 4).setDefaultValue(-1)
                .setTextGetter(level -> level < 0 ? text("pack_tools_level.none") : permission(level)).setTooltip(text("pack_tools_level.tooltip"))
                .setSaveConsumer(value -> edit.packToolsLevel = value).build());
        serverSettings.addEntry(entries.startBooleanToggle(text("container_changes"), server.containerChanges()).setDefaultValue(true)
                .setTooltip(text("container_changes.tooltip"))
                .setSaveConsumer(value -> edit.containers = value).build());
    }

    /** What the server entries were set to, gathered as each one saves. */
    private static final class ServerEdit {
        List<String> hidden;
        int locate;
        int teleport;
        boolean showLoot;
        int packToolsLevel;
        boolean containers;

        ServerEdit(List<String> hidden, int locate, int teleport, boolean showLoot, int packToolsLevel, boolean containers) {
            this.hidden = hidden;
            this.locate = locate;
            this.teleport = teleport;
            this.showLoot = showLoot;
            this.packToolsLevel = packToolsLevel;
            this.containers = containers;
        }
    }

    /** Writes the server settings out, and applies them to a world open in this game. */
    private static void saveServer(ServerEdit edit) {
        // Built as the file would be, so they're checked exactly as the file is when it's read.
        JsonObject json = new JsonObject();
        JsonArray hidden = new JsonArray();
        edit.hidden.stream().map(String::trim).filter(entry -> !entry.isEmpty()).forEach(hidden::add);
        json.add("hidden", hidden);
        json.addProperty("locate_permission", edit.locate);
        json.addProperty("teleport_permission", edit.teleport);
        json.addProperty("show_loot_locations", edit.showLoot);
        // No players: saving keeps whatever names the file itself still lists.
        JsonObject packTools = new JsonObject();
        packTools.addProperty("permission_level", edit.packToolsLevel);
        json.add("pack_tools", packTools);
        json.addProperty("container_changes", edit.containers);
        try {
            // server.json5 may have been broken by hand since the screen opened: it's never saved over then.
            ServerConfig.read(ServerConfig.file());
            ServerConfig.Settings settings = ServerConfig.parse(json.toString(), "the settings screen");
            PackToolsServer.saveFromSettingsScreen(Minecraft.getInstance().getSingleplayerServer(), settings);
        } catch (IOException e) {
            JustEnoughStructures.LOGGER.error("Didn't save the server settings: {}", e.getMessage());
        }
    }

    private static Optional<Component> hiddenEntryError(String entry) {
        String value = entry.trim();
        String mod = value.endsWith(":*") ? value.substring(0, value.length() - 2) : null;
        boolean valid = mod != null
                ? !mod.isEmpty() && ResourceLocation.tryParse(mod + ":any") != null
                : !value.isEmpty() && ResourceLocation.tryParse(value) != null;
        return valid ? Optional.empty() : Optional.of(text("hidden.invalid"));
    }

    private static Component chestLootName(ChestLoot value) {
        return Component.translatable(switch (value) {
            case BOTH -> "config.justenoughstructures.chest_loot.both";
            case JUST_ENOUGH_STRUCTURES -> "config.justenoughstructures.chest_loot.just_enough_structures";
            case OTHER_MODS -> "config.justenoughstructures.chest_loot.other_mods";
        });
    }

    private static Component permission(int level) {
        return Component.translatable("config.justenoughstructures.permission." + level);
    }

    private static Component text(String key) {
        return Component.translatable("config.justenoughstructures." + key);
    }
}
