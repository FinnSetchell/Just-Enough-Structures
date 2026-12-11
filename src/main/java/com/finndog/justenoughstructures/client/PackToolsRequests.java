package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Pack tools' requests: its state, saving rules, notes and names, loot table edits and changed containers and spawners. */
public final class PackToolsRequests {
    private PackToolsRequests() {
    }

    /** The server's reply to an edit: a message, and for a draft, the odds it would give. */
    public record EditReply(Component message, LootOdds odds) {
    }

    /** Asks for everything Pack tools shows: the server's rules, edited tables, changed containers and more. */
    public static CompletableFuture<PackToolsState> tools() {
        return ClientRequests.tools();
    }

    /** The last Pack tools state received, or null if none has arrived. */
    public static PackToolsState lastTools() {
        return ClientRequests.lastTools();
    }

    /** Saves the server's rules to server.json5. They apply at once, except using changed containers and spawners, which waits for /reload. */
    public static CompletableFuture<EditReply> saveRules(ServerConfig.Settings settings) {
        return ClientRequests.saveRules(settings);
    }

    /** Saves what players are told about a structure: its notes, and whether it's secret. Applies at once. */
    public static CompletableFuture<EditReply> saveStructure(ResourceLocation id, String notes, boolean secret) {
        return ClientRequests.saveStructure(id, notes, secret);
    }

    /** Sets a structure's name in one language, or removes it when blank. Applies at once. */
    public static CompletableFuture<EditReply> saveName(ResourceLocation id, String language, String name) {
        return ClientRequests.saveName(id, language, name);
    }

    /** Runs /reload on the server, which Pack tools users can do even without the command. */
    public static CompletableFuture<EditReply> reloadServer() {
        return ClientRequests.reloadServer();
    }

    /** Asks which loot tables have an override, for players who can edit them. The answer marks them in the browser. */
    public static void requestOverrides() {
        ClientRequests.requestOverrides();
    }

    public static void onOverrides(Map<ResourceLocation, LootOverrides.Status> statuses) {
        ClientRequests.onOverrides(statuses);
    }

    /** The status of a loot table's override, or null if it isn't edited or this player can't edit loot. */
    public static LootOverrides.Status overrideStatus(String table) {
        return ClientRequests.overrideStatus(table);
    }

    /** Whether the server lets this player use Pack tools: edit loot tables and chests, hide structures and change its settings. */
    public static boolean canUsePackTools() {
        return ClientRequests.canUsePackTools();
    }

    /**
     * Whether the browser shows Pack tools: its button, the popup's icons and the marks on edited
     * tables. Not for players who can't use it, nor for those who've hidden it in the settings.
     */
    public static boolean showsPackTools() {
        return ClientRequests.showsPackTools();
    }

    /** A loot table for the editor: as it is now, as the mods have it, and whether it's overridden. */
    public static CompletableFuture<PackToolsCodecs.TableReply> table(ResourceLocation id) {
        return ClientRequests.table(id);
    }

    /** Gets the odds of an edit that isn't saved yet. */
    public static CompletableFuture<EditReply> draftOdds(ResourceLocation id, String json) {
        return ClientRequests.draftOdds(id, json);
    }

    /** Saves an edit as an override. It applies after /reload. */
    public static CompletableFuture<EditReply> saveTable(ResourceLocation id, String json) {
        return ClientRequests.saveTable(id, json);
    }

    /** Keeps an override whose original changed, or turns one off. */
    public static CompletableFuture<EditReply> tableAction(ResourceLocation id, int action) {
        return ClientRequests.tableAction(id, action);
    }

    /** Points a container in a template at another loot table, or back at its original one when {@code table} is null. */
    public static CompletableFuture<EditReply> containerAction(ResourceLocation template, BlockPos pos, ResourceLocation table) {
        return ClientRequests.containerAction(template, pos, table);
    }

    /** Undoes the change to a spawner in a template. */
    public static CompletableFuture<EditReply> undoSpawner(ResourceLocation template, BlockPos pos) {
        return ClientRequests.undoSpawner(template, pos);
    }

    /**
     * Sets the mob of a spawner in a template ("" for none) and its {@code block}, a spawner or a
     * trial spawner. A null mob undoes the change.
     */
    public static CompletableFuture<EditReply> spawnerAction(ResourceLocation template, BlockPos pos, String mob, ResourceLocation block) {
        return ClientRequests.spawnerAction(template, pos, mob, block);
    }

    /** Fills a container of {@code size} slots from an edit that isn't saved yet, as {@link #loot} does from a saved table. */
    public static CompletableFuture<List<ItemStack>> draftRoll(ResourceLocation id, String json, long seed, int size) {
        return ClientRequests.draftRoll(id, json, seed, size);
    }

    public static void onEditReply(int requestId, Component message, LootOdds odds) {
        ClientRequests.onEditReply(requestId, message, odds);
    }
}
