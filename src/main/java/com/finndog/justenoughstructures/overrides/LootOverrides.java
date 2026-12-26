package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.Folders;
import com.finndog.justenoughstructures.loot.LootRolls;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.google.common.hash.Hasher;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.UnaryOperator;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Loot tables edited in the browser. Each edit is saved as an override in a separate datapack in
 * the config folder, so it travels with a modpack, and applies from the next /reload.
 *
 * <p>An edit the game can't load is refused when saving, and one broken later by hand is left out of
 * the pack, so the mod's table stays in use. Each override remembers the table it was made from, so
 * if the mod changes or drops that table, the override is flagged instead of being silently kept or
 * thrown away.
 */
public final class LootOverrides {
    private static final DatapackOverrides TABLES = new DatapackOverrides(new DatapackOverrides.Kind(Folders.LOOT_TABLES, "loot",
            LootTableCheck::check, id -> PackToolsServer.waiting(PackToolsState.tableKey(id)), null, UnaryOperator.identity(), null, false));

    private LootOverrides() {
    }

    /** An override's state compared with the table it replaces. */
    public enum Status {
        /** Not overridden. */
        NONE,
        /** Overridden, and the mod's table is still the one it was made from. */
        ACTIVE,
        /** The mod's table has changed since the override was made. */
        ORIGINAL_CHANGED,
        /** The mod no longer has the table the override was made from, so only the override defines it. */
        ORIGINAL_MISSING,
        /** The override can't be loaded, so it's left out and the mod's table is used. */
        BROKEN
    }

    /**
     * A table as the editor sees it. {@code current} is the override if there is one, otherwise
     * the table as the mod or datapacks have it. {@code original} is the table without the override,
     * or null if there's none. {@code base} is the original the override was made from, for merging
     * in what the mod has changed since, or null.
     */
    public record View(ResourceLocation id, String current, String original, String base, Status status) {
    }

    /** Hashes Pack tools' template patch files. See {@link TemplatePatches#hashFiles}. */
    public static void hashPatches(Hasher hasher) throws IOException {
        TemplatePatches.hashFiles(hasher);
    }

    /** The JES pack's folder. See {@link JesPack#folder}. */
    public static Path folder() {
        return JesPack.folder();
    }

    /** Points the JES pack somewhere else, for tests. See {@link JesPack#setFolder}. */
    public static void setFolder(Path dir) {
        JesPack.setFolder(dir);
    }

    public static View view(ResourceManager resources, ResourceLocation id) {
        return TABLES.view(resources, id);
    }

    /** Every table with an override and its status, so the browser can mark edited tables. */
    public static Map<ResourceLocation, Status> statuses(ResourceManager resources) {
        return TABLES.statuses(resources);
    }

    /** The table as the mods and datapacks have it, leaving out any override, or null if none of them has it. */
    public static String original(ResourceManager resources, ResourceLocation id) {
        return TABLES.original(resources, id);
    }

    /** Whether there's a loot table by that name, loaded or saved here since the last /reload. */
    public static boolean exists(MinecraftServer server, ResourceLocation id) {
        return LootRolls.table(server, id) != LootTable.EMPTY || TABLES.has(id);
    }

    /** What's wrong with a draft, or null if the game can load it as a loot table. See {@link LootTableCheck#check}. */
    public static Component check(ResourceLocation id, String json) {
        return LootTableCheck.check(id, json);
    }

    /** A draft as a loot table, or null if it isn't one. See {@link LootTableCheck#parse}. */
    public static LootTable parse(String json) {
        return LootTableCheck.parse(json);
    }

    /** Saves an edit, remembering the table it was made from. It applies after /reload, and waits for one in Pack tools. */
    public static Outcome save(ResourceManager resources, ResourceLocation id, String json) {
        return TABLES.save(resources, id, json);
    }

    /** Keeps an override as it is after its original changed, and stops flagging it until it changes again. */
    public static Outcome keep(ResourceManager resources, ResourceLocation id) {
        return TABLES.keep(resources, id);
    }

    /**
     * Turns an override off, from the next /reload, which it waits for in Pack tools. The file is moved
     * aside into a dated folder, never deleted, so an override removed by mistake can always be put back.
     */
    public static Outcome remove(ResourceLocation id) {
        return TABLES.remove(id);
    }
}
