package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Containers in structure templates that a dev pointed at a different loot table. Each patch names
 * the template, the container's spot in it, the block that should be there and the table it had,
 * and is applied as the template loads, without editing the template's file. So it keeps working
 * when the structure mod updates its files, as long as that container is still there.
 *
 * <p>A patch that no longer fits its template is skipped and logged, never forced, and one that's
 * removed is kept in the file's list of removed patches. Nothing here can stop a template loading.
 */
public final class ContainerPatches {
    static final PatchStore<Patch> STORE = new PatchStore<>(TemplatePatches.CONTAINERS, Misfits.Kind.CONTAINER, ContainerPatches::parse, ContainerPatches::toJson,
            spot -> PackToolsState.chestKey(spot.template(), spot.pos()));

    /** Points the container at {@code pos} in {@code template} at {@code table}. {@code block} and {@code original} are what the template had there. */
    public record Patch(ResourceLocation template, BlockPos pos, ResourceLocation block, String original, ResourceLocation table) implements PatchStore.Spot {
        @Override
        public String against() {
            return block + " " + original;
        }
    }

    private static final String VAULT = "minecraft:vault";
    /** The trial chambers' reward table, which a vault naming none uses, as the game does. */
    private static final String VAULT_DEFAULT = "minecraft:chests/trial_chambers/reward";

    private ContainerPatches() {
    }

    /** Reads the patches again. See {@link PatchStore#load}. */
    public static void load() {
        STORE.load();
    }

    /** Reads the patches again as the server starts or after a /reload, and forgets the ones undone before it. */
    public static void reloaded() {
        STORE.reloaded();
    }

    /**
     * Each patched template and its patches in use, as a string that changes whenever they do, so
     * the loot index can tell which templates' containers changed.
     */
    public static Map<ResourceLocation, String> byTemplate() {
        Map<ResourceLocation, String> out = new TreeMap<>();
        STORE.patches().forEach((template, list) -> {
            List<String> lines = new ArrayList<>();
            list.forEach(patch -> lines.add(patch.pos().toShortString() + " " + patch.block() + " " + patch.table()));
            lines.sort(null);
            out.put(template, String.join("\n", lines));
        });
        return out;
    }

    /** Every patch saved, in the order they were saved, whether or not changed containers are in use. */
    public static List<Patch> all() {
        return STORE.all();
    }

    public static Patch find(ResourceLocation template, BlockPos pos) {
        return STORE.find(template, pos);
    }

    /** Changes the loot tables of patched containers in a template that's just been loaded. */
    public static void apply(ResourceLocation id, StructureTemplate template) {
        List<Patch> patches = STORE.forTemplate(id);
        if (patches == null) {
            return;
        }
        for (Patch patch : patches) {
            try {
                // Logged once per problem, since templates load again on every /reload.
                if (!applyOne(template, patch)) {
                    StructureTemplate.StructureBlockInfo info = TemplatePatches.blockAt(template, patch.pos());
                    STORE.misfit(template, patch, info == null ? "" : SpawnerPatches.blockOf(info) + (hasTable(info) ? " " + tableOf(info) : ""), Misfits.Reason.NO_CONTAINER);
                    JesLog.warnOnce("patch:" + id + "@" + patch.pos().toShortString(),
                            "Not changing the container at {} in {}: there's no {} with a loot table there any more", patch.pos(), id, patch.block());
                }
            } catch (RuntimeException e) {
                JesLog.warnOnce("patch-error:" + id + "@" + patch.pos().toShortString(), "Couldn't change the container at {} in {}", patch.pos(), id, e);
            }
        }
    }

    /**
     * Whether a template's block has a loot table to switch: a container's, under "LootTable", or a
     * vault's (and an ominous vault's), in its config. Vaults exist from 1.21; before, none matches.
     */
    public static boolean hasTable(StructureTemplate.StructureBlockInfo info) {
        return info.nbt() != null && (Nbt.hasString(info.nbt(), "LootTable") || vault(info.nbt(), info.state().getBlock()));
    }

    /** The loot table of a template's block, or of a placed block entity's data with no block, or "" if it has none. */
    public static String tableOf(StructureTemplate.StructureBlockInfo info) {
        return info.nbt() == null ? "" : tableOf(info.nbt(), info.state().getBlock());
    }

    public static String tableOf(CompoundTag nbt) {
        return tableOf(nbt, null);
    }

    private static String tableOf(CompoundTag nbt, Block block) {
        if (Nbt.hasString(nbt, "LootTable")) {
            return Nbt.string(nbt, "LootTable");
        }
        return vault(nbt, block) ? vaultTable(nbt) : "";
    }

    /** A vault's loot table, from its config, or the trial chambers' reward table when it names none, as the game does. */
    public static String vaultTable(CompoundTag nbt) {
        String table = Nbt.string(Nbt.compound(nbt, "config"), "loot_table");
        return table.isEmpty() ? VAULT_DEFAULT : table;
    }

    /** Whether a block entity's data is a vault's. */
    public static boolean isVault(CompoundTag nbt) {
        return Nbt.string(nbt, "id").equals(VAULT);
    }

    private static boolean vault(CompoundTag nbt, Block block) {
        return isVault(nbt) || block != null && BuiltInRegistries.BLOCK.getKey(block).toString().equals(VAULT);
    }

    /** Gives a template's block another loot table, where its kind keeps it. */
    private static void setTable(StructureTemplate.StructureBlockInfo info, String table) {
        if (Nbt.hasString(info.nbt(), "LootTable")) {
            info.nbt().putString("LootTable", table);
            return;
        }
        CompoundTag config = Nbt.hasCompound(info.nbt(), "config") ? Nbt.compound(info.nbt(), "config") : new CompoundTag();
        config.putString("loot_table", table);
        info.nbt().put("config", config);
    }

    private static boolean applyOne(StructureTemplate template, Patch patch) {
        boolean applied = false;
        for (StructureTemplate.Palette palette : ((StructureTemplateAccessor) template).justenoughstructures$palettes()) {
            for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
                if (!info.pos().equals(patch.pos()) || !hasTable(info)
                        || !BuiltInRegistries.BLOCK.getKey(info.state().getBlock()).equals(patch.block())) {
                    continue;
                }
                String now = tableOf(info);
                if (!now.equals(patch.original()) && !now.equals(patch.table().toString())) {
                    STORE.misfit(template, patch, patch.block() + " " + now, Misfits.Reason.CHANGED);
                    JesLog.warnOnce("patch-changed:" + patch.template() + "@" + patch.pos().toShortString(),
                            "The container at {} in {} had its loot table changed by its mod, from {} to {}; using {} as set in the browser",
                            patch.pos(), patch.template(), patch.original(), now, patch.table());
                }
                setTable(info, patch.table().toString());
                applied = true;
            }
        }
        return applied;
    }

    /** Saves a patch, replacing any for the same container. It applies from the next /reload. */
    public static Outcome save(Patch patch) {
        return STORE.save(patch);
    }

    /** Stops patching a container. See {@link PatchStore#remove}. */
    public static Outcome remove(ResourceLocation template, BlockPos pos) {
        return STORE.remove(template, pos);
    }

    /**
     * Returns the loot table a container had before any patch, given its template as currently
     * loaded. Until the next /reload a template keeps an undone patch, so its loaded table may still
     * be the patch's.
     */
    public static String ownTable(ResourceLocation template, BlockPos pos, String loaded) {
        Patch undone = STORE.undone(template, pos);
        return undone != null && loaded.equals(undone.table().toString()) ? undone.original() : loaded;
    }

    private static JsonObject toJson(Patch patch) {
        JsonObject entry = new JsonObject();
        entry.addProperty("template", patch.template().toString());
        entry.add("pos", PatchFile.pos(patch.pos()));
        entry.addProperty("block", patch.block().toString());
        entry.addProperty("original", patch.original());
        entry.addProperty("table", patch.table().toString());
        return entry;
    }

    private static Patch parse(JsonElement element) {
        try {
            JsonObject entry = element.getAsJsonObject();
            BlockPos pos = PatchFile.pos(entry);
            ResourceLocation template = ResourceLocation.tryParse(entry.get("template").getAsString());
            ResourceLocation block = ResourceLocation.tryParse(entry.get("block").getAsString());
            ResourceLocation table = ResourceLocation.tryParse(entry.get("table").getAsString());
            if (template == null || block == null || table == null || pos == null) {
                return null;
            }
            return new Patch(template, pos, block, entry.has("original") ? entry.get("original").getAsString() : "", table);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
